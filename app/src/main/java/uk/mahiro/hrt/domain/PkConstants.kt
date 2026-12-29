package uk.mahiro.hrt.domain

import kotlin.math.ln

object PkConstants {
    val T_ESTERS: Set<Ester> = setOf(Ester.T, Ester.TC, Ester.TE, Ester.TU)
    val ESTROGEN_ESTERS: Set<Ester> = setOf(Ester.E2, Ester.EB, Ester.EV, Ester.EC, Ester.EN, Ester.EU)
    val UNMODELLED_DRUGS: Set<Ester> = setOf(Ester.MPA, Ester.RLX, Ester.CUSTOM)
    val GNRH_AGONISTS: Set<Ester> = setOf(Ester.LEUP, Ester.TRIP)
    val MODELED_ADJUNCTS: Set<Ester> = setOf(
        Ester.CPA, Ester.BICA, Ester.SPIRO, Ester.P4,
        Ester.ANA, Ester.LET, Ester.EXE, Ester.LEUP, Ester.TRIP,
    )
    val TRANSMASC_ONLY_DRUGS: Set<Ester> = setOf(
        Ester.T, Ester.TC, Ester.TE, Ester.TU, Ester.ANA, Ester.LET, Ester.EXE,
    )

    /** Threshold below which CPA / adjunct readings display as "--" (matches upstream CPA_MIN_NGML). */
    const val CPA_MIN_NGML = 0.05

    fun isTestosteroneEster(e: Ester): Boolean = e in T_ESTERS
    fun isEstradiolEster(e: Ester): Boolean = e in ESTROGEN_ESTERS
    fun isUnmodelledDrug(e: Ester): Boolean = e in UNMODELLED_DRUGS
    fun isModeledAdjunct(e: Ester): Boolean = e in MODELED_ADJUNCTS
    fun hasNoHormoneEquivalent(e: Ester): Boolean = e !in ESTROGEN_ESTERS && e !in T_ESTERS

    const val BODY_WEIGHT_KG_MIN = 20.0
    const val BODY_WEIGHT_KG_MAX = 400.0
    const val DOSE_MG_MAX = 10000.0
    const val BIRTH_YEAR_MIN = 1900

    // Unit conversion constants
    const val E2_PG_TO_PMOL = 3.6713
    const val T_NGDL_TO_NMOLL = 0.03467 // 1 ng/dL = 1 / 28.842 nmol/L

    fun toCanonicalE2PgMl(value: Double, unit: String): Double =
        if (unit.equals("pmol/l", true)) value / E2_PG_TO_PMOL else value

    fun toCanonicalTNgDl(value: Double, unit: String): Double =
        if (unit.equals("nmol/l", true)) value / T_NGDL_TO_NMOLL else value

    fun fromCanonicalE2PgMl(pgMl: Double, usePmol: Boolean): Double =
        if (usePmol) pgMl * E2_PG_TO_PMOL else pgMl

    fun fromCanonicalTNgDl(ngDl: Double, useNmol: Boolean): Double =
        if (useNmol) ngDl * T_NGDL_TO_NMOLL else ngDl

    fun isTLabUnit(unit: String): Boolean =
        unit.equals("ng/dl", true) || unit.equals("nmol/l", true)

    // Core Vd (L/kg)
    const val VD_PER_KG_E2 = 2.0
    const val VD_PER_KG_CPA = 14.0
    const val VD_PER_KG_BICA = 2.295
    const val VD_PER_KG_P4 = 7.3
    const val VD_PER_KG_SPIRO = 6.6
    const val VD_PER_KG_ANA = 1.0
    const val VD_PER_KG_LET = 0.95
    const val VD_PER_KG_EXE = 8.1
    const val VD_PER_KG_LEUP = 27.0 / 70.0
    const val VD_PER_KG_TRIP = 35.0 / 70.0
    const val VD_PER_KG_T = 1.0

    const val K_CLEAR_E2_DEFAULT = 0.41
    const val DEPOT_K1_CORR = 1.0

