package uk.mahiro.hrt.domain

import androidx.compose.runtime.Immutable
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class Route(val wire: String) {
    @SerialName("sublingual") SUBLINGUAL("sublingual"),
    @SerialName("injection") INJECTION("injection"),
    @SerialName("patchApply") PATCH_APPLY("patchApply"),
    @SerialName("patchRemove") PATCH_REMOVE("patchRemove"),
    @SerialName("gel") GEL("gel"),
    @SerialName("oral") ORAL("oral"),
    @SerialName("nasal") NASAL("nasal"),
    @SerialName("sc") SC("sc"),
    @SerialName("pellet") PELLET("pellet");

    companion object {
        fun fromWire(value: String): Route? = entries.firstOrNull { it.wire == value || it.name.equals(value, true) }
    }
}

@Serializable
enum class Ester(val wire: String) {
    @SerialName("E2") E2("E2"),
    @SerialName("EB") EB("EB"),
    @SerialName("EV") EV("EV"),
    @SerialName("EC") EC("EC"),
    @SerialName("EN") EN("EN"),
    @SerialName("EU") EU("EU"),
    @SerialName("CPA") CPA("CPA"),
    @SerialName("SPIRO") SPIRO("SPIRO"),
    @SerialName("BICA") BICA("BICA"),
    @SerialName("P4") P4("P4"),
    @SerialName("ANA") ANA("ANA"),
    @SerialName("LET") LET("LET"),
    @SerialName("EXE") EXE("EXE"),
    @SerialName("MPA") MPA("MPA"),
    @SerialName("LEUP") LEUP("LEUP"),
    @SerialName("TRIP") TRIP("TRIP"),
    @SerialName("RLX") RLX("RLX"),
    @SerialName("CUSTOM") CUSTOM("CUSTOM"),
    @SerialName("T") T("T"),
    @SerialName("TC") TC("TC"),
    @SerialName("TE") TE("TE"),
    @SerialName("TU") TU("TU");

    companion object {
        fun fromWire(value: String): Ester? = entries.firstOrNull { it.wire == value || it.name.equals(value, true) }
    }
}

@Serializable
enum class HRTMode(val wire: String) {
    @SerialName("transfem") TRANSFEM("transfem"),
    @SerialName("transmasc") TRANSMASC("transmasc");

    companion object {
        fun fromWire(value: String): HRTMode =
            if (value == "transmasc") TRANSMASC else TRANSFEM
    }
}

object ExtraKey {
    const val CONCENTRATION_MG_ML = "concentrationMGmL"
    const val AREA_CM2 = "areaCM2"
    const val RELEASE_RATE_UG_PER_DAY = "releaseRateUGPerDay"
    const val SUBLINGUAL_THETA = "sublingualTheta"
    const val SUBLINGUAL_TIER = "sublingualTier"
    const val GEL_SITE = "gelSite"
    const val PATCH_WEAR_H = "patchWearH"
}

enum class GelSite(val index: Int, val wire: String) {
    ARM(0, "arm"),
    THIGH(1, "thigh"),
    SCROTAL(2, "scrotal");

    companion object {
        fun fromIndex(idx: Int): GelSite = entries.firstOrNull { it.index == idx } ?: ARM
    }
}

@Serializable
enum class LabAssay(val wire: String) {
    @SerialName("lcms") LCMS("lcms"),
    @SerialName("immuno") IMMUNO("immuno"),
    @SerialName("chemi") CHEMI("chemi");

    companion object {
        fun fromWire(value: String?): LabAssay? = entries.firstOrNull { it.wire == value }
    }
}

@Serializable
enum class CalibrationMethod(val wire: String) {
    @SerialName("off") OFF("off"),
    @SerialName("mipd") MIPD("mipd"),
    @SerialName("ekf") EKF("ekf"),
    @SerialName("ou_kalman") OU_KALMAN("ou_kalman"),
    @SerialName("bayes") BAYES("bayes"),
    @SerialName("mcmc") MCMC("mcmc");

    companion object {
        fun fromWire(value: String?): CalibrationMethod = when (value) {
            "off" -> OFF
            "ekf" -> EKF
            "ou_kalman" -> OU_KALMAN
            "bayes" -> BAYES
            "mcmc" -> MCMC
            "mipd" -> MIPD
            else -> MIPD
        }
    }
}

@Serializable
enum class CalibrationHistoryMode(val wire: String) {
    @SerialName("retrospective") RETROSPECTIVE("retrospective"),
    @SerialName("forward") FORWARD("forward");

    companion object {
        fun fromWire(value: String?): CalibrationHistoryMode =
            if (value == "forward") FORWARD else RETROSPECTIVE
    }
}

