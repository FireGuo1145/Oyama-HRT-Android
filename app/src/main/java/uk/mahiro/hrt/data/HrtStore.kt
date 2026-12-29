package uk.mahiro.hrt.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import uk.mahiro.hrt.domain.CalibrationEngine
import uk.mahiro.hrt.domain.CalibrationHistoryMode
import uk.mahiro.hrt.domain.CalibrationMethod
import uk.mahiro.hrt.domain.CalibrationResult
import uk.mahiro.hrt.domain.DoseEvent
import uk.mahiro.hrt.domain.DoseTemplate
import uk.mahiro.hrt.domain.HRTMode
import uk.mahiro.hrt.domain.LabResult
import uk.mahiro.hrt.domain.PKCustomParams
import uk.mahiro.hrt.domain.PkEngine
import uk.mahiro.hrt.domain.PlanItem
import uk.mahiro.hrt.domain.SimulationResult
import uk.mahiro.hrt.domain.SupplyItem
import uk.mahiro.hrt.domain.TargetRange
import java.io.File
import java.util.UUID
import kotlin.math.max

class HrtStore(private val context: Context) {

    private val storageFile: File
        get() = File(context.filesDir, "oyama_hrt_local_v1.json")

    var data by mutableStateOf(loadInitial())
        private set

    var simulation by mutableStateOf<SimulationResult?>(null)
        private set

    var simulationAhead by mutableStateOf<SimulationResult?>(null)
        private set

    var calibration by mutableStateOf<CalibrationResult>(
        CalibrationResult(CalibrationMethod.MIPD, 1.0, 1.0, 0.0, 0, null, emptyList(), { 1.0 }),
    )
        private set

    /** planItemId -> recently logged eventId (for one-tap Undo on Overview). */
    val undoablePlanLogs = mutableStateMapOf<String, String>()

    init {
        recomputeSimulation()
    }

    private fun loadInitial(): HrtAppData {
        val file = storageFile
        if (!file.exists()) return HrtAppData()
        return runCatching {
            BackupCodec.json.decodeFromString(HrtAppData.serializer(), file.readText())
        }.getOrDefault(HrtAppData())
    }

    private fun persistAndRecompute(newData: HrtAppData, recompute: Boolean = true) {
        data = newData
        runCatching {
            val tmp = File(context.filesDir, "oyama_hrt_local_v1.json.tmp")
            tmp.writeText(BackupCodec.json.encodeToString(HrtAppData.serializer(), newData))
            tmp.renameTo(storageFile)
        }
        if (recompute) recomputeSimulation()
    }

    fun recomputeSimulation() {
        val d = data
        val active = d.activeModeData
        val nowH = System.currentTimeMillis() / 3600_000.0
        val sim = PkEngine.runSimulation(
            rawEvents = active.events,
            bodyWeightKG = d.weightKg,
            birthYear = d.birthYear,
            pkParams = d.pkParams,
            bicaEnabled = d.bicaModelEnabled,
            nowH = nowH,
        )
        simulation = sim
        simulationAhead = if (d.showPrediction && active.plan.isNotEmpty()) {
            PkEngine.runAheadSimulation(
                events = active.events,
                plan = active.plan,
                bodyWeightKG = d.weightKg,
                birthYear = d.birthYear,
                pkParams = d.pkParams,
                bicaEnabled = d.bicaModelEnabled,
                nowH = nowH,
            )
        } else {
            null
        }
        calibration = CalibrationEngine.fitCalibration(
            baselineSim = sim,
            labResults = active.labResults,
            mode = d.mode,
            method = d.calibrationMethod,
            historyMode = d.calibrationHistoryMode,
            events = active.events,
            bodyWeightKG = d.weightKg,
            birthYear = d.birthYear,
            pkParams = d.pkParams,
        )
    }

    // ---- Dose Events ----