    fun vdPerKGFor(e: Ester): Double = when (e) {
        Ester.CPA -> VD_PER_KG_CPA
        Ester.BICA -> VD_PER_KG_BICA
        Ester.P4 -> VD_PER_KG_P4
        Ester.SPIRO -> VD_PER_KG_SPIRO
        Ester.ANA -> VD_PER_KG_ANA
        Ester.LET -> VD_PER_KG_LET
        Ester.EXE -> VD_PER_KG_EXE
        Ester.LEUP -> VD_PER_KG_LEUP
        Ester.TRIP -> VD_PER_KG_TRIP
        else -> if (isTestosteroneEster(e)) VD_PER_KG_T else VD_PER_KG_E2
    }

    data class EsterMeta(val enName: String, val zhName: String, val mw: Double, val brandHint: String = "")

    val ESTER_INFO: Map<Ester, EsterMeta> = mapOf(
        Ester.E2 to EsterMeta("Estradiol", "雌二醇 (E2)", 272.38, "Estrofem / 爱斯妥"),
        Ester.EB to EsterMeta("Estradiol Benzoate", "苯甲酸雌二醇 (EB)", 376.50, "苯甲酸雌二醇注射液"),
        Ester.EV to EsterMeta("Estradiol Valerate", "戊酸雌二醇 (EV)", 356.50, "补佳乐 / Progynon Depot"),
        Ester.EC to EsterMeta("Estradiol Cypionate", "环戊丙酸雌二醇 (EC)", 396.58, "Depo-Estradiol"),
        Ester.EN to EsterMeta("Estradiol Enanthate", "庚酸雌二醇 (EN)", 384.56, "EEn"),
        Ester.EU to EsterMeta("Estradiol Undecylate", "十一酸雌二醇 (EU)", 440.66, "Beta"),
        Ester.CPA to EsterMeta("Cyproterone Acetate", "醋酸环丙孕酮 (CPA)", 416.94, "色普龙 / Androcur"),
        Ester.SPIRO to EsterMeta("Spironolactone", "螺内酯 (Spiro)", 416.57, "安体舒通"),
        Ester.BICA to EsterMeta("Bicalutamide", "比卡鲁胺 (Bica)", 430.37, "康士得 / Casodex"),
        Ester.P4 to EsterMeta("Progesterone", "黄体酮 (P4)", 314.46, "益玛欣 / Prometrium"),
        Ester.ANA to EsterMeta("Anastrozole", "阿那曲唑", 293.37, "瑞宁得"),
        Ester.LET to EsterMeta("Letrozole", "来曲唑", 285.30, "弗隆"),
        Ester.EXE to EsterMeta("Exemestane", "依西美坦", 296.40, "阿诺新"),
        Ester.MPA to EsterMeta("Medroxyprogesterone", "醋酸甲羟孕酮 (MPA)", 386.52, "安宫黄体酮"),
        Ester.LEUP to EsterMeta("Leuprorelin", "亮丙瑞林", 1209.42, "抑那通 / Lupron"),
        Ester.TRIP to EsterMeta("Triptorelin", "曲普瑞林", 1311.45, "达菲林 / Trelstar"),
        Ester.RLX to EsterMeta("Raloxifene", "雷洛昔芬", 473.58, "易维特"),
        Ester.CUSTOM to EsterMeta("Custom medication", "自定义药物", 1.0, ""),
        Ester.T to EsterMeta("Testosterone", "睾酮 (T)", 288.42, "AndroGel"),
        Ester.TC to EsterMeta("Testosterone Cypionate", "环戊丙酸睾酮 (TC)", 412.60, "Depo-Testosterone"),
        Ester.TE to EsterMeta("Testosterone Enanthate", "庚酸睾酮 (TE)", 400.59, "Xyosted / Delatestryl"),
        Ester.TU to EsterMeta("Testosterone Undecanoate", "十一酸睾酮 (TU)", 456.70, "Nebido / Aveed"),
    )

    fun getToHormoneFactor(ester: Ester): Double {
        if (ester == Ester.E2) return 1.0
        if (isTestosteroneEster(ester)) {
            val tMw = ESTER_INFO[Ester.T]!!.mw
            val eMw = ESTER_INFO[ester]?.mw ?: tMw
            return tMw / eMw
        }
        if (hasNoHormoneEquivalent(ester)) return 1.0
        val e2Mw = ESTER_INFO[Ester.E2]!!.mw
        val eMw = ESTER_INFO[ester]?.mw ?: e2Mw
        return e2Mw / eMw
    }

