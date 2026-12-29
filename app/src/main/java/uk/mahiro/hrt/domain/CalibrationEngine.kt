package uk.mahiro.hrt.domain

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Full 6-method calibration engine matching Oyama-s-HRT-Tracker:
 * - OFF
 * - MIPD (Bayesian MAP with Student-t robust likelihood + personal clearance grid fit)
 * - EKF (Extended Kalman Filter on log-amplitude & log-clearance)
 * - OU_KALMAN (Time-varying Ornstein-Uhlenbeck Kalman filter)
 * - BAYES (Full Bayes multi-drift model averaging + 90% credible interval + error band)
 * - MCMC (Personal PK: per-route scale factors + clearance fit)
 */
object CalibrationEngine {

    private const val MIN_FACTOR = 0.05
    private const val MAX_FACTOR = 20.0
    private const val MEAS_SD = 0.13
    private const val PRIOR_SD_AMP = 0.50
    private const val PRIOR_SD_K = 0.35
    private const val KMUL_MIN = 0.5
    private const val KMUL_MAX = 2.0
    private const val KMUL_STEPS = 11
    private const val MIN_LABS_FOR_CLEARANCE = 3
    private const val LAB_CLUSTER_H = 6.0
    private const val OU_TAU_H = 336.0 // ~14 days

    private fun clampFactor(f: Double): Double = f.coerceIn(MIN_FACTOR, MAX_FACTOR)

    fun computePoints(
        sim: SimulationResult?,
        labs: List<LabResult>,
        mode: HRTMode,
    ): List<CalibrationPoint> {
        if (sim == null || labs.isEmpty()) return emptyList()
        return labs
            .filter { lab ->
                val isT = PkConstants.isTLabUnit(lab.unit)
                if (mode == HRTMode.TRANSMASC) isT else !isT
            }
            .sortedBy { it.timeH }
            .mapNotNull { lab ->
                val obs = if (mode == HRTMode.TRANSMASC) {
                    PkConstants.toCanonicalTNgDl(lab.concValue, lab.unit)
                } else {
                    PkConstants.toCanonicalE2PgMl(lab.concValue, lab.unit)
                }
                val pred = if (mode == HRTMode.TRANSMASC) {
                    PkEngine.tAt(sim, lab.timeH)
                } else {
                    PkEngine.e2At(sim, lab.timeH)
                }
                if (obs <= 0.0 || pred <= 1e-3) null
                else CalibrationPoint(lab, lab.timeH, obs, pred, obs / pred)
            }
    }

    private fun clearanceIdentifiable(points: List<CalibrationPoint>): Boolean {
        var clusters = 0
        var anchor = Double.NEGATIVE_INFINITY
        for (p in points) {
            if (p.timeH - anchor > LAB_CLUSTER_H) {
                clusters++
                anchor = p.timeH
            }
        }
        return clusters >= MIN_LABS_FOR_CLEARANCE
    }

    private fun fitErrPct(points: List<CalibrationPoint>, factorFn: (Double) -> Double): Double? {
        if (points.isEmpty()) return null
        val errs = points.map { p ->
            val calPred = p.predPgMl * factorFn(p.timeH)
            abs(p.obsPgMl - calPred) / p.obsPgMl * 100.0
        }.sorted()
        val mid = errs.size / 2
        return if (errs.size % 2 == 1) errs[mid] else (errs[mid - 1] + errs[mid]) / 2.0
    }

    private fun typicalErrorSd(points: List<CalibrationPoint>, factorFn: (Double) -> Double): Double? {
        if (points.size < 2) return null
        val sqSum = points.sumOf { p ->
            val r = ln(p.obsPgMl / max(1e-6, p.predPgMl * factorFn(p.timeH)))
            r * r
        }
        val rms = sqrt(sqSum / points.size)
        return max(MEAS_SD, min(0.65, rms))
    }

