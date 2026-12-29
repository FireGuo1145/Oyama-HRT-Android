package uk.mahiro.hrt.domain

import java.util.Calendar
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sinh

object PkEngine {

    // -------------------------------------------------------------------------
    // Analytical compartment math (identical to Oyama-s-HRT-Tracker math.ts)
    // -------------------------------------------------------------------------

    fun expDivDiff1(x: Double, y: Double, tau: Double): Double {
        val z = abs(y - x) * tau / 2.0
        if (z > 1.0) return (exp(-x * tau) - exp(-y * tau)) / (x - y)
        val sinhc = if (z == 0.0) 1.0 else sinh(z) / z
        return -tau * exp((-(x + y) / 2.0) * tau) * sinhc
    }

    fun expDivDiff2(aIn: Double, bIn: Double, cIn: Double, tau: Double): Double {
        var a = aIn
        var b = bIn
        var c = cIn
        if (a > b) { val t = a; a = b; b = t }
        if (b > c) { val t = b; b = c; c = t }
        if (a > b) { val t = a; a = b; b = t }
        if ((c - a) * tau >= 0.5) {
            return (expDivDiff1(b, c, tau) - expDivDiff1(a, b, tau)) / (c - a)
        }
        val mean = (a + b + c) / 3.0
        val ua = (mean - a) * tau
        val ub = (mean - b) * tau
        val uc = (mean - c) * tau
        var h1 = 1.0
        var h2 = 1.0
        var h3 = 1.0
        var fact = 2.0
        var sum = 0.5
        for (j in 1 until 20) {
            h1 *= ua
            h2 = h1 + ub * h2
            h3 = h2 + uc * h3
            fact *= (j + 2)
            sum += h3 / fact
        }
        return tau * tau * exp(-mean * tau) * sum
    }

    fun analytic2C(tau: Double, doseMG: Double, f: Double, ka: Double, ke: Double): Double {
        if (ka <= 0.0 || doseMG <= 0.0 || tau < 0.0) return 0.0
        return -doseMG * f * ka * expDivDiff1(ka, ke, tau)
    }

    fun analytic3C(tau: Double, doseMG: Double, f: Double, k1: Double, k2: Double, k3: Double): Double {
        if (k1 <= 0.0 || doseMG <= 0.0 || tau < 0.0) return 0.0
        return doseMG * f * k1 * k2 * expDivDiff2(k1, k2, k3, tau)
    }

    // -------------------------------------------------------------------------
    // Population PK covariates (age & allometric weight)
    // -------------------------------------------------------------------------

    private const val AGE_REF_YEARS = 54.0
    private const val AGE_MAX_YEARS = 75.0
    private val AGE_SLOPE_T = ln(1821.0 / 1390.0) / (67.0 - 27.0)
    private val AGE_SLOPE_E2 = ln(1.0 / 0.75) / (79.0 - 27.0)

    private fun ageAtH(birthYear: Int, timeH: Double): Double {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
        cal.timeInMillis = (timeH * 3600_000.0).toLong()
        val year = cal.get(Calendar.YEAR)
        val dayOfYear = cal.get(Calendar.DAY_OF_YEAR)
        return (year - birthYear) + (dayOfYear - 182.5) / 365.25
    }

    private fun pubertyMaturationFactor(ageYears: Double): Double = when {
        ageYears < 10.0 -> 0.7
        ageYears >= 19.0 -> 1.0
        ageYears < 12.0 -> 0.7 + (0.78 - 0.7) * ((ageYears - 10.0) / 2.0)
        ageYears < 15.0 -> 0.78 + (0.9 - 0.78) * ((ageYears - 12.0) / 3.0)
        else -> 0.9 + (1.0 - 0.9) * ((ageYears - 15.0) / 4.0)
    }

    fun ageClearanceMultiplier(hormone: String, birthYear: Int?, timeH: Double): Double {
        if (birthYear == null || birthYear < PkConstants.BIRTH_YEAR_MIN) return 1.0
        val slope = if (hormone == "t") AGE_SLOPE_T else AGE_SLOPE_E2
        val age = ageAtH(birthYear, timeH)
        return if (age >= 19.0) {
            val clamped = min(age, AGE_MAX_YEARS)
            exp(-slope * (clamped - AGE_REF_YEARS))
        } else {
            val adult19 = exp(-slope * (19.0 - AGE_REF_YEARS))
            adult19 * pubertyMaturationFactor(age)
        }
    }

