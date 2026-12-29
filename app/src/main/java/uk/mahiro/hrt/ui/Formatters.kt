package uk.mahiro.hrt.ui

import uk.mahiro.hrt.data.AppLang
import uk.mahiro.hrt.data.HrtAppData
import uk.mahiro.hrt.domain.AdvisoriesEngine
import uk.mahiro.hrt.domain.CalibrationMethod
import uk.mahiro.hrt.domain.DoseAdvisoryKind
import uk.mahiro.hrt.domain.DoseEvent
import uk.mahiro.hrt.domain.Ester
import uk.mahiro.hrt.domain.ExtraKey
import uk.mahiro.hrt.domain.GelSite
import uk.mahiro.hrt.domain.HRTMode
import uk.mahiro.hrt.domain.HormoneLevelAdvisoryKind
import uk.mahiro.hrt.domain.LabAssay
import uk.mahiro.hrt.domain.PkConstants
import uk.mahiro.hrt.domain.PlanItem
import uk.mahiro.hrt.domain.Route
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

object Formatters {

    fun routeLabel(route: Route, lang: AppLang): String = if (lang == AppLang.ZH) {
        when (route) {
            Route.INJECTION -> "注射 (IM)"
            Route.SC -> "皮下 (SC)"
            Route.ORAL -> "口服"
            Route.SUBLINGUAL -> "舌下"
            Route.GEL -> "凝胶"
            Route.PATCH_APPLY -> "贴片"
            Route.PATCH_REMOVE -> "移除贴片"
            Route.NASAL -> "鼻喷"
            Route.PELLET -> "埋植"
        }
    } else {
        when (route) {
            Route.INJECTION -> "Injection"
            Route.SC -> "SubQ"
            Route.ORAL -> "Oral"
            Route.SUBLINGUAL -> "Sublingual"
            Route.GEL -> "Gel"
            Route.PATCH_APPLY -> "Patch"
            Route.PATCH_REMOVE -> "Remove Patch"
            Route.NASAL -> "Nasal"
            Route.PELLET -> "Pellet"
        }
    }

    fun esterLabel(ester: Ester, customName: String?, lang: AppLang): String {
        if (ester == Ester.CUSTOM && !customName.isNullOrBlank()) return customName
        val meta = PkConstants.ESTER_INFO[ester]
        return if (lang == AppLang.ZH) meta?.zhName ?: ester.wire else meta?.enName ?: ester.wire
    }

    fun gelSiteLabel(site: GelSite, lang: AppLang): String = if (lang == AppLang.ZH) {
        when (site) {
            GelSite.ARM -> "手臂"
            GelSite.THIGH -> "大腿"
            GelSite.SCROTAL -> "阴囊"
        }
    } else {
        when (site) {
            GelSite.ARM -> "Arm"
            GelSite.THIGH -> "Thigh"
            GelSite.SCROTAL -> "Scrotal"
        }
    }

    fun calibrationMethodLabel(method: CalibrationMethod, lang: AppLang): String = if (lang == AppLang.ZH) {
        when (method) {
            CalibrationMethod.OFF -> "关闭校准"
            CalibrationMethod.MIPD -> "贝叶斯 MIPD（推荐）"
            CalibrationMethod.EKF -> "扩展卡尔曼 (EKF)"
            CalibrationMethod.OU_KALMAN -> "时变 OU-Kalman"
            CalibrationMethod.BAYES -> "全贝叶斯 (Full Bayes)"
            CalibrationMethod.MCMC -> "个人 PK (分途径 MCMC)"
        }
    } else {
        when (method) {
            CalibrationMethod.OFF -> "Off"
            CalibrationMethod.MIPD -> "Hybrid-MIPD (Recommended)"
            CalibrationMethod.EKF -> "EKF"
            CalibrationMethod.OU_KALMAN -> "OU-Kalman"
            CalibrationMethod.BAYES -> "Full Bayes"
            CalibrationMethod.MCMC -> "Personal PK (MCMC)"
        }
    }