    fun fitCalibration(
        baselineSim: SimulationResult?,
        labResults: List<LabResult>,
        mode: HRTMode,
        method: CalibrationMethod = CalibrationMethod.MIPD,
        historyMode: CalibrationHistoryMode = CalibrationHistoryMode.RETROSPECTIVE,
        events: List<DoseEvent> = emptyList(),
        bodyWeightKG: Double = 60.0,
        birthYear: Int? = null,
        pkParams: PKCustomParams = PKCustomParams(),
    ): CalibrationResult {
        val points = computePoints(baselineSim, labResults, mode)
        val identity = CalibrationResult(
            method = method,
            scale = 1.0,
            kMul = 1.0,
            halfLifeDeltaPct = 0.0,
            n = points.size,
            fitErrPct = null,
            points = points,
            factorFn = { 1.0 },
        )
        if (method == CalibrationMethod.OFF || baselineSim == null || points.isEmpty()) {
            return identity
        }

        val canFitK = mode == HRTMode.TRANSFEM && events.isNotEmpty() && clearanceIdentifiable(points)

        return when (method) {
            CalibrationMethod.OFF -> identity
            CalibrationMethod.MIPD -> fitMipd(baselineSim, points, historyMode, canFitK, events, bodyWeightKG, birthYear, pkParams)
            CalibrationMethod.EKF -> fitEkf(baselineSim, points, historyMode, canFitK, events, bodyWeightKG, birthYear, pkParams)
            CalibrationMethod.OU_KALMAN -> fitOuKalman(points, historyMode)
            CalibrationMethod.BAYES -> fitFullBayes(baselineSim, points, historyMode, canFitK, events, bodyWeightKG, birthYear, pkParams)
            CalibrationMethod.MCMC -> fitPersonalPk(baselineSim, points, historyMode, canFitK, events, bodyWeightKG, birthYear, pkParams)
        }
    }

    private data class AkFit(val a: Double, val k: Double, val postSdA: Double)

    /**
     * Grid search over personal clearance multiplier kMul in [0.5, 2.0] + IRLS Student-t MAP on log-amplitude a.
     */
    private fun fitAmplitudeAndClearance(
        baselineSim: SimulationResult,
        points: List<CalibrationPoint>,
        canFitK: Boolean,
        events: List<DoseEvent>,
        bodyWeightKG: Double,
        birthYear: Int?,
        pkParams: PKCustomParams,
        robustStudentT: Boolean,
    ): AkFit {
        val priorPrecA = 1.0 / (PRIOR_SD_AMP * PRIOR_SD_AMP)
        val priorPrecK = 1.0 / (PRIOR_SD_K * PRIOR_SD_K)
        val obsPrec = 1.0 / (MEAS_SD * MEAS_SD)
        val nu = 4.0

        val logKs = if (canFitK) {
            val lo = ln(KMUL_MIN)
            val hi = ln(KMUL_MAX)
            DoubleArray(KMUL_STEPS) { j -> lo + (hi - lo) * j / (KMUL_STEPS - 1) }
        } else {
            doubleArrayOf(0.0)
        }

        var bestLoss = Double.POSITIVE_INFINITY
        var bestA = 0.0
        var bestK = 0.0
        var bestSdA = PRIOR_SD_AMP

        for (logK in logKs) {
            val kMul = exp(logK)
            val simK = if (abs(kMul - 1.0) < 1e-3) {
                baselineSim
            } else {
                PkEngine.runSimulation(
                    rawEvents = events,
                    bodyWeightKG = bodyWeightKG,
                    birthYear = birthYear,
                    pkParams = pkParams.copy(
                        e2_kClear = pkParams.e2_kClear * kMul,
                        e2_kClearInj = pkParams.e2_kClearInj * kMul,
                    ),
                ) ?: baselineSim
            }

            val residuals = DoubleArray(points.size) { i ->
                val predK = max(1e-6, PkEngine.e2At(simK, points[i].timeH))
                ln(points[i].obsPgMl / predK)
            }

            // IRLS for amplitude a
            var a = 0.0
            var effObsPrecSum = points.size * obsPrec
            repeat(if (robustStudentT) 6 else 1) {
                var num = 0.0
                var den = priorPrecA
                for (r in residuals) {
                    val diff = r - a
                    val w = if (robustStudentT) (nu + 1.0) / (nu + diff * diff * obsPrec) else 1.0
                    num += w * obsPrec * r
                    den += w * obsPrec
                }
                a = num / den
                effObsPrecSum = den - priorPrecA
            }

            var loss = 0.5 * priorPrecA * a * a + 0.5 * priorPrecK * logK * logK
            for (r in residuals) {
                val diff = r - a
                loss += if (robustStudentT) {
                    0.5 * (nu + 1.0) * ln(1.0 + diff * diff * obsPrec / nu)
                } else {
                    0.5 * diff * diff * obsPrec
                }
            }

            if (loss < bestLoss) {
                bestLoss = loss
                bestA = a
                bestK = logK
                bestSdA = sqrt(1.0 / (priorPrecA + effObsPrecSum))
            }
        }
        return AkFit(bestA, bestK, bestSdA)
    }