    // E2 two-part depot
    val E2_DEPOT_FRAC_FAST = mapOf(
        Ester.EB to 0.9, Ester.EV to 0.4, Ester.EC to 0.229164549,
        Ester.EN to 0.05, Ester.EU to 0.08, Ester.E2 to 1.0,
    )
    val E2_DEPOT_K1_FAST = mapOf(
        Ester.EB to 0.144, Ester.EV to 0.0216, Ester.EC to 0.005035046,
        Ester.EN to 0.001, Ester.EU to 0.006, Ester.E2 to 0.5,
    )
    val E2_DEPOT_K1_SLOW = mapOf(
        Ester.EB to 0.114, Ester.EV to 0.0138, Ester.EC to 0.004510574,
        Ester.EN to 0.005, Ester.EU to 0.0022, Ester.E2 to 0.0,
    )
    val E2_ESTER_K2 = mapOf(
        Ester.EB to 0.09, Ester.EV to 0.07, Ester.EC to 0.045,
        Ester.EN to 0.015, Ester.EU to 0.012, Ester.E2 to 0.0,
    )

    // Oral & sublingual E2
    const val ORAL_K_ABS_E2 = 0.32
    const val ORAL_K_ABS_EV = 0.05
    val ORAL_K_E1_POOL = ln(2.0) / 14.36
    const val ORAL_K_ABS_SL = 1.8
    const val ORAL_K_ELIM_SL = 1.2
    const val E2_GEL_K1 = 0.0193
    const val E2_PATCH_FALLBACK_K1 = 0.0075

    // Testosterone depot
    val T_DEPOT_FRAC_FAST = mapOf(Ester.TC to 0.35, Ester.TE to 0.4, Ester.TU to 0.0)
    val T_DEPOT_K1_FAST = mapOf(Ester.TC to 0.025, Ester.TE to 0.035, Ester.TU to ln(2.0) / (50.0 * 24.0))
    val T_DEPOT_K1_SLOW = mapOf(Ester.TC to 0.005, Ester.TE to 0.008, Ester.TU to ln(2.0) / (50.0 * 24.0))
    val T_ESTER_K2 = mapOf(Ester.TC to 0.2, Ester.TE to 0.2, Ester.TU to 0.036)
    const val T_GEL_K1 = 0.05
    const val T_PATCH_K1 = 0.03
    const val T_PATCH_F = 1.0

    // CPA oral two-phase (Androcur 50 mg SmPC)
    const val CPA_ALPHA = 0.25
    val CPA_BETA = ln(2.0) / 43.9
    const val CPA_W_FAST = 5.2786
    const val CPA_F = 0.88
    const val CPA_KA = 0.5
    val CPA_W_SLOW = (14.0 / (0.0035 * 60.0) - CPA_W_FAST / CPA_ALPHA) * CPA_BETA

    // Bicalutamide oral (Casodex)
    val BICA_KE = ln(2.0) / (5.8 * 24.0)
    val BICA_KA: Double = run {
        var lo = BICA_KE + 1e-12
        var hi = 10.0
        repeat(200) {
            val mid = (lo + hi) / 2.0
            val tm = ln(mid / BICA_KE) / (mid - BICA_KE)
            if (tm > 31.0) lo = mid else hi = mid
        }
        (lo + hi) / 2.0
    }

    data class AdjunctOralPK(val f: Double, val ka: Double, val ke: Double)
    val ADJUNCT_ORAL_PK: Map<Ester, AdjunctOralPK> = mapOf(
        Ester.P4 to AdjunctOralPK(0.1, 1.5, ln(2.0) / 16.0),
        Ester.SPIRO to AdjunctOralPK(1.0, 0.7, ln(2.0) / 16.5),
        Ester.ANA to AdjunctOralPK(0.85, 2.5, ln(2.0) / 40.0),
        Ester.LET to AdjunctOralPK(0.98, 3.72, ln(2.0) / 48.0),
        Ester.EXE to AdjunctOralPK(0.42, 2.17, ln(2.0) / 24.0),
    )