    fun upsertDose(event: DoseEvent, deductSupply: Boolean = true) {
        val now = System.currentTimeMillis()
        val stamped = event.copy(updatedAt = now)
        val isNew = data.activeModeData.events.none { it.id == stamped.id }
        val updated = data.withActiveModeData { mode ->
            val list = mode.events.filterNot { it.id == stamped.id } + stamped
            val supplies = if (deductSupply && isNew) {
                deductMatchingSupply(mode.supplies, stamped)
            } else {
                mode.supplies
            }
            mode.copy(
                events = list.sortedByDescending { it.timeH },
                supplies = supplies,
            )
        }
        persistAndRecompute(updated)
    }

    fun addBatchDoses(events: List<DoseEvent>, deductSupply: Boolean = true) {
        if (events.isEmpty()) return
        val now = System.currentTimeMillis()
        val stamped = events.map { it.copy(updatedAt = now) }
        val updated = data.withActiveModeData { mode ->
            var supplies = mode.supplies
            if (deductSupply) {
                stamped.forEach { supplies = deductMatchingSupply(supplies, it) }
            }
            mode.copy(
                events = (mode.events + stamped).sortedByDescending { it.timeH },
                supplies = supplies,
            )
        }
        persistAndRecompute(updated)
    }

    fun deleteDose(id: String) {
        undoablePlanLogs.entries.removeAll { it.value == id }
        persistAndRecompute(
            data.withActiveModeData { mode ->
                mode.copy(events = mode.events.filterNot { it.id == id })
            },
        )
    }

    fun logPlanItemNow(planItem: PlanItem): DoseEvent {
        val nowH = System.currentTimeMillis() / 3600_000.0
        val event = DoseEvent(
            id = UUID.randomUUID().toString(),
            route = planItem.route,
            timeH = nowH,
            doseMG = planItem.doseMG,
            ester = planItem.ester,
            extras = planItem.extras,
            customName = planItem.customName,
            updatedAt = System.currentTimeMillis(),
        )
        upsertDose(event, deductSupply = true)
        undoablePlanLogs[planItem.id] = event.id
        return event
    }

    fun undoPlanLog(planItemId: String): Boolean {
        val eventId = undoablePlanLogs.remove(planItemId) ?: return false
        deleteDose(eventId)
        return true
    }

    private fun deductMatchingSupply(supplies: List<SupplyItem>, event: DoseEvent): List<SupplyItem> {
        val idx = supplies.indexOfFirst {
            it.route == event.route && it.ester == event.ester &&
                (it.customName == null || it.customName == event.customName) &&
                it.remaining > 0.0
        }
        if (idx < 0) return supplies
        val target = supplies[idx]
        val delta = if (target.unit == "mg") event.doseMG else {
            if (target.unitDoseMG > 0.0) event.doseMG / target.unitDoseMG else 1.0
        }
        val next = target.copy(remaining = max(0.0, target.remaining - delta), updatedAt = System.currentTimeMillis())
        return supplies.toMutableList().also { it[idx] = next }
    }

    // ---- Dose Templates ----

    fun saveTemplate(template: DoseTemplate) {
        persistAndRecompute(
            data.withActiveModeData { mode ->
                val list = mode.doseTemplates.filterNot { it.id == template.id } + template
                mode.copy(doseTemplates = list)
            },
            recompute = false,
        )
    }

    fun deleteTemplate(id: String) {
        persistAndRecompute(
            data.withActiveModeData { mode ->
                mode.copy(doseTemplates = mode.doseTemplates.filterNot { it.id == id })
            },
            recompute = false,
        )
    }

    // ---- Lab Results ----

    fun upsertLab(lab: LabResult) {
        val stamped = lab.copy(updatedAt = System.currentTimeMillis())
        persistAndRecompute(
            data.withActiveModeData { mode ->
                val list = mode.labResults.filterNot { it.id == stamped.id } + stamped
                mode.copy(labResults = list.sortedByDescending { it.timeH })
            },
        )
    }

    fun deleteLab(id: String) {
        persistAndRecompute(
            data.withActiveModeData { mode ->
                mode.copy(labResults = mode.labResults.filterNot { it.id == id })
            },
        )
    }

    fun clearAllLabs() {
        persistAndRecompute(
            data.withActiveModeData { mode -> mode.copy(labResults = emptyList()) },
        )
    }

    // ---- Medication Plan ----