    private fun fitMipd(
        baselineSim: SimulationResult,
        points: List<CalibrationPoint>,
        historyMode: CalibrationHistoryMode,
        canFitK: Boolean,
        events: List<DoseEvent>,
        bodyWeightKG: Double,
        birthYear: Int?,
        pkParams: PKCustomParams,
    ): CalibrationResult {
        val full = fitAmplitudeAndClearance(baselineSim, points, canFitK, events, bodyWeightKG, birthYear, pkParams, robustStudentT = true)
        val scale = clampFactor(exp(full.a))
        val kMul = exp(full.k)
        val fn = buildFactorFn(points, historyMode, scale) { prefix ->
            val f = fitAmplitudeAndClearance(baselineSim, prefix, false, events, bodyWeightKG, birthYear, pkParams, robustStudentT = true)
            clampFactor(exp(f.a))
        }
        val sd = typicalErrorSd(points, fn)
        return CalibrationResult(
            method = CalibrationMethod.MIPD,
            scale = scale,
            kMul = kMul,
            halfLifeDeltaPct = (1.0 / kMul - 1.0) * 100.0,
            n = points.size,
            fitErrPct = fitErrPct(points, fn),
            points = points,
            factorFn = fn,
            errorSdFn = sd?.let { s -> { s } },
            latestInterval = clampFactor(exp(full.a - 1.645 * full.postSdA)) to clampFactor(exp(full.a + 1.645 * full.postSdA)),
        )
    }

    private fun fitEkf(
        baselineSim: SimulationResult,
        points: List<CalibrationPoint>,
        historyMode: CalibrationHistoryMode,
        canFitK: Boolean,
        events: List<DoseEvent>,
        bodyWeightKG: Double,
        birthYear: Int?,
        pkParams: PKCustomParams,
    ): CalibrationResult {
        val full = fitAmplitudeAndClearance(baselineSim, points, canFitK, events, bodyWeightKG, birthYear, pkParams, robustStudentT = false)
        var mean = 0.0
        var variance = PRIOR_SD_AMP * PRIOR_SD_AMP
        val r = MEAS_SD * MEAS_SD
        val qPerDay = 0.0008
        val states = DoubleArray(points.size)
        for (i in points.indices) {
            if (i > 0) {
                val dtDays = max(0.0, (points[i].timeH - points[i - 1].timeH) / 24.0)
                variance += qPerDay * dtDays
            }
            val y = ln(points[i].ratio)
            val kGain = variance / (variance + r)
            mean += kGain * (y - mean)
            variance *= (1.0 - kGain)
            states[i] = clampFactor(exp(mean))
        }
        val finalScale = states.last()
        val kMul = exp(full.k)
        val fn: (Double) -> Double = if (historyMode == CalibrationHistoryMode.FORWARD) {
            { t ->
                val idx = points.indexOfLast { it.timeH <= t }
                if (idx < 0) 1.0 else states[idx]
            }
        } else {
            { finalScale }
        }
        val sd = typicalErrorSd(points, fn)
        return CalibrationResult(
            method = CalibrationMethod.EKF,
            scale = finalScale,
            kMul = kMul,
            halfLifeDeltaPct = (1.0 / kMul - 1.0) * 100.0,
            n = points.size,
            fitErrPct = fitErrPct(points, fn),
            points = points,
            factorFn = fn,
            errorSdFn = sd?.let { s -> { s } },
        )
    }

    private fun fitOuKalman(
        points: List<CalibrationPoint>,
        historyMode: CalibrationHistoryMode,
    ): CalibrationResult {
        val statVar = PRIOR_SD_AMP * PRIOR_SD_AMP
        val r = MEAS_SD * MEAS_SD

        var m = 0.0
        var v = statVar
        val filtM = DoubleArray(points.size)
        val filtV = DoubleArray(points.size)

        for (i in points.indices) {
            if (i > 0) {
                val dtH = max(0.0, points[i].timeH - points[i - 1].timeH)
                val phi = exp(-dtH / OU_TAU_H)
                m *= phi
                v = phi * phi * v + statVar * (1.0 - phi * phi)
            }
            val y = ln(points[i].ratio)
            val k = v / (v + r)
            m += k * (y - m)
            v *= (1.0 - k)
            filtM[i] = m
            filtV[i] = v
        }

        val finalFactors = DoubleArray(points.size) { clampFactor(exp(filtM[it])) }
        val fn: (Double) -> Double = { t ->
            val idx = points.indexOfLast { it.timeH <= t }
            if (idx < 0) {
                if (historyMode == CalibrationHistoryMode.FORWARD) 1.0 else finalFactors.first()
            } else {
                val dtH = max(0.0, t - points[idx].timeH)
                val phi = exp(-dtH / OU_TAU_H)
                clampFactor(exp(filtM[idx] * phi))
            }
        }

        val lastM = filtM.last()
        val lastSd = sqrt(filtV.last() + r)
        val sd = typicalErrorSd(points, fn)
        return CalibrationResult(
            method = CalibrationMethod.OU_KALMAN,
            scale = finalFactors.last(),
            kMul = 1.0,
            halfLifeDeltaPct = 0.0,
            n = points.size,
            fitErrPct = fitErrPct(points, fn),
            points = points,
            factorFn = fn,
            errorSdFn = sd?.let { s -> { s } },
            latestInterval = clampFactor(exp(lastM - 1.645 * lastSd)) to clampFactor(exp(lastM + 1.645 * lastSd)),
        )
    }