    // Gel unit presets (matches src/utils/gelUnits.ts)
    data class GelPreset(val id: String, val zhName: String, val enName: String, val unitZh: String, val unitEn: String, val mgPerUnit: Double)
    val GEL_PRESETS = listOf(
        GelPreset("oestrogel-cn", "爱斯妥 (0.06% 计量尺)", "Oestrogel CN (ruler)", "计量尺", "ruler", 1.5),
        GelPreset("oestrogel-pump", "Oestrogel / EstroGel (泵)", "Oestrogel / EstroGel (pump)", "泵", "pump", 0.75),
        GelPreset("sandrena-05", "Sandrena 0.5 g 袋装", "Sandrena 0.5 g sachet", "袋", "sachet", 0.5),
        GelPreset("sandrena-1", "Sandrena 1 g 袋装", "Sandrena 1 g sachet", "袋", "sachet", 1.0),
        GelPreset("divigel-05", "Divigel 0.5 g 袋装", "Divigel 0.5 g sachet", "袋", "sachet", 0.5),
        GelPreset("divigel-1", "Divigel 1 g 袋装", "Divigel 1 g sachet", "袋", "sachet", 1.0),
        GelPreset("generic-006", "通用 0.06% 凝胶 (克)", "Generic 0.06% gel (g)", "g", "g", 0.6),
    )

    val PATCH_RATE_PRESETS = listOf(25.0, 37.5, 50.0, 75.0, 100.0)

    // Dose reference thresholds (TransfemScience Table 5)
    enum class DoseLevel { LOW, MEDIUM, HIGH, VERY_HIGH, ABOVE }
    fun classifyE2Dose(route: Route, amount: Double, isPatchRateUg: Boolean = false): DoseLevel? {
        if (amount <= 0.0) return null
        val thresholds = when (route) {
            Route.ORAL -> listOf(2.0, 4.0, 8.0, 12.0)
            Route.SUBLINGUAL -> listOf(1.0, 2.0, 4.0, 6.0)
            Route.GEL -> listOf(1.5, 3.0, 6.0, 9.0)
            Route.PATCH_APPLY -> if (isPatchRateUg) listOf(100.0, 200.0, 400.0, 600.0) else return null
            else -> return null
        }
        return when {
            amount <= thresholds[0] -> DoseLevel.LOW
            amount <= thresholds[1] -> DoseLevel.MEDIUM
            amount <= thresholds[2] -> DoseLevel.HIGH
            amount <= thresholds[3] -> DoseLevel.VERY_HIGH
            else -> DoseLevel.ABOVE
        }
    }

    data class FrequencyPreset(val key: String, val everyDays: Double, val timesPerDay: Int, val zhLabel: String, val enLabel: String)
    val FREQUENCIES = listOf(
        FrequencyPreset("d1", 1.0, 1, "每日 1 次", "Once daily"),
        FrequencyPreset("d2", 1.0, 2, "每日 2 次", "Twice daily"),
        FrequencyPreset("d3", 1.0, 3, "每日 3 次", "3× daily"),
        FrequencyPreset("e2", 2.0, 1, "每 2 天", "Every 2 days"),
        FrequencyPreset("e3", 3.0, 1, "每 3 天", "Every 3 days"),
        FrequencyPreset("e3.5", 3.5, 1, "每 3.5 天", "Every 3.5 days"),
        FrequencyPreset("e5", 5.0, 1, "每 5 天", "Every 5 days"),
        FrequencyPreset("e7", 7.0, 1, "每 7 天", "Every 7 days"),
        FrequencyPreset("e10", 10.0, 1, "每 10 天", "Every 10 days"),
        FrequencyPreset("e14", 14.0, 1, "每 14 天", "Every 14 days"),
        FrequencyPreset("e28", 28.0, 1, "每 28 天", "Every 28 days"),
        FrequencyPreset("e84", 84.0, 1, "每 84 天", "Every 84 days"),
    )

    fun routesForMode(mode: HRTMode, includeRemove: Boolean = false): List<Route> = when (mode) {
        HRTMode.TRANSFEM -> buildList {
            add(Route.INJECTION)
            add(Route.ORAL)
            add(Route.SUBLINGUAL)
            add(Route.GEL)
            add(Route.PATCH_APPLY)
            if (includeRemove) add(Route.PATCH_REMOVE)
        }
        HRTMode.TRANSMASC -> listOf(Route.INJECTION, Route.SC, Route.GEL, Route.ORAL, Route.NASAL, Route.PELLET)
    }