    fun weightK3Factor(bodyWeightKG: Double): Double {
        if (bodyWeightKG <= 0.0) return 1.0
        return (bodyWeightKG / 70.0).pow(-0.25)
    }

    private fun e2Clearance(event: DoseEvent, birthYear: Int?, bodyWeightKG: Double, p: PKCustomParams): Double {
        val base = if (event.route == Route.INJECTION) p.e2_kClearInj else p.e2_kClear
        return base * ageClearanceMultiplier("e2", birthYear, event.timeH) * weightK3Factor(bodyWeightKG)
    }

    private fun tClearance(event: DoseEvent, birthYear: Int?, bodyWeightKG: Double, p: PKCustomParams): Double {
        val depot = event.route == Route.INJECTION || event.route == Route.SC
        val base = if (depot) p.t_kClearInj else p.t_kClear
        return base * ageClearanceMultiplier("t", birthYear, event.timeH) * weightK3Factor(bodyWeightKG)
    }

    // -------------------------------------------------------------------------
    // Sublingual hold time <-> theta
    // -------------------------------------------------------------------------

    fun sublingualThetaFromHold(holdMin: Double, p: PKCustomParams = PKCustomParams()): Double {
        if (holdMin <= 0.0) return 0.0
        val pts = listOf(
            2.0 to p.e2_sl_quick,
            5.0 to p.e2_sl_casual,
            10.0 to p.e2_sl_standard,
            15.0 to p.e2_sl_strict,
        )
        val h = max(1.0, holdMin)
        val first = pts.first()
        if (h <= first.first) return first.second * (h / first.first)
        for (i in 0 until pts.lastIndex) {
            val (h1, t1) = pts[i]
            val (h2, t2) = pts[i + 1]
            if (h in h1..h2) {
                val frac = (h - h1) / (h2 - h1)
                return t1 + frac * (t2 - t1)
            }
        }
        val (hLast, tLast) = pts.last()
        val k = 0.035
        val asymp = 0.65
        return tLast + (asymp - tLast) * (1.0 - exp(-k * (h - hLast)))
    }

    fun sublingualHoldFromTheta(theta: Double, p: PKCustomParams = PKCustomParams()): Double {
        if (theta <= 0.0) return 1.0
        var lo = 1.0
        var hi = 60.0
        repeat(40) {
            val mid = (lo + hi) / 2.0
            if (sublingualThetaFromHold(mid, p) < theta) lo = mid else hi = mid
        }
        return ((lo + hi) / 2.0).roundToInt().toDouble()
    }

    fun getBioavailabilityMultiplier(
        route: Route,
        ester: Ester,
        extras: Map<String, Double> = emptyMap(),
        p: PKCustomParams = PKCustomParams(),
    ): Double {
        val ev = DoseEvent("tmp", route, 0.0, 1.0, ester, extras)
        return resolveParams(ev, null, 70.0, p).f
    }

    private fun resolveSublingualTheta(extras: Map<String, Double>, p: PKCustomParams): Double {
        val explicit = extras[ExtraKey.SUBLINGUAL_THETA]
        if (explicit != null && explicit.isFinite() && explicit in 0.0..1.0) return explicit
        val tierIdx = (extras[ExtraKey.SUBLINGUAL_TIER]?.roundToInt() ?: 2).coerceIn(0, 3)
        return when (tierIdx) {
            0 -> p.e2_sl_quick
            1 -> p.e2_sl_casual
            3 -> p.e2_sl_strict
            else -> p.e2_sl_standard
        }
    }

    // -------------------------------------------------------------------------
    // Patch wear resolution (matches patch.ts: explicit removal > planned wearH > indefinite)
    // -------------------------------------------------------------------------