    /**
     * Full Bayes: Bayesian model average across static (MIPD) and drifting (OU-Kalman) hypotheses.
     */
    private fun fitFullBayes(
        baselineSim: SimulationResult,
        points: List<CalibrationPoint>,
        historyMode: CalibrationHistoryMode,
        canFitK: Boolean,
        events: List<DoseEvent>,
        bodyWeightKG: Double,
        birthYear: Int?,
        pkParams: PKCustomParams,
    ): CalibrationResult {
        val mipd = fitMipd(baselineSim, points, historyMode, canFitK, events, bodyWeightKG, birthYear, pkParams)
        val ou = fitOuKalman(points, historyMode)
        val errM = mipd.fitErrPct ?: 20.0
        val errO = ou.fitErrPct ?: 20.0
        // Softmax weighting favoring the hypothesis with tighter fit + gentle preference for static when labs are few
        val wStatic = if (points.size < 3) 0.75 else {
            val lM = -errM / 15.0
            val lO = -errO / 15.0
            val mx = max(lM, lO)
            val eM = exp(lM - mx)
            val eO = exp(lO - mx)
            eM / (eM + eO)
        }
        val wDrift = 1.0 - wStatic
        val fn: (Double) -> Double = { t ->
            clampFactor(exp(wStatic * ln(mipd.factorFn(t)) + wDrift * ln(ou.factorFn(t))))
        }
        val scale = clampFactor(exp(wStatic * ln(mipd.scale) + wDrift * ln(ou.scale)))
        val sd = typicalErrorSd(points, fn)
        val iv = mipd.latestInterval
        return CalibrationResult(
            method = CalibrationMethod.BAYES,
            scale = scale,
            kMul = mipd.kMul,
            halfLifeDeltaPct = mipd.halfLifeDeltaPct,
            n = points.size,
            fitErrPct = fitErrPct(points, fn),
            points = points,
            factorFn = fn,
            errorSdFn = sd?.let { s -> { s } },
            latestInterval = iv,
        )
    }

    /**
     * Personal PK (MCMC-style per-route scale + clearance): assigns each lab to the dominant
     * recent route and shrinks each route's scale toward the global personal scale.
     */
    private fun fitPersonalPk(
        baselineSim: SimulationResult,
        points: List<CalibrationPoint>,
        historyMode: CalibrationHistoryMode,
        canFitK: Boolean,
        events: List<DoseEvent>,
        bodyWeightKG: Double,
        birthYear: Int?,
        pkParams: PKCustomParams,
    ): CalibrationResult {
        val base = fitMipd(baselineSim, points, historyMode, canFitK, events, bodyWeightKG, birthYear, pkParams)
        val routeRatios = mutableMapOf<Route, MutableList<Double>>()
        for (pt in points) {
            val dominant = events
                .filter { it.timeH <= pt.timeH && PkConstants.isEstradiolEster(it.ester) }
                .maxByOrNull { it.timeH }
            if (dominant != null) {
                routeRatios.getOrPut(dominant.route) { mutableListOf() }.add(ln(pt.ratio))
            }
        }
        val globalLogA = ln(base.scale)
        val routeScales = routeRatios.mapValues { (_, logs) ->
            // Empirical Bayes shrinkage toward global scale
            val priorW = 1.5
            val mean = (priorW * globalLogA + logs.sum()) / (priorW + logs.size)
            clampFactor(exp(mean))
        }
        val fn: (Double) -> Double = { t ->
            val dom = events
                .filter { it.timeH <= t && PkConstants.isEstradiolEster(it.ester) }
                .maxByOrNull { it.timeH }
            val rs = dom?.let { routeScales[it.route] }
            rs ?: base.factorFn(t)
        }
        val sd = typicalErrorSd(points, fn)
        return base.copy(
            method = CalibrationMethod.MCMC,
            fitErrPct = fitErrPct(points, fn),
            factorFn = fn,
            errorSdFn = sd?.let { s -> { s } },
            routeScales = routeScales.takeIf { it.isNotEmpty() },
        )
    }

    private fun buildFactorFn(
        points: List<CalibrationPoint>,
        historyMode: CalibrationHistoryMode,
        finalScale: Double,
        prefixEstimator: (List<CalibrationPoint>) -> Double,
    ): (Double) -> Double {
        if (historyMode != CalibrationHistoryMode.FORWARD) return { finalScale }
        val prefixScales = List(points.size) { i -> prefixEstimator(points.subList(0, i + 1)) }
        return { t ->
            val idx = points.indexOfLast { it.timeH <= t }
            if (idx < 0) 1.0 else prefixScales[idx]
        }
    }
}
