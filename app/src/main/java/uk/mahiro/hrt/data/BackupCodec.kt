package uk.mahiro.hrt.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import uk.mahiro.hrt.domain.CalibrationHistoryMode
import uk.mahiro.hrt.domain.CalibrationMethod
import uk.mahiro.hrt.domain.DoseEvent
import uk.mahiro.hrt.domain.DoseTemplate
import uk.mahiro.hrt.domain.Ester
import uk.mahiro.hrt.domain.HRTMode
import uk.mahiro.hrt.domain.LabAssay
import uk.mahiro.hrt.domain.LabResult
import uk.mahiro.hrt.domain.PKCustomParams
import uk.mahiro.hrt.domain.PkConstants
import uk.mahiro.hrt.domain.PlanItem
import uk.mahiro.hrt.domain.Route
import uk.mahiro.hrt.domain.SupplyItem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

object BackupCodec {

    const val COMPLETE_BACKUP_FORMAT = "oyama-hrt-complete-backup"
    const val COMPLETE_BACKUP_VERSION = 1

    val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Serializable
    data class ExportCalibration(
        val method: String,
        val historyMode: String,
    )

    @Serializable
    data class ExportPreferences(
        @SerialName("app-show-prediction") val showPrediction: Boolean = false,
        @SerialName("hrt-supply-lead-days") val supplyLeadDays: Int = 7,
    )

    @Serializable
    data class ExportModeBundle(
        val events: List<DoseEvent>,
        val labResults: List<LabResult>,
        val doseTemplates: List<DoseTemplate>,
        val supplies: List<SupplyItem>,
        val plan: List<PlanItem>,
        val deletedIds: Map<String, Long> = emptyMap(),
    )

    @Serializable
    data class ExportCompleteBundle(
        val format: String = COMPLETE_BACKUP_FORMAT,
        val formatVersion: Int = COMPLETE_BACKUP_VERSION,
        val createdAt: String,
        val mode: String,
        val modes: Map<String, ExportModeBundle>,
        val weight: Double,
        val weightUpdatedAt: Long = 0L,
        val pkParams: PKCustomParams,
        val birthYear: Int? = null,
        val calibration: ExportCalibration,
        val preferences: ExportPreferences,
    )

    data class ImportPreview(
        val ok: Boolean,
        val error: String? = null,
        val formatLabel: String = "",
        val createdAt: String? = null,
        val transfem: ModeData = ModeData(),
        val transmasc: ModeData = ModeData(),
        val weightKg: Double? = null,
        val weightUpdatedAt: Long? = null,
        val birthYear: Int? = null,
        val pkParams: PKCustomParams? = null,
        val calibrationMethod: CalibrationMethod? = null,
        val calibrationHistoryMode: CalibrationHistoryMode? = null,
        val targetMode: HRTMode? = null,
        val showPrediction: Boolean? = null,
        val supplyLeadDays: Int? = null,
    ) {
        val totalEvents: Int get() = transfem.events.size + transmasc.events.size
        val totalLabs: Int get() = transfem.labResults.size + transmasc.labResults.size
        val totalTemplates: Int get() = transfem.doseTemplates.size + transmasc.doseTemplates.size
        val totalPlans: Int get() = transfem.plan.size + transmasc.plan.size
        val totalSupplies: Int get() = transfem.supplies.size + transmasc.supplies.size
    }

    fun exportCompleteBackupJson(data: HrtAppData): String {
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date())