    fun drugsFor(mode: HRTMode, route: Route): List<Ester> = when (mode) {
        HRTMode.TRANSFEM -> when (route) {
            Route.INJECTION -> listOf(Ester.EV, Ester.EB, Ester.EC, Ester.EN, Ester.EU, Ester.LEUP, Ester.TRIP, Ester.CUSTOM)
            Route.ORAL -> listOf(Ester.EV, Ester.E2, Ester.CPA, Ester.SPIRO, Ester.BICA, Ester.P4, Ester.MPA, Ester.RLX, Ester.CUSTOM)
            Route.SUBLINGUAL -> listOf(Ester.E2, Ester.EV)
            Route.GEL -> listOf(Ester.E2)
            Route.PATCH_APPLY, Route.PATCH_REMOVE -> listOf(Ester.E2)
            else -> listOf(Ester.E2, Ester.CUSTOM)
        }
        HRTMode.TRANSMASC -> when (route) {
            Route.INJECTION, Route.SC -> listOf(Ester.TC, Ester.TE, Ester.TU, Ester.LEUP, Ester.TRIP, Ester.CUSTOM)
            Route.ORAL -> listOf(Ester.TU, Ester.ANA, Ester.LET, Ester.EXE, Ester.CUSTOM)
            Route.GEL -> listOf(Ester.T)
            Route.NASAL -> listOf(Ester.T)
            Route.PELLET -> listOf(Ester.T)
            Route.PATCH_APPLY, Route.PATCH_REMOVE -> listOf(Ester.T)
            else -> listOf(Ester.T, Ester.CUSTOM)
        }
    }

    fun usualDoseAndFreq(route: Route, ester: Ester): Pair<Double, FrequencyPreset> {
        val d1 = FREQUENCIES[0]
        val d2 = FREQUENCIES[1]
        val e35 = FREQUENCIES[5]
        val e7 = FREQUENCIES[7]
        val e28 = FREQUENCIES[10]
        return when {
            ester == Ester.CPA -> 12.5 to d1
            ester == Ester.SPIRO -> 50.0 to d2
            ester == Ester.BICA -> 25.0 to d1
            ester == Ester.P4 -> 100.0 to d1
            ester == Ester.ANA -> 1.0 to d1
            ester == Ester.LET -> 2.5 to d1
            ester == Ester.EXE -> 25.0 to d1
            ester == Ester.MPA -> 10.0 to d1
            ester in GNRH_AGONISTS -> 3.75 to e28
            ester == Ester.RLX -> 60.0 to d1
            ester == Ester.CUSTOM -> 1.0 to d1
            route == Route.PATCH_APPLY -> 100.0 to e35
            route == Route.PATCH_REMOVE -> 0.0 to e35
            route == Route.PELLET -> 450.0 to FREQUENCIES[11]
            route == Route.NASAL -> 11.0 to d2
            route == Route.INJECTION || route == Route.SC -> when (ester) {
                Ester.TU -> 1000.0 to FREQUENCIES[11]
                Ester.TC, Ester.TE -> 50.0 to e7
                else -> 5.0 to e7
            }
            route == Route.GEL -> (if (ester == Ester.T) 50.0 else 1.5) to d1
            else -> 2.0 to d1
        }
    }

    fun usageAdvisoryZh(route: Route, ester: Ester): String? = when {
        ester == Ester.CPA -> "醋酸环丙孕酮 (CPA) 建议低剂量使用（常见 12.5 mg/日或隔日），长期高剂量与脑膜瘤及肝毒性风险相关，请定期复查肝功能与泌乳素。"
        ester == Ester.BICA -> "比卡鲁胺可能引起肝酶升高，开始用药后建议定期监测肝功能；其半衰期约 5.8 天，默认不绘制曲线（可在设置中开启实验性模型）。"
        ester == Ester.SPIRO -> "螺内酯为保钾利尿剂，注意监测血钾与血压，避免与高钾补充剂同服。"
        ester == Ester.EU -> "十一酸雌二醇 (EU) 注射模型处于 Beta 阶段，半衰期极长（数周），请结合抽血结果谨慎参考。"
        ester in ESTROGEN_ESTERS && route == Route.INJECTION -> "注射类雌二醇制剂请严格无菌操作；乳腺癌高风险或严重肝功能不全者禁用。"
        ester in ESTROGEN_ESTERS && route == Route.ORAL -> "口服雌二醇经过肝脏首过代谢，血栓风险相对高于经皮/注射途径；请遵医嘱。"
        ester in T_ESTERS -> "睾酮治疗期间请定期复查血红蛋白/血细胞比容 (HCT)、血脂及肝功能。"
        else -> null
    }
}