    private fun resolvePatchWearH(event: DoseEvent, sortedEvents: List<DoseEvent>): Double {
        val nextRemove = sortedEvents.firstOrNull {
            it.route == Route.PATCH_REMOVE && it.ester == event.ester && it.timeH > event.timeH
        }
        if (nextRemove != null) return nextRemove.timeH - event.timeH
        val planned = event.extras[ExtraKey.PATCH_WEAR_H]
        if (planned != null && planned.isFinite() && planned > 0.0) return planned
        return Double.POSITIVE_INFINITY
    }

    // -------------------------------------------------------------------------
    // Parameter resolution & event amount evaluator
    // -------------------------------------------------------------------------

    private fun zeroPKParams(k3: Double) = PKParams(0.0, 0.0, 0.0, 0.0, 0.0, k3, null, 0.0, 0.0, 0.0, 0.0)

    fun resolveParams(
        event: DoseEvent,
        birthYear: Int?,
        bodyWeightKG: Double,
        p: PKCustomParams = PKCustomParams(),
    ): PKParams {
        val ester = event.ester
        val route = event.route

        // GnRH agonists
        if (ester in PkConstants.GNRH_AGONISTS && route == Route.INJECTION) {
            val releaseDays = when {
                event.doseMG >= 30.0 -> 168.0
                event.doseMG >= 10.0 -> 84.0
                else -> 28.0
            }
            val f = 0.85
            val burst = min(0.05, 0.15 / max(event.doseMG, 1e-9))
            return PKParams(
                fracFast = burst / f,
                k1Fast = 0.7,
                k1Slow = ln(2.0) / (releaseDays * 24.0),
                k2 = 0.0,
                k3 = ln(2.0) / 3.0,
                f = f,
                rateMGh = 0.0,
                fFast = f,
                fSlow = f,
            )
        }

        // CPA oral (two-phase SmPC model)
        if (ester == Ester.CPA && route == Route.ORAL) {
            return PKParams(1.0, PkConstants.CPA_KA, 0.0, 0.0, 0.0, PkConstants.CPA_BETA, null, PkConstants.CPA_F, 0.0, PkConstants.CPA_F, PkConstants.CPA_F)
        }

        // Bicalutamide oral
        if (ester == Ester.BICA && route == Route.ORAL) {
            return PKParams(1.0, PkConstants.BICA_KA, 0.0, 0.0, 0.0, PkConstants.BICA_KE, null, 1.0, 0.0, 1.0, 1.0)
        }

        // Other modeled oral adjuncts (P4, SPIRO, ANA, LET, EXE)
        if (route == Route.ORAL && ester in PkConstants.ADJUNCT_ORAL_PK) {
            val ap = PkConstants.ADJUNCT_ORAL_PK[ester]!!
            return PKParams(1.0, ap.ka, 0.0, 0.0, 0.0, ap.ke, null, ap.f, 0.0, ap.f, ap.f)
        }

        // Estradiol routes
        if (PkConstants.isEstradiolEster(ester)) {
            val k3 = e2Clearance(event, birthYear, bodyWeightKG, p)
            val toE2 = PkConstants.getToHormoneFactor(ester)
            return when (route) {
                Route.INJECTION -> {
                    val ff = when (ester) {
                        Ester.EB -> p.e2_ff_EB
                        Ester.EV -> p.e2_ff_EV
                        Ester.EC -> p.e2_ff_EC
                        Ester.EN -> p.e2_ff_EN
                        Ester.EU -> p.e2_ff_EU
                        Ester.E2 -> 1.0
                        else -> 0.08
                    }
                    val f = ff * toE2
                    PKParams(
                        fracFast = PkConstants.E2_DEPOT_FRAC_FAST[ester] ?: 0.5,
                        k1Fast = (PkConstants.E2_DEPOT_K1_FAST[ester] ?: 0.1) * PkConstants.DEPOT_K1_CORR,
                        k1Slow = (PkConstants.E2_DEPOT_K1_SLOW[ester] ?: 0.01) * PkConstants.DEPOT_K1_CORR,
                        k2 = PkConstants.E2_ESTER_K2[ester] ?: 0.0,
                        k3 = k3,
                        f = f,
                        rateMGh = 0.0,
                        fFast = f,
                        fSlow = f,
                    )
                }
                Route.ORAL -> {
                    val k1 = if (ester == Ester.EV) PkConstants.ORAL_K_ABS_EV else PkConstants.ORAL_K_ABS_E2
                    val k2 = if (ester == Ester.EV) 0.0 else PkConstants.ORAL_K_E1_POOL
                    val f = p.e2_oral_bio * toE2
                    PKParams(1.0, k1, 0.0, k2, 0.0, k3, null, f, 0.0, f, f)
                }
                Route.SUBLINGUAL -> {
                    val theta = resolveSublingualTheta(event.extras, p)
                    val k1Fast = PkConstants.ORAL_K_ABS_SL
                    val k1Slow = if (ester == Ester.EV) PkConstants.ORAL_K_ABS_EV else PkConstants.ORAL_K_ABS_E2
                    val k2 = PkConstants.E2_ESTER_K2[ester] ?: 0.0
                    val k2Slow = if (ester == Ester.EV) 0.0 else PkConstants.ORAL_K_E1_POOL
                    val fFast = toE2
                    val fSlow = p.e2_oral_bio * toE2
                    val f = theta * fFast + (1.0 - theta) * fSlow
                    val k3Fast = if (k2 == 0.0) k3 * (PkConstants.ORAL_K_ELIM_SL / PkConstants.K_CLEAR_E2_DEFAULT) else null
                    PKParams(theta, k1Fast, k1Slow, k2, k2Slow, k3, k3Fast, f, 0.0, fFast, fSlow)
                }
                Route.GEL -> {
                    val site = GelSite.fromIndex((event.extras[ExtraKey.GEL_SITE]?.roundToInt() ?: 0))
                    val bio = when (site) {
                        GelSite.ARM -> p.e2_gel_arm
                        GelSite.THIGH -> p.e2_gel_thigh
                        GelSite.SCROTAL -> p.e2_gel_scrotal
                    }
                    val f = bio * toE2
                    PKParams(1.0, PkConstants.E2_GEL_K1, 0.0, 0.0, 0.0, k3, null, f, 0.0, f, f)
                }
                Route.PATCH_APPLY -> {
                    val rateUg = event.extras[ExtraKey.RELEASE_RATE_UG_PER_DAY] ?: 0.0
                    val rateMGh = if (rateUg > 0.0) (rateUg / 24.0 / 1000.0) * toE2 else 0.0
                    PKParams(
                        fracFast = 1.0,
                        k1Fast = if (rateMGh > 0.0) 0.0 else PkConstants.E2_PATCH_FALLBACK_K1,
                        k1Slow = 0.0,
                        k2 = 0.0,
                        k3 = k3,
                        f = toE2,
                        rateMGh = rateMGh,
                        fFast = toE2,
                        fSlow = toE2,
                    )
                }
                else -> zeroPKParams(k3)
            }
        }

        // Testosterone routes
        if (PkConstants.isTestosteroneEster(ester)) {
            val k3 = tClearance(event, birthYear, bodyWeightKG, p)
            val toT = PkConstants.getToHormoneFactor(ester)
            return when (route) {
                Route.INJECTION, Route.SC -> {
                    if (ester == Ester.T) return zeroPKParams(k3)
                    val k1Factor = if (route == Route.SC) 0.5 else 1.0
                    val ff = when (ester) {
                        Ester.TC -> p.t_ff_TC
                        Ester.TE -> p.t_ff_TE
                        Ester.TU -> p.t_ff_TU
                        else -> p.t_ff_TE
                    }
                    val f = ff * toT
                    PKParams(
                        fracFast = PkConstants.T_DEPOT_FRAC_FAST[ester] ?: 0.35,
                        k1Fast = (PkConstants.T_DEPOT_K1_FAST[ester] ?: 0.025) * k1Factor,
                        k1Slow = (PkConstants.T_DEPOT_K1_SLOW[ester] ?: 0.005) * k1Factor,
                        k2 = PkConstants.T_ESTER_K2[ester] ?: 0.2,
                        k3 = k3,
                        f = f,
                        rateMGh = 0.0,
                        fFast = f,
                        fSlow = f,
                    )
                }
                Route.GEL -> {
                    val site = GelSite.fromIndex((event.extras[ExtraKey.GEL_SITE]?.roundToInt() ?: 0))
                    val bio = when (site) {
                        GelSite.ARM -> p.t_gel_arm
                        GelSite.THIGH -> p.t_gel_thigh
                        GelSite.SCROTAL -> p.t_gel_scrotal
                    }
                    val f = bio * toT
                    PKParams(1.0, PkConstants.T_GEL_K1, 0.0, 0.0, 0.0, k3, null, f, 0.0, f, f)
                }
                Route.PATCH_APPLY -> {
                    val f = PkConstants.T_PATCH_F * toT
                    val rateUg = event.extras[ExtraKey.RELEASE_RATE_UG_PER_DAY] ?: 0.0
                    val rateMGh = if (rateUg > 0.0) (rateUg / 24.0 / 1000.0) * f else 0.0
                    PKParams(1.0, if (rateMGh > 0.0) 0.0 else PkConstants.T_PATCH_K1, 0.0, 0.0, 0.0, k3, null, f, rateMGh, f, f)
                }
                Route.ORAL -> {
                    if (ester != Ester.TU) return zeroPKParams(k3)
                    val f = 0.05 * toT
                    PKParams(1.0, 0.4, 0.0, 0.0, 0.0, k3, null, f, 0.0, f, f)
                }
                Route.NASAL -> {
                    if (ester != Ester.T) return zeroPKParams(k3)
                    val f = 0.08 * toT
                    PKParams(1.0, 2.0, 0.0, 0.0, 0.0, k3, null, f, 0.0, f, f)
                }
                Route.PELLET -> {
                    val rateUg = event.extras[ExtraKey.RELEASE_RATE_UG_PER_DAY] ?: (event.doseMG * 1000.0 / 135.0)
                    val rateMGh = (rateUg / 24.0 / 1000.0) * toT
                    PKParams(1.0, 0.0, 0.0, 0.0, 0.0, k3, null, toT, rateMGh, toT, toT)
                }
                else -> zeroPKParams(k3)
            }
        }

        return zeroPKParams(0.41)
    }