    fun calibrationMethodDesc(method: CalibrationMethod, lang: AppLang): String = if (lang == AppLang.ZH) {
        when (method) {
            CalibrationMethod.OFF -> "直接使用标准药代动力学人群均值曲线，不做血检修正。"
            CalibrationMethod.MIPD -> "稳健 Student-t 贝叶斯拟合个人吸收幅度与清除半衰期，对异常单次血检抗干扰强。"
            CalibrationMethod.EKF -> "按时间递推的卡尔曼参数学习，平滑更新个人幅度与清除率。"
            CalibrationMethod.OU_KALMAN -> "允许个人灵敏度随时间缓慢漂移，最近一次血检权重更高。"
            CalibrationMethod.BAYES -> "对静态模型与时变漂移模型进行贝叶斯加权平均，并给出 90% 置信区间。"
            CalibrationMethod.MCMC -> "分别学习不同给药途径的个人吸收倍率与清除率，适合切换或混合给药方案。"
        }
    } else {
        when (method) {
            CalibrationMethod.OFF -> "Use population PK model with no lab adjustment."
            CalibrationMethod.MIPD -> "Robust Student-t Bayesian MAP for amplitude and clearance."
            CalibrationMethod.EKF -> "Sequential Extended Kalman Filter for amplitude and clearance."
            CalibrationMethod.OU_KALMAN -> "Time-varying Ornstein-Uhlenbeck filter for drifting sensitivity."
            CalibrationMethod.BAYES -> "Bayesian model averaging across static and drifting hypotheses."
            CalibrationMethod.MCMC -> "Learns separate scale factors per route alongside personal clearance."
        }
    }

    fun assayLabel(assay: LabAssay?, lang: AppLang): String = if (lang == AppLang.ZH) {
        when (assay) {
            LabAssay.LCMS -> "液质联用 (LC-MS/MS)"
            LabAssay.IMMUNO -> "免疫分析法"
            LabAssay.CHEMI -> "化学发光法"
            null -> "未指定"
        }
    } else {
        when (assay) {
            LabAssay.LCMS -> "LC-MS/MS"
            LabAssay.IMMUNO -> "Immunoassay"
            LabAssay.CHEMI -> "Chemiluminescence"
            null -> "Not specified"
        }
    }

    fun doseAdvisoryText(kind: DoseAdvisoryKind, lang: AppLang): Pair<String, String> = if (lang == AppLang.ZH) {
        when (kind) {
            DoseAdvisoryKind.CPA -> "醋酸环丙孕酮 (CPA) 近期剂量偏高" to
                "近 14 天日均 CPA 超过 12.5 mg/天。更高剂量通常不会带来更强的抗雄效果，但会显著增加泌乳素升高、肝损伤及脑膜瘤风险，建议咨询医生评估。"
            DoseAdvisoryKind.E2 -> "雌二醇近期剂量高于常规范围" to
                "近期记录的雌二醇日均或周均剂量高于常见推荐上限，高剂量雌激素可能增加静脉血栓等风险，请结合血检结果与医生沟通。"
            DoseAdvisoryKind.E2_CPA -> "雌二醇与醋酸环丙孕酮剂量均偏高" to
                "近期雌二醇与 CPA 剂量均高于常规推荐范围，请留意血栓、肝功能及泌乳素风险，并尽快结合化验单咨询医生。"
            DoseAdvisoryKind.T -> "睾酮近期剂量高于常规范围" to
                "近期记录的睾酮剂量高于常规上限，请留意红细胞压积 (HCT) 升高及心血管风险，并结合血检咨询医生。"
        }
    } else {
        when (kind) {
            DoseAdvisoryKind.CPA -> "High recent cyproterone acetate (CPA) dose" to
                "Trailing 14-day average CPA exceeds 12.5 mg/day. Higher doses rarely add extra suppression and carry higher prolactin, liver, and meningioma risks."
            DoseAdvisoryKind.E2 -> "High recent estradiol dose" to
                "Recent logged estradiol exceeds usual reference ceilings. Consider reviewing blood tests with a clinician."
            DoseAdvisoryKind.E2_CPA -> "Both estradiol and CPA doses are high" to
                "Both estradiol and CPA exceed usual reference ceilings. Please review your regimen and labs with a clinician."
            DoseAdvisoryKind.T -> "High recent testosterone dose" to
                "Recent logged testosterone exceeds usual reference ceilings. Monitor hematocrit and consult a clinician."
        }
    }