        val bundle = ExportCompleteBundle(
            createdAt = iso,
            mode = data.mode.wire,
            modes = mapOf(
                "transfem" to ExportModeBundle(
                    events = data.transfem.events,
                    labResults = data.transfem.labResults,
                    doseTemplates = data.transfem.doseTemplates,
                    supplies = data.transfem.supplies,
                    plan = data.transfem.plan,
                    deletedIds = data.transfem.deletedIds,
                ),
                "transmasc" to ExportModeBundle(
                    events = data.transmasc.events,
                    labResults = data.transmasc.labResults,
                    doseTemplates = data.transmasc.doseTemplates,
                    supplies = data.transmasc.supplies,
                    plan = data.transmasc.plan,
                    deletedIds = data.transmasc.deletedIds,
                ),
            ),
            weight = data.weightKg,
            weightUpdatedAt = data.weightUpdatedAt,
            pkParams = data.pkParams,
            birthYear = data.birthYear,
            calibration = ExportCalibration(
                method = data.calibrationMethod.wire,
                historyMode = data.calibrationHistoryMode.wire,
            ),
            preferences = ExportPreferences(
                showPrediction = data.showPrediction,
                supplyLeadDays = data.supplyLeadDays,
            ),
        )
        return json.encodeToString(bundle)
    }

    fun exportCsv(data: HrtAppData): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        val sb = StringBuilder()
        val isZh = data.lang == AppLang.ZH
        sb.appendLine(if (isZh) "类型,日期时间,项目,数值,单位,给药途径与成分" else "Type,Date,Item,Value,Unit,Route & Ester")

        val active = data.activeModeData
        active.events.sortedByDescending { it.timeH }.forEach { e ->
            val date = fmt.format(Date((e.timeH * 3600_000.0).toLong()))
            val name = if (e.ester == Ester.CUSTOM && !e.customName.isNullOrBlank()) {
                e.customName
            } else {
                PkConstants.ESTER_INFO[e.ester]?.let { if (isZh) it.zhName else it.enName } ?: e.ester.wire
            }
            val type = if (isZh) "用药" else "Dose"
            sb.appendLine("$type,$date,\"$name\",${e.doseMG},mg,${e.route.wire} - ${e.ester.wire}")
        }

        active.labResults.sortedByDescending { it.timeH }.forEach { l ->
            val date = fmt.format(Date((l.timeH * 3600_000.0).toLong()))
            val item = if (PkConstants.isTLabUnit(l.unit)) {
                if (isZh) "睾酮" else "Testosterone"
            } else {
                if (isZh) "雌二醇" else "Estradiol"
            }
            val type = if (isZh) "检查" else "Lab"
            sb.appendLine("$type,$date,$item,${l.concValue},${l.unit},-")
        }
        return sb.toString()
    }

    fun parseImportJson(rawText: String): ImportPreview {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return ImportPreview(ok = false, error = "JSON 内容为空")
        val element = try {
            json.parseToJsonElement(trimmed)
        } catch (e: Exception) {
            return ImportPreview(ok = false, error = "JSON 解析失败：${e.message}")
        }

        if (element is JsonArray) {
            val events = parseEventsArray(element)
            val (tf, tm) = splitEventsByMode(events)
            return ImportPreview(
                ok = true,
                formatLabel = "Dose Array",
                transfem = ModeData(events = tf),
                transmasc = ModeData(events = tm),
            )
        }

        if (element !is JsonObject) {
            return ImportPreview(ok = false, error = "不支持的 JSON 顶层结构")
        }

        val format = (element["format"] as? JsonPrimitive)?.contentOrNull
        if (format == COMPLETE_BACKUP_FORMAT || element["modes"] is JsonObject) {
            val modesObj = element["modes"]?.jsonObject ?: JsonObject(emptyMap())
            val tf = parseModeObj(modesObj["transfem"] as? JsonObject)
            val tm = parseModeObj(modesObj["transmasc"] as? JsonObject)
            val weight = (element["weight"] as? JsonPrimitive)?.doubleOrNull
                ?.takeIf { it in PkConstants.BODY_WEIGHT_KG_MIN..PkConstants.BODY_WEIGHT_KG_MAX }
            val weightUpdatedAt = (element["weightUpdatedAt"] as? JsonPrimitive)?.longOrNull
            val birthYear = (element["birthYear"] as? JsonPrimitive)?.intOrNull
                ?.takeIf { it >= PkConstants.BIRTH_YEAR_MIN }
            val pkParams = (element["pkParams"] as? JsonObject)?.let {
                runCatching { json.decodeFromJsonElement(PKCustomParams.serializer(), it) }.getOrNull()
            }
            val calObj = element["calibration"] as? JsonObject
            val calMethod = (calObj?.get("method") as? JsonPrimitive)?.contentOrNull?.let { CalibrationMethod.fromWire(it) }
            val calHistory = (calObj?.get("historyMode") as? JsonPrimitive)?.contentOrNull?.let { CalibrationHistoryMode.fromWire(it) }
            val prefsObj = element["preferences"] as? JsonObject
            val showPred = (prefsObj?.get("app-show-prediction") as? JsonPrimitive)?.booleanOrNull
            val leadDays = (prefsObj?.get("hrt-supply-lead-days") as? JsonPrimitive)?.intOrNull
            val modeStr = (element["mode"] as? JsonPrimitive)?.contentOrNull
            val createdAt = (element["createdAt"] as? JsonPrimitive)?.contentOrNull

            return ImportPreview(
                ok = true,
                formatLabel = "Oyama HRT Complete Backup v1",
                createdAt = createdAt,
                transfem = tf,
                transmasc = tm,
                weightKg = weight,
                weightUpdatedAt = weightUpdatedAt,
                birthYear = birthYear,
                pkParams = pkParams,
                calibrationMethod = calMethod,
                calibrationHistoryMode = calHistory,
                targetMode = modeStr?.let { HRTMode.fromWire(it) },
                showPrediction = showPred,
                supplyLeadDays = leadDays,
            )
        }

        // Legacy flat export
        val flatEvents = (element["events"] as? JsonArray)?.let { parseEventsArray(it) } ?: emptyList()
        val flatLabs = (element["labResults"] as? JsonArray)?.let { parseLabsArray(it) } ?: emptyList()
        val flatTemplates = (element["doseTemplates"] as? JsonArray)?.let { parseTemplatesArray(it) } ?: emptyList()
        val flatPlan = (element["plan"] as? JsonArray)?.let { parsePlanArray(it) } ?: emptyList()
        val flatSupplies = (element["supplies"] as? JsonArray)?.let { parseSuppliesArray(it) } ?: emptyList()
        val (tfEvents, tmEvents) = splitEventsByMode(flatEvents)
        val tfLabs = flatLabs.filter { !PkConstants.isTLabUnit(it.unit) }
        val tmLabs = flatLabs.filter { PkConstants.isTLabUnit(it.unit) }
        val weight = (element["weight"] as? JsonPrimitive)?.doubleOrNull
            ?.takeIf { it in PkConstants.BODY_WEIGHT_KG_MIN..PkConstants.BODY_WEIGHT_KG_MAX }

        if (flatEvents.isEmpty() && flatLabs.isEmpty() && flatPlan.isEmpty() && flatSupplies.isEmpty() && flatTemplates.isEmpty()) {
            return ImportPreview(ok = false, error = "未在 JSON 中找到有效的用药或检查记录")
        }

        return ImportPreview(
            ok = true,
            formatLabel = "Legacy Flat Backup",
            transfem = ModeData(events = tfEvents, labResults = tfLabs, doseTemplates = flatTemplates, plan = flatPlan, supplies = flatSupplies),
            transmasc = ModeData(events = tmEvents, labResults = tmLabs),
            weightKg = weight,
        )
    }

    fun applyImport(current: HrtAppData, preview: ImportPreview, replaceAll: Boolean): HrtAppData {
        val newTf = if (replaceAll) preview.transfem else mergeModeData(current.transfem, preview.transfem)
        val newTm = if (replaceAll) preview.transmasc else mergeModeData(current.transmasc, preview.transmasc)
        return current.copy(
            mode = preview.targetMode ?: current.mode,
            transfem = newTf,
            transmasc = newTm,
            weightKg = preview.weightKg ?: current.weightKg,
            birthYear = preview.birthYear ?: if (replaceAll) null else current.birthYear,
            pkParams = preview.pkParams ?: current.pkParams,
            calibrationMethod = preview.calibrationMethod ?: current.calibrationMethod,
            calibrationHistoryMode = preview.calibrationHistoryMode ?: current.calibrationHistoryMode,
            showPrediction = preview.showPrediction ?: current.showPrediction,
            supplyLeadDays = preview.supplyLeadDays ?: current.supplyLeadDays,
        )
    }

    private fun mergeModeData(base: ModeData, incoming: ModeData): ModeData {
        val eventsById = base.events.associateBy { it.id }.toMutableMap()
        incoming.events.forEach { e ->
            val old = eventsById[e.id]
            if (old == null || (e.updatedAt ?: 0L) >= (old.updatedAt ?: 0L)) eventsById[e.id] = e
        }
        val labsById = base.labResults.associateBy { it.id }.toMutableMap()
        incoming.labResults.forEach { l ->
            val old = labsById[l.id]
            if (old == null || (l.updatedAt ?: 0L) >= (old.updatedAt ?: 0L)) labsById[l.id] = l
        }
        val tplById = base.doseTemplates.associateBy { it.id }.toMutableMap()
        incoming.doseTemplates.forEach { tplById[it.id] = it }
        val planById = base.plan.associateBy { it.id }.toMutableMap()
        incoming.plan.forEach { planById[it.id] = it }
        val supById = base.supplies.associateBy { it.id }.toMutableMap()
        incoming.supplies.forEach { supById[it.id] = it }
        return ModeData(
            events = eventsById.values.sortedByDescending { it.timeH },
            labResults = labsById.values.sortedByDescending { it.timeH },
            doseTemplates = tplById.values.toList(),
            plan = planById.values.toList(),
            supplies = supById.values.toList(),
        )
    }

    private fun parseModeObj(obj: JsonObject?): ModeData {
        if (obj == null) return ModeData()
        val deletedIds = (obj["deletedIds"] as? JsonObject)?.mapNotNull { (k, v) ->
            (v as? JsonPrimitive)?.longOrNull?.let { k to it }
        }?.toMap() ?: emptyMap()
        return ModeData(
            events = (obj["events"] as? JsonArray)?.let { parseEventsArray(it) } ?: emptyList(),
            labResults = (obj["labResults"] as? JsonArray)?.let { parseLabsArray(it) } ?: emptyList(),
            doseTemplates = (obj["doseTemplates"] as? JsonArray)?.let { parseTemplatesArray(it) } ?: emptyList(),
            plan = (obj["plan"] as? JsonArray)?.let { parsePlanArray(it) } ?: emptyList(),
            supplies = (obj["supplies"] as? JsonArray)?.let { parseSuppliesArray(it) } ?: emptyList(),
            deletedIds = deletedIds,
        )
    }

    private fun splitEventsByMode(events: List<DoseEvent>): Pair<List<DoseEvent>, List<DoseEvent>> {
        val tf = ArrayList<DoseEvent>()
        val tm = ArrayList<DoseEvent>()
        for (e in events) {
            if (e.ester in PkConstants.TRANSMASC_ONLY_DRUGS) tm.add(e) else tf.add(e)
        }
        return tf to tm
    }

    private fun parseEventsArray(arr: JsonArray): List<DoseEvent> = arr.mapNotNull { el ->
        val o = el as? JsonObject ?: return@mapNotNull null
        val route = (o["route"] as? JsonPrimitive)?.contentOrNull?.let { Route.fromWire(it) } ?: return@mapNotNull null
        val ester = (o["ester"] as? JsonPrimitive)?.contentOrNull?.let { Ester.fromWire(it) } ?: return@mapNotNull null
        val timeH = (o["timeH"] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
        val doseMG = (o["doseMG"] as? JsonPrimitive)?.doubleOrNull ?: 0.0
        val id = (o["id"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        val extras = (o["extras"] as? JsonObject)?.mapNotNull { (k, v) ->
            (v as? JsonPrimitive)?.doubleOrNull?.let { k to it }
        }?.toMap() ?: emptyMap()
        val customName = (o["customName"] as? JsonPrimitive)?.contentOrNull
        val updatedAt = (o["updatedAt"] as? JsonPrimitive)?.longOrNull
        DoseEvent(id, route, timeH, doseMG.coerceIn(0.0, PkConstants.DOSE_MG_MAX), ester, extras, customName, updatedAt)
    }

    private fun parseTemplatesArray(arr: JsonArray): List<DoseTemplate> = arr.mapNotNull { el ->
        val o = el as? JsonObject ?: return@mapNotNull null
        val route = (o["route"] as? JsonPrimitive)?.contentOrNull?.let { Route.fromWire(it) } ?: return@mapNotNull null
        val ester = (o["ester"] as? JsonPrimitive)?.contentOrNull?.let { Ester.fromWire(it) } ?: return@mapNotNull null
        val name = (o["name"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val doseMG = (o["doseMG"] as? JsonPrimitive)?.doubleOrNull ?: 0.0
        val id = (o["id"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        val extras = (o["extras"] as? JsonObject)?.mapNotNull { (k, v) ->
            (v as? JsonPrimitive)?.doubleOrNull?.let { k to it }
        }?.toMap() ?: emptyMap()
        val customName = (o["customName"] as? JsonPrimitive)?.contentOrNull
        val createdAt = (o["createdAt"] as? JsonPrimitive)?.longOrNull ?: System.currentTimeMillis()
        DoseTemplate(id, name, route, ester, doseMG, extras, customName, createdAt)
    }

    private fun parseLabsArray(arr: JsonArray): List<LabResult> = arr.mapNotNull { el ->
        val o = el as? JsonObject ?: return@mapNotNull null
        val timeH = (o["timeH"] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
        val concValue = (o["concValue"] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
        val unit = (o["unit"] as? JsonPrimitive)?.contentOrNull ?: "pg/ml"
        val id = (o["id"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        val assay = LabAssay.fromWire((o["assay"] as? JsonPrimitive)?.contentOrNull)
        val updatedAt = (o["updatedAt"] as? JsonPrimitive)?.longOrNull
        LabResult(id, timeH, concValue, unit, assay, updatedAt)
    }

    private fun parsePlanArray(arr: JsonArray): List<PlanItem> = arr.mapNotNull { el ->
        val o = el as? JsonObject ?: return@mapNotNull null
        val route = (o["route"] as? JsonPrimitive)?.contentOrNull?.let { Route.fromWire(it) } ?: return@mapNotNull null
        val ester = (o["ester"] as? JsonPrimitive)?.contentOrNull?.let { Ester.fromWire(it) } ?: return@mapNotNull null
        val doseMG = (o["doseMG"] as? JsonPrimitive)?.doubleOrNull ?: 0.0
        val id = (o["id"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        val extras = (o["extras"] as? JsonObject)?.mapNotNull { (k, v) ->
            (v as? JsonPrimitive)?.doubleOrNull?.let { k to it }
        }?.toMap() ?: emptyMap()
        val customName = (o["customName"] as? JsonPrimitive)?.contentOrNull
        val everyDays = (o["everyDays"] as? JsonPrimitive)?.doubleOrNull ?: 1.0
        val timesPerDay = (o["timesPerDay"] as? JsonPrimitive)?.intOrNull ?: 1
        PlanItem(id, route, ester, doseMG, extras, customName, everyDays, timesPerDay)
    }

    private fun parseSuppliesArray(arr: JsonArray): List<SupplyItem> = arr.mapNotNull { el ->
        val o = el as? JsonObject ?: return@mapNotNull null
        val route = (o["route"] as? JsonPrimitive)?.contentOrNull?.let { Route.fromWire(it) } ?: Route.ORAL
        val ester = (o["ester"] as? JsonPrimitive)?.contentOrNull?.let { Ester.fromWire(it) } ?: Ester.E2
        val id = (o["id"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
        val name = (o["name"] as? JsonPrimitive)?.contentOrNull ?: PkConstants.ESTER_INFO[ester]?.zhName ?: ester.wire
        val remaining = (o["remaining"] as? JsonPrimitive)?.doubleOrNull ?: 0.0
        val unit = (o["unit"] as? JsonPrimitive)?.contentOrNull ?: "mg"
        val unitDoseMG = (o["unitDoseMG"] as? JsonPrimitive)?.doubleOrNull ?: 1.0
        val customName = (o["customName"] as? JsonPrimitive)?.contentOrNull
        val updatedAt = (o["updatedAt"] as? JsonPrimitive)?.longOrNull
        SupplyItem(id, name, route, ester, customName, remaining, unit, unitDoseMG, updatedAt)
    }
}