    private class CompiledEvent(
        val event: DoseEvent,
        val params: PKParams,
        val wearH: Double,
        val maxLifetimeH: Double,
    ) {
        fun amount(timeH: Double): Double {
            val tau = timeH - event.timeH
            if (tau < 0.0) return 0.0
            val dose = event.doseMG
            val p = params

            if (event.ester == Ester.CPA && event.route == Route.ORAL) {
                return analytic2C(tau, dose, PkConstants.CPA_F * PkConstants.CPA_W_FAST, PkConstants.CPA_KA, PkConstants.CPA_ALPHA) +
                    analytic2C(tau, dose, PkConstants.CPA_F * PkConstants.CPA_W_SLOW, PkConstants.CPA_KA, PkConstants.CPA_BETA)
            }

            return when (event.route) {
                Route.INJECTION, Route.SC -> {
                    val dFast = dose * p.fracFast
                    val dSlow = dose * (1.0 - p.fracFast)
                    if (p.k2 > 0.0) {
                        analytic3C(tau, dFast, p.f, p.k1Fast, p.k2, p.k3) +
                            analytic3C(tau, dSlow, p.f, p.k1Slow, p.k2, p.k3)
                    } else {
                        analytic2C(tau, dFast, p.f, p.k1Fast, p.k3) +
                            analytic2C(tau, dSlow, p.f, p.k1Slow, p.k3)
                    }
                }
                Route.SUBLINGUAL -> {
                    val dFast = dose * p.fracFast
                    val dSlow = dose * (1.0 - p.fracFast)
                    val k3Fast = p.k3Fast ?: p.k3
                    val fastAmt = if (p.k2 > 0.0) {
                        analytic3C(tau, dFast, p.fFast, p.k1Fast, p.k2, k3Fast)
                    } else {
                        analytic2C(tau, dFast, p.fFast, p.k1Fast, k3Fast)
                    }
                    val slowAmt = if (p.k2Slow > 0.0) {
                        analytic3C(tau, dSlow, p.fSlow, p.k1Slow, p.k2Slow, p.k3)
                    } else {
                        analytic2C(tau, dSlow, p.fSlow, p.k1Slow, p.k3)
                    }
                    fastAmt + slowAmt
                }
                Route.PATCH_APPLY, Route.PELLET -> {
                    if (p.rateMGh > 0.0) {
                        if (tau <= wearH) {
                            (p.rateMGh / p.k3) * (1.0 - exp(-p.k3 * tau))
                        } else {
                            val amtRemoval = (p.rateMGh / p.k3) * (1.0 - exp(-p.k3 * wearH))
                            amtRemoval * exp(-p.k3 * (tau - wearH))
                        }
                    } else {
                        val amtUnder = analytic2C(tau, dose, p.f, p.k1Fast, p.k3)
                        if (tau > wearH) {
                            val amtRem = analytic2C(wearH, dose, p.f, p.k1Fast, p.k3)
                            amtRem * exp(-p.k3 * (tau - wearH))
                        } else amtUnder
                    }
                }
                Route.PATCH_REMOVE -> 0.0
                else -> {
                    if (p.k2 > 0.0) analytic3C(tau, dose, p.f, p.k1Fast, p.k2, p.k3)
                    else analytic2C(tau, dose, p.f, p.k1Fast, p.k3)
                }
            }
        }
    }

