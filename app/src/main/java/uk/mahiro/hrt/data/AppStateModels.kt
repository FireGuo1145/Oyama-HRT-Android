package uk.mahiro.hrt.data

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import uk.mahiro.hrt.domain.CalibrationHistoryMode
import uk.mahiro.hrt.domain.CalibrationMethod
import uk.mahiro.hrt.domain.DoseEvent
import uk.mahiro.hrt.domain.DoseTemplate
import uk.mahiro.hrt.domain.HRTMode
import uk.mahiro.hrt.domain.LabResult
import uk.mahiro.hrt.domain.PKCustomParams
import uk.mahiro.hrt.domain.PlanItem
import uk.mahiro.hrt.domain.SupplyItem
import uk.mahiro.hrt.domain.TargetRanges
import uk.mahiro.hrt.sync.AutoBackupSettings
import uk.mahiro.hrt.sync.BackupTarget
import uk.mahiro.hrt.sync.SyncConflict

@Serializable
enum class AppThemeMode { SYSTEM, LIGHT, DARK }

@Serializable
enum class AppMochiLook { MOCHI, IOS, MATERIAL }

@Serializable
enum class AppGlassMode { LIQUID, FROSTED, OFF }

@Serializable
enum class AppLang { ZH, EN }

@Immutable
@Serializable
data class ModeData(
    val events: List<DoseEvent> = emptyList(),
    val labResults: List<LabResult> = emptyList(),
    val doseTemplates: List<DoseTemplate> = emptyList(),
    val plan: List<PlanItem> = emptyList(),
    val supplies: List<SupplyItem> = emptyList(),
    /** Tombstones for bidirectional sync deletion propagation: recordId -> deletedAtMs. */
    val deletedIds: Map<String, Long> = emptyMap(),
)

@Immutable
@Serializable
data class HrtAppData(
    val mode: HRTMode = HRTMode.TRANSFEM,
    val transfem: ModeData = ModeData(),
    val transmasc: ModeData = ModeData(),
    val weightKg: Double = 60.0,
    val weightUpdatedAt: Long = 0L,
    val birthYear: Int? = null,
    val pkParams: PKCustomParams = PKCustomParams(),
    val calibrationMethod: CalibrationMethod = CalibrationMethod.MIPD,
    val calibrationHistoryMode: CalibrationHistoryMode = CalibrationHistoryMode.RETROSPECTIVE,
    val targetRanges: TargetRanges = TargetRanges(),
    val showPrediction: Boolean = false,
    val usePmolForE2: Boolean = false,
    val useNmolForT: Boolean = false,
    val bicaModelEnabled: Boolean = false,
    val supplyLeadDays: Int = 7,
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val mochiLook: AppMochiLook = AppMochiLook.MOCHI,
    /** Liquid glass enabled by default, optimized with adaptive=false & cached canvas layers. */
    val liquidGlass: Boolean = true,
    val glassMode: AppGlassMode = AppGlassMode.LIQUID,
    val lang: AppLang = AppLang.ZH,
    // Multi-target automatic backup & bidirectional sync
    val autoBackup: AutoBackupSettings = AutoBackupSettings(),
    val backupTargets: List<BackupTarget> = emptyList(),
    val pendingConflicts: List<SyncConflict> = emptyList(),
) {
    val activeModeData: ModeData
        get() = if (mode == HRTMode.TRANSMASC) transmasc else transfem

    fun withActiveModeData(transform: (ModeData) -> ModeData): HrtAppData =
        if (mode == HRTMode.TRANSMASC) copy(transmasc = transform(transmasc))
        else copy(transfem = transform(transfem))
}