    fun upsertPlanItem(item: PlanItem) {
        persistAndRecompute(
            data.withActiveModeData { mode ->
                val list = mode.plan.filterNot { it.id == item.id } + item
                mode.copy(plan = list)
            },
            recompute = data.showPrediction,
        )
    }

    fun deletePlanItem(id: String) {
        undoablePlanLogs.remove(id)
        persistAndRecompute(
            data.withActiveModeData { mode -> mode.copy(plan = mode.plan.filterNot { it.id == id }) },
            recompute = data.showPrediction,
        )
    }

    // ---- Supplies ----

    fun upsertSupply(item: SupplyItem) {
        persistAndRecompute(
            data.withActiveModeData { mode ->
                val list = mode.supplies.filterNot { it.id == item.id } + item.copy(updatedAt = System.currentTimeMillis())
                mode.copy(supplies = list)
            },
            recompute = false,
        )
    }

    fun deleteSupply(id: String) {
        persistAndRecompute(
            data.withActiveModeData { mode -> mode.copy(supplies = mode.supplies.filterNot { it.id == id }) },
            recompute = false,
        )
    }

    // ---- Settings & Preferences ----

    fun setMode(mode: HRTMode) {
        undoablePlanLogs.clear()
        persistAndRecompute(data.copy(mode = mode))
    }

    fun setWeight(kg: Double) = persistAndRecompute(data.copy(weightKg = kg.coerceIn(20.0, 400.0)))
    fun setBirthYear(year: Int?) = persistAndRecompute(data.copy(birthYear = year))
    fun setPkParams(params: PKCustomParams) = persistAndRecompute(data.copy(pkParams = params))
    fun resetPkParams() = persistAndRecompute(data.copy(pkParams = PKCustomParams()))
    fun setCalibrationMethod(method: CalibrationMethod) = persistAndRecompute(data.copy(calibrationMethod = method))
    fun setCalibrationHistoryMode(mode: CalibrationHistoryMode) = persistAndRecompute(data.copy(calibrationHistoryMode = mode))
    fun setBicaModelEnabled(enabled: Boolean) = persistAndRecompute(data.copy(bicaModelEnabled = enabled))
    fun setShowPrediction(enabled: Boolean) = persistAndRecompute(data.copy(showPrediction = enabled))

    fun setTargetRange(range: TargetRange) {
        val next = if (data.mode == HRTMode.TRANSMASC) {
            data.targetRanges.copy(transmasc = range)
        } else {
            data.targetRanges.copy(transfem = range)
        }
        persistAndRecompute(data.copy(targetRanges = next), recompute = false)
    }

    fun setUsePmolForE2(usePmol: Boolean) = persistAndRecompute(data.copy(usePmolForE2 = usePmol), recompute = false)
    fun setUseNmolForT(useNmol: Boolean) = persistAndRecompute(data.copy(useNmolForT = useNmol), recompute = false)
    fun setSupplyLeadDays(days: Int) = persistAndRecompute(data.copy(supplyLeadDays = days.coerceIn(1, 60)), recompute = false)
    fun setThemeMode(mode: AppThemeMode) = persistAndRecompute(data.copy(themeMode = mode), recompute = false)
    fun setMochiLook(look: AppMochiLook) = persistAndRecompute(data.copy(mochiLook = look), recompute = false)
    fun setLiquidGlass(enabled: Boolean) = persistAndRecompute(data.copy(liquidGlass = enabled), recompute = false)
    fun setLang(lang: AppLang) = persistAndRecompute(data.copy(lang = lang), recompute = false)

    // ---- Import / Export / Reset ----

    fun exportBackupJson(): String = BackupCodec.exportCompleteBackupJson(data)
    fun exportCsv(): String = BackupCodec.exportCsv(data)

    fun importBackup(preview: BackupCodec.ImportPreview, replaceAll: Boolean) {
        undoablePlanLogs.clear()
        val next = BackupCodec.applyImport(data, preview, replaceAll)
        persistAndRecompute(next)
    }

    fun clearAllLocalData() {
        undoablePlanLogs.clear()
        persistAndRecompute(
            data.copy(
                transfem = ModeData(),
                transmasc = ModeData(),
                pkParams = PKCustomParams(),
            ),
        )
    }
}