    private fun computeMaxLifetimeH(params: PKParams, event: DoseEvent, wearH: Double): Double {
        if (event.route == Route.PATCH_APPLY || event.route == Route.PELLET) {
            if (!wearH.isFinite() || wearH > 1e7) return Double.POSITIVE_INFINITY
            val decayH = if (params.k3 > 0.0) ceil(13.816 / params.k3) else 10000.0
            return wearH + decayH
        }
        val rates = buildList {
            if (params.k1Fast > 0.0) add(params.k1Fast)
            if (params.k1Slow > 0.0) add(params.k1Slow)
            if (params.k2 > 0.0) add(params.k2)
            if (params.k2Slow > 0.0) add(params.k2Slow)
            if (params.k3 > 0.0) add(params.k3)
            if ((params.k3Fast ?: 0.0) > 0.0) add(params.k3Fast!!)
        }
        if (rates.isEmpty()) return Double.POSITIVE_INFINITY
        val kMin = rates.min()
        return ceil(13.816 / kMin)
    }

    // -------------------------------------------------------------------------
    // Main simulation runner
    // -------------------------------------------------------------------------

    fun runSimulation(
        rawEvents: List<DoseEvent>,
        bodyWeightKG: Double,
        birthYear: Int? = null,
        pkParams: PKCustomParams = PKCustomParams(),
        bicaEnabled: Boolean = false,
        nowH: Double = System.currentTimeMillis() / 3600_000.0,
        endTimeOverrideH: Double? = null,
    ): SimulationResult? {
        val events = rawEvents.filter {
            !PkConstants.isUnmodelledDrug(it.ester) && !(it.ester == Ester.BICA && !bicaEnabled)
        }
        if (events.isEmpty() || bodyWeightKG <= 0.0) return null

        val sorted = events.sortedBy { it.timeH }
        val compiled = sorted
            .filter { it.route != Route.PATCH_REMOVE }
            .map { e ->
                val params = resolveParams(e, birthYear, bodyWeightKG, pkParams)
                val wearH = when (e.route) {
                    Route.PATCH_APPLY -> resolvePatchWearH(e, sorted)
                    Route.PELLET -> 135.0 * 24.0
                    else -> 0.0
                }
                CompiledEvent(e, params, wearH, computeMaxLifetimeH(params, e, wearH))
            }

        val startTime = sorted.first().timeH - 24.0
        val defaultEnd = max(sorted.last().timeH + 24.0 * 14.0, nowH + 24.0 * 7.0)
        val endTime = if (endTimeOverrideH != null) max(endTimeOverrideH, startTime + 24.0) else defaultEnd

        val totalHours = endTime - startTime
        val steps = min(20000, max(1200, ceil(totalHours).toInt()))
        val stepSize = (endTime - startTime) / (steps - 1)

        val timeSet = HashSet<Double>(steps + compiled.size * 10 + 16)
        for (i in 0 until steps) timeSet.add(startTime + i * stepSize)
        val periOffsets = doubleArrayOf(0.25, 0.5, 0.75, 1.0, 2.0, 4.0, 6.0, 12.0, 24.0)
        for (ce in compiled) {
            timeSet.add(ce.event.timeH)
            for (off in periOffsets) {
                if (off > ce.maxLifetimeH) break
                val t = ce.event.timeH + off
                if (t in startTime..endTime) timeSet.add(t)
            }
        }
        if (nowH in startTime..endTime) timeSet.add(nowH)

        val allTimes = timeSet.toDoubleArray().also { it.sort() }
        val n = allTimes.size

        val volE2 = PkConstants.VD_PER_KG_E2 * bodyWeightKG * 1000.0
        val volCPA = PkConstants.VD_PER_KG_CPA * bodyWeightKG * 1000.0
        val volBICA = PkConstants.VD_PER_KG_BICA * bodyWeightKG * 1000.0
        val volT = PkConstants.VD_PER_KG_T * bodyWeightKG * 1000.0

        val adjunctEsters = compiled.map { it.event.ester }
            .filter { PkConstants.isModeledAdjunct(it) }
            .distinct()
        val adjunctIdxMap = adjunctEsters.withIndex().associate { it.value to it.index }
        val adjunctVols = DoubleArray(adjunctEsters.size) { PkConstants.vdPerKGFor(adjunctEsters[it]) * bodyWeightKG * 1000.0 }
        val adjunctArrays = Array(adjunctEsters.size) { DoubleArray(n) }
        val cpaIdx = adjunctIdxMap[Ester.CPA]
        val bicaIdx = adjunctIdxMap[Ester.BICA]

        val concE2 = DoubleArray(n)
        val concCPA = DoubleArray(n)
        val concBICA = DoubleArray(n)
        val concT = DoubleArray(n)
        var aucE2 = 0.0

        var activateIdx = 0
        val active = ArrayList<CompiledEvent>(32)
        val adjunctAmts = DoubleArray(adjunctEsters.size)

        for (i in 0 until n) {
            val t = allTimes[i]
            while (activateIdx < compiled.size && compiled[activateIdx].event.timeH <= t) {
                active.add(compiled[activateIdx])
                activateIdx++
            }
            var j = 0
            while (j < active.size) {
                if (t - active[j].event.timeH > active[j].maxLifetimeH) {
                    active[j] = active[active.lastIndex]
                    active.removeAt(active.lastIndex)
                } else {
                    j++
                }
            }

            var amtE2 = 0.0
            var amtT = 0.0
            adjunctAmts.fill(0.0)

            for (ce in active) {
                val amt = ce.amount(t)
                val ester = ce.event.ester
                when {
                    PkConstants.isEstradiolEster(ester) -> amtE2 += amt
                    PkConstants.isTestosteroneEster(ester) -> amtT += amt
                    else -> {
                        val aIdx = adjunctIdxMap[ester]
                        if (aIdx != null) adjunctAmts[aIdx] += amt
                    }
                }
            }

            val cE2 = (amtE2 * 1e9) / volE2
            val cCPA = if (cpaIdx != null) (adjunctAmts[cpaIdx] * 1e6) / volCPA else 0.0
            val cBICA = if (bicaIdx != null) (adjunctAmts[bicaIdx] * 1e6) / volBICA else 0.0
            val cT = (amtT * 1e8) / volT

            concE2[i] = cE2
            concCPA[i] = cCPA
            concBICA[i] = cBICA
            concT[i] = cT
            for (k in adjunctEsters.indices) {
                adjunctArrays[k][i] = (adjunctAmts[k] * 1e6) / adjunctVols[k]
            }

            if (i > 0) {
                aucE2 += 0.5 * (cE2 + concE2[i - 1]) * (t - allTimes[i - 1])
            }
        }

        val adjunctMap = adjunctEsters.indices.associate { adjunctEsters[it] to adjunctArrays[it] }
        return SimulationResult(
            timeH = allTimes,
            concPGmL_E2 = concE2,
            concNGmL_CPA = concCPA,
            concNGmL_BICA = concBICA,
            adjunctConc = adjunctMap,
            concNGdL_T = concT,
            aucE2 = aucE2,
        )
    }