@Immutable
@Serializable
data class DoseEvent(
    val id: String,
    val route: Route,
    val timeH: Double,
    val doseMG: Double,
    val ester: Ester,
    val extras: Map<String, Double> = emptyMap(),
    val customName: String? = null,
    val updatedAt: Long? = null,
)

@Immutable
@Serializable
data class DoseTemplate(
    val id: String,
    val name: String,
    val route: Route,
    val ester: Ester,
    val doseMG: Double,
    val extras: Map<String, Double> = emptyMap(),
    val customName: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

@Immutable
@Serializable
data class LabResult(
    val id: String,
    val timeH: Double,
    val concValue: Double,
    val unit: String, // "pg/ml", "pmol/l", "ng/dl", "nmol/l"
    val assay: LabAssay? = null,
    val updatedAt: Long? = null,
)

@Immutable
@Serializable
data class PlanItem(
    val id: String,
    val route: Route,
    val ester: Ester,
    val doseMG: Double,
    val extras: Map<String, Double> = emptyMap(),
    val customName: String? = null,
    val everyDays: Double = 1.0,
    val timesPerDay: Int = 1,
)

@Immutable
@Serializable
data class SupplyItem(
    val id: String,
    val name: String,
    val route: Route,
    val ester: Ester,
    val customName: String? = null,
    val remaining: Double,
    val unit: String = "mg", // "mg", "tablets", "mL", "patches", "pumps"
    val unitDoseMG: Double = 1.0,
    val updatedAt: Long? = null,
)

@Immutable
@Serializable
data class TargetRange(
    val enabled: Boolean = true,
    val min: Double,
    val max: Double,
)

@Immutable
@Serializable
data class TargetRanges(
    val transfem: TargetRange = TargetRange(enabled = true, min = 100.0, max = 200.0),
    val transmasc: TargetRange = TargetRange(enabled = true, min = 300.0, max = 1000.0),
)

@Immutable
@Serializable
data class PKCustomParams(
    val e2_kClear: Double = 0.41,
    val e2_kClearInj: Double = 0.041,
    val e2_ff_EB: Double = 0.1092,
    val e2_ff_EV: Double = 0.0623,
    val e2_ff_EC: Double = 0.1173,
    val e2_ff_EN: Double = 0.12,
    val e2_ff_EU: Double = 0.04,
    val e2_oral_bio: Double = 0.03,
    val e2_sl_quick: Double = 0.01,
    val e2_sl_casual: Double = 0.04,
    val e2_sl_standard: Double = 0.11,
    val e2_sl_strict: Double = 0.18,
    val e2_gel_arm: Double = 0.05,
    val e2_gel_thigh: Double = 0.05,
    val e2_gel_scrotal: Double = 0.25,
    val t_kClear: Double = 0.5,
    val t_kClearInj: Double = 0.035,
    val t_ff_TC: Double = 0.043,
    val t_ff_TE: Double = 0.043,
    val t_ff_TU: Double = 0.043,
    val t_gel_arm: Double = 0.10,
    val t_gel_thigh: Double = 0.10,
    val t_gel_scrotal: Double = 0.50,
)

data class PKParams(
    val fracFast: Double,
    val k1Fast: Double,
    val k1Slow: Double,
    val k2: Double,
    val k2Slow: Double = 0.0,
    val k3: Double,
    val k3Fast: Double? = null,
    val f: Double,
    val rateMGh: Double,
    val fFast: Double,
    val fSlow: Double,
)

@Immutable
data class SimulationResult(
    val timeH: DoubleArray,
    val concPGmL_E2: DoubleArray,
    val concNGmL_CPA: DoubleArray,
    val concNGmL_BICA: DoubleArray,
    val adjunctConc: Map<Ester, DoubleArray>,
    val concNGdL_T: DoubleArray,
    val aucE2: Double,
)

@Immutable
data class CalibrationPoint(
    val lab: LabResult,
    val timeH: Double,
    val obsPgMl: Double,
    val predPgMl: Double,
    val ratio: Double,
)

@Immutable
data class CalibrationResult(
    val method: CalibrationMethod,
    val scale: Double,
    val kMul: Double,
    val halfLifeDeltaPct: Double,
    val n: Int,
    val fitErrPct: Double?,
    val points: List<CalibrationPoint>,
    val factorFn: (Double) -> Double,
    val errorSdFn: ((Double) -> Double)? = null,
    val latestInterval: Pair<Double, Double>? = null,
    val routeScales: Map<Route, Double>? = null,
)

enum class DoseAdvisoryKind { E2, T, CPA, E2_CPA }
enum class HormoneLevelAdvisoryKind { BOTH_LOW, BOTH_HIGH }

sealed class PlanDayStatus {
    data class Due(val done: Int, val total: Int) : PlanDayStatus()
    data class Taken(val done: Int) : PlanDayStatus()
    data class Rest(val nextTimeH: Double, val yesterday: Boolean) : PlanDayStatus()
}