    fun hormoneAdvisoryText(kind: HormoneLevelAdvisoryKind, lang: AppLang): Pair<String, String> = if (lang == AppLang.ZH) {
        when (kind) {
            HormoneLevelAdvisoryKind.BOTH_LOW -> "最新血检雌二醇与睾酮同时偏低" to
                "近期血检显示 E2 (< 30 pg/mL) 与 T (< 50 ng/dL) 均处于低水平，长期性激素缺乏可能影响骨密度与精力，建议咨询医生。"
            HormoneLevelAdvisoryKind.BOTH_HIGH -> "最新血检雌二醇与睾酮同时偏高" to
                "近期血检显示 E2 (> 300 pg/mL) 与 T (> 300 ng/dL) 均偏高，建议核对抽血时机、化验单位并与医生讨论。"
        }
    } else {
        when (kind) {
            HormoneLevelAdvisoryKind.BOTH_LOW -> "Recent labs show both E2 and T are low" to
                "Both estradiol (< 30 pg/mL) and testosterone (< 50 ng/dL) are low. Prolonged sex-hormone deficiency can affect bone health; consult a clinician."
            HormoneLevelAdvisoryKind.BOTH_HIGH -> "Recent labs show both E2 and T are high" to
                "Both estradiol (> 300 pg/mL) and testosterone (> 300 ng/dL) are elevated. Double-check draw timing and review with a clinician."
        }
    }

    fun doseLevelLabel(level: PkConstants.DoseLevel, lang: AppLang): String = if (lang == AppLang.ZH) {
        when (level) {
            PkConstants.DoseLevel.LOW -> "参考档位：低剂量"
            PkConstants.DoseLevel.MEDIUM -> "参考档位：中等剂量"
            PkConstants.DoseLevel.HIGH -> "参考档位：偏高剂量"
            PkConstants.DoseLevel.VERY_HIGH -> "参考档位：极高剂量"
            PkConstants.DoseLevel.ABOVE -> "参考档位：超出常规上限"
        }
    } else {
        when (level) {
            PkConstants.DoseLevel.LOW -> "Reference: Low dose"
            PkConstants.DoseLevel.MEDIUM -> "Reference: Medium dose"
            PkConstants.DoseLevel.HIGH -> "Reference: High dose"
            PkConstants.DoseLevel.VERY_HIGH -> "Reference: Very high dose"
            PkConstants.DoseLevel.ABOVE -> "Reference: Above usual ceiling"
        }
    }

    fun formatFreq(item: PlanItem, lang: AppLang): String {
        val preset = PkConstants.FREQUENCIES.firstOrNull {
            abs(it.everyDays - item.everyDays) < 1e-4 && it.timesPerDay == item.timesPerDay
        }
        if (preset != null) return if (lang == AppLang.ZH) preset.zhLabel else preset.enLabel
        return if (item.everyDays <= 1.0) {
            if (lang == AppLang.ZH) "每日 ${item.timesPerDay} 次" else "${item.timesPerDay}× daily"
        } else {
            val d = if (item.everyDays == item.everyDays.toInt().toDouble()) "${item.everyDays.toInt()}" else String.format(Locale.US, "%.1f", item.everyDays)
            if (lang == AppLang.ZH) "每 $d 天" else "Every $d days"
        }
    }

    fun formatDueDay(nextTimeH: Double, nowH: Double, lang: AppLang): String {
        val diffDays = (AdvisoriesEngine.localDay(nextTimeH) - AdvisoriesEngine.localDay(nowH)).toInt()
        return if (lang == AppLang.ZH) {
            when (diffDays) {
                0 -> "今天"
                1 -> "明天"
                2 -> "后天"
                else -> formatShortDate(nextTimeH, lang)
            }
        } else {
            when (diffDays) {
                0 -> "today"
                1 -> "tomorrow"
                else -> formatShortDate(nextTimeH, lang)
            }
        }
    }