    // -------------------------------------------------------------------------
    // Fast binary-search interpolation
    // -------------------------------------------------------------------------

    fun interpolateSeries(timeH: DoubleArray, values: DoubleArray, queryH: Double): Double {
        if (timeH.isEmpty()) return 0.0
        if (queryH <= timeH.first()) return values.first()
        if (queryH >= timeH.last()) return values.last()
        var lo = 0
        var hi = timeH.lastIndex
        while (hi - lo > 1) {
            val mid = (lo + hi) ushr 1
            if (timeH[mid] <= queryH) lo = mid else hi = mid
        }
        val dt = timeH[hi] - timeH[lo]
        if (dt <= 0.0) return values[lo]
        val frac = (queryH - timeH[lo]) / dt
        return values[lo] + frac * (values[hi] - values[lo])
    }

    fun e2At(sim: SimulationResult?, timeH: Double): Double =
        if (sim == null) 0.0 else interpolateSeries(sim.timeH, sim.concPGmL_E2, timeH)

    fun tAt(sim: SimulationResult?, timeH: Double): Double =
        if (sim == null) 0.0 else interpolateSeries(sim.timeH, sim.concNGdL_T, timeH)

    fun cpaAt(sim: SimulationResult?, timeH: Double): Double =
        if (sim == null) 0.0 else interpolateSeries(sim.timeH, sim.concNGmL_CPA, timeH)