    fun formatDoseAmount(event: DoseEvent, lang: AppLang): String {
        if (event.route == Route.PATCH_REMOVE) {
            return if (lang == AppLang.ZH) "移除贴片" else "Patch removed"
        }
        if (event.route == Route.PATCH_APPLY) {
            val rate = event.extras[ExtraKey.RELEASE_RATE_UG_PER_DAY]
            if (rate != null && rate > 0.0) {
                val wear = event.extras[ExtraKey.PATCH_WEAR_H]?.let { " · ${trimZero(it / 24.0)}d" } ?: ""
                return "${trimZero(rate)} µg/day$wear"
            }
        }
        val base = "${trimZero(event.doseMG)} mg"
        if (!PkConstants.hasNoHormoneEquivalent(event.ester) && event.ester != Ester.E2 && event.ester != Ester.T) {
            val eq = event.doseMG * PkConstants.getToHormoneFactor(event.ester)
            val hormone = if (PkConstants.isTestosteroneEster(event.ester)) "T" else "E2"
            val eqStr = String.format(Locale.US, "%.2f", eq)
            return if (lang == AppLang.ZH) "$base（约 $hormone $eqStr mg）" else "$base ($hormone eq: $eqStr mg)"
        }
        return base
    }

    fun trimZero(v: Double): String {
        val r = (v * 1000.0).roundToInt() / 1000.0
        return if (r == r.toLong().toDouble()) r.toLong().toString() else String.format(Locale.US, "%.3f", r).trimEnd('0').trimEnd('.')
    }

    fun primaryUnit(data: HrtAppData): String = when (data.mode) {
        HRTMode.TRANSFEM -> if (data.usePmolForE2) "pmol/L" else "pg/mL"
        HRTMode.TRANSMASC -> if (data.useNmolForT) "nmol/L" else "ng/dL"
    }

    fun convertPrimary(canonicalVal: Double, data: HrtAppData): Double = when (data.mode) {
        HRTMode.TRANSFEM -> PkConstants.fromCanonicalE2PgMl(canonicalVal, data.usePmolForE2)
        HRTMode.TRANSMASC -> PkConstants.fromCanonicalTNgDl(canonicalVal, data.useNmolForT)
    }

    fun levelZoneLabel(canonicalVal: Double, data: HrtAppData): String {
        val isZh = data.lang == AppLang.ZH
        val range = if (data.mode == HRTMode.TRANSMASC) data.targetRanges.transmasc else data.targetRanges.transfem
        if (canonicalVal <= 0.1) return if (isZh) "暂无估算数据" else "No estimate yet"
        if (range.enabled) {
            if (canonicalVal < range.min) return if (isZh) "低于目标范围" else "Below target range"
            if (canonicalVal > range.max) return if (isZh) "高于目标范围" else "Above target range"
            return if (isZh) "处于目标范围内" else "Within target range"
        }
        return if (data.mode == HRTMode.TRANSFEM) {
            when {
                canonicalVal < 50.0 -> if (isZh) "低水平" else "Low level"
                canonicalVal < 150.0 -> if (isZh) "卵泡期水平" else "Follicular-phase level"
                canonicalVal < 350.0 -> if (isZh) "黄体期水平" else "Luteal-phase level"
                else -> if (isZh) "高水平" else "High level"
            }
        } else {
            when {
                canonicalVal < 300.0 -> if (isZh) "偏低水平" else "Low level"
                canonicalVal <= 1000.0 -> if (isZh) "男性参考范围" else "Male reference range"
                else -> if (isZh) "高于参考范围" else "Above reference range"
            }
        }
    }

    fun formatDateHeader(timeH: Double, lang: AppLang): String {
        val pattern = if (lang == AppLang.ZH) "yyyy年M月d日" else "MMM d, yyyy"
        return SimpleDateFormat(pattern, if (lang == AppLang.ZH) Locale.SIMPLIFIED_CHINESE else Locale.US)
            .format(Date((timeH * 3600_000.0).toLong()))
    }

    fun formatTimeHm(timeH: Double): String =
        SimpleDateFormat("HH:mm", Locale.US).format(Date((timeH * 3600_000.0).toLong()))

    fun formatShortDate(timeH: Double, lang: AppLang): String {
        val pattern = if (lang == AppLang.ZH) "M/d" else "MMM d"
        return SimpleDateFormat(pattern, if (lang == AppLang.ZH) Locale.SIMPLIFIED_CHINESE else Locale.US)
            .format(Date((timeH * 3600_000.0).toLong()))
    }

    fun formatDateTime(timeH: Double, lang: AppLang): String {
        val pattern = if (lang == AppLang.ZH) "yyyy/M/d HH:mm" else "MMM d, yyyy HH:mm"
        return SimpleDateFormat(pattern, if (lang == AppLang.ZH) Locale.SIMPLIFIED_CHINESE else Locale.US)
            .format(Date((timeH * 3600_000.0).toLong()))
    }
}