    fun adjunctAt(sim: SimulationResult?, ester: Ester, timeH: Double): Double {
        if (sim == null) return 0.0
        val series = sim.adjunctConc[ester] ?: when (ester) {
            Ester.CPA -> sim.concNGmL_CPA
            Ester.BICA -> sim.concNGmL_BICA
            else -> return 0.0
        }
        return interpolateSeries(sim.timeH, series, timeH)
    }

    // -------------------------------------------------------------------------
    // Plan expansion & Ahead prediction simulation
    // -------------------------------------------------------------------------

    fun expandPlanToFutureEvents(
        plan: List<PlanItem>,
        startH: Double,
        endH: Double,
        existingEvents: List<DoseEvent> = emptyList(),
    ): List<DoseEvent> {
        val out = ArrayList<DoseEvent>()
        var idx = 0
        for (item in plan) {
            val stepH = if (item.everyDays <= 1.0 && item.timesPerDay > 1) {
                24.0 / item.timesPerDay
            } else {
                max(1.0, item.everyDays) * 24.0
            }
            val lastMatch = existingEvents
                .filter { it.route == item.route && it.ester == item.ester && it.timeH <= startH }
                .maxByOrNull { it.timeH }
            var t = if (lastMatch != null) {
                var next = lastMatch.timeH + stepH
                while (next <= startH) next += stepH
                next
            } else {
                startH + 1.0
            }
            while (t <= endH) {
                out.add(
                    DoseEvent(
                        id = "sim_${item.id}_${idx++}",
                        route = item.route,
                        timeH = t,
                        doseMG = item.doseMG,
                        ester = item.ester,
                        extras = item.extras,
                        customName = item.customName,
                    ),
                )
                t += stepH
            }
        }
        return out
    }

    fun runAheadSimulation(
        events: List<DoseEvent>,
        plan: List<PlanItem>,
        bodyWeightKG: Double,
        birthYear: Int?,
        pkParams: PKCustomParams,
        bicaEnabled: Boolean,
        nowH: Double = System.currentTimeMillis() / 3600_000.0,
    ): SimulationResult? {
        if (plan.isEmpty() || events.isEmpty()) return null
        val endH = nowH + 24.0 * 14.0
        val future = expandPlanToFutureEvents(plan, nowH, endH, events)
        if (future.isEmpty()) return null
        return runSimulation(
            rawEvents = events + future,
            bodyWeightKG = bodyWeightKG,
            birthYear = birthYear,
            pkParams = pkParams,
            bicaEnabled = bicaEnabled,
            nowH = nowH,
            endTimeOverrideH = endH,
        )
    }
}
