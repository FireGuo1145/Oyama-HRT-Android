package uk.mahiro.hrt.domain

import java.util.Calendar
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.round

/**
 * Direct port of Oyama-s-HRT-Tracker's advisories.ts and plan.ts status logic:
 * - CPA daily average ceiling (> 12.5 mg/day)
 * - E2 combined daily/weekly/single ceiling
 * - E2 + CPA combined high warning
 * - Testosterone gel/injection ceiling
 * - Combined E2 + T lab advisory (both_low / both_high)
 * - Medication plan calendar-day status (Due / Taken / Rest)
 */
object AdvisoriesEngine {

    private const val CPA_PER_DAY_CEILING = 12.5
    private const val E2_ORAL_PER_DAY = 12.0
    private const val E2_SL_PER_DAY = 9.0
    private const val E2_GEL_PER_DAY = 9.0
    private const val E2_PATCH_PER_DAY = 0.6 // mg/day (600 ug/day)
    private const val E2_INJ_PER_WEEK = 20.0
    private const val E2_INJ_SINGLE = 50.0
    private const val T_GEL_PER_DAY = 150.0
    private const val T_INJ_PER_WEEK = 200.0
    private const val SPLIT_INJECTION_H = 12.0
    private const val PATCH_UNKNOWN_WEAR_H = 24.0

    fun localDay(timeH: Double): Long {
        val ms = (timeH * 3600_000.0).toLong()
        val offsetMs = TimeZone.getDefault().getOffset(ms)
        return floor((ms + offsetMs) / 86_400_000.0).toLong()
    }

    private fun localDayStartH(day: Long): Double {
        val cal = Calendar.getInstance()
        cal.timeInMillis = day * 86_400_000L
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis / 3600_000.0
    }

    /** CPA per day averaged across dose days over trailing `days` (matches `_cpaPerDay`). */
    fun cpaDailyAverage(events: List<DoseEvent>, nowH: Double, days: Int = 14): Double {
        val byDay = mutableMapOf<Long, Double>()
        for (e in events) {
            val age = nowH - e.timeH
            if (e.ester == Ester.CPA && age >= 0.0 && age <= days * 24.0) {
                val d = localDay(e.timeH)
                byDay[d] = (byDay[d] ?: 0.0) + e.doseMG
            }
        }
        val doseDays = byDay.keys.sorted()
        if (doseDays.isEmpty()) return 0.0
        if (doseDays.size == 1) return byDay[doseDays.first()]!!
        val total = byDay.values.sum()
        val meanGapDays = (doseDays.last() - doseDays.first()).toDouble() / (doseDays.size - 1)
        return total / doseDays.size / meanGapDays
    }

    private fun e2DailyRatio(events: List<DoseEvent>, nowH: Double, days: Int = 14): Double {
        fun inWin(t: Double) = nowH - t >= 0.0 && nowH - t <= days * 24.0
        val byDay = mutableMapOf<Long, Double>()
        for (e in events) {
            if (!PkConstants.isEstradiolEster(e.ester) || !inWin(e.timeH)) continue
            val ceiling = when (e.route) {
                Route.ORAL -> E2_ORAL_PER_DAY
                Route.SUBLINGUAL -> E2_SL_PER_DAY
                Route.GEL -> E2_GEL_PER_DAY
                else -> null
            } ?: continue
            val d = localDay(e.timeH)
            byDay[d] = (byDay[d] ?: 0.0) + (e.doseMG * PkConstants.getToHormoneFactor(e.ester)) / ceiling
        }

        val sorted = events.sortedBy { it.timeH }
        data class PatchSpan(val start: Double, val end: Double, val rateMgDay: Double)
        val patches = mutableListOf<PatchSpan>()
        for (e in sorted) {
            if (e.route != Route.PATCH_APPLY || !PkConstants.isEstradiolEster(e.ester) || e.timeH > nowH) continue
            val ug = e.extras[ExtraKey.RELEASE_RATE_UG_PER_DAY] ?: continue
            if (ug <= 0.0) continue
            val rem = sorted.firstOrNull { it.route == Route.PATCH_REMOVE && it.ester == e.ester && it.timeH > e.timeH }
            val wear = when {
                rem != null -> rem.timeH - e.timeH
                (e.extras[ExtraKey.PATCH_WEAR_H] ?: 0.0) > 0.0 -> e.extras[ExtraKey.PATCH_WEAR_H]!!
                else -> PATCH_UNKNOWN_WEAR_H
            }
            patches.add(PatchSpan(e.timeH, e.timeH + wear, ug / 1000.0))
        }

        fun patchMgPerDay(from: Double, to: Double): Double {
            var mg = 0.0
            for (p in patches) {
                val overlap = minOf(p.end, to) - maxOf(p.start, from)
                if (overlap > 0.0) mg += (p.rateMgDay * overlap) / 24.0
            }
            return round(((mg * 24.0) / (to - from)) * 1e6) / 1e6
        }

        var mx = 0.0
        for ((d, r) in byDay) {
            val tot = r + patchMgPerDay(localDayStartH(d), localDayStartH(d + 1)) / E2_PATCH_PER_DAY
            if (tot > mx) mx = tot
        }
        for (p in patches) {
            if (!inWin(p.start)) continue
            val r = patchMgPerDay(p.start, p.start + 24.0) / E2_PATCH_PER_DAY
            if (r > mx) mx = r
        }
        return mx
    }

    private fun maxDailyDose(events: List<DoseEvent>, nowH: Double, days: Int, pred: (DoseEvent) -> Boolean): Double {
        val byDay = mutableMapOf<Long, Double>()
        for (e in events) {
            val age = nowH - e.timeH
            if (age >= 0.0 && age <= days * 24.0 && pred(e)) {
                val d = localDay(e.timeH)
                byDay[d] = (byDay[d] ?: 0.0) + e.doseMG
            }
        }
        return byDay.values.maxOrNull() ?: 0.0
    }

    private data class MergedInj(val ester: Ester, val timeH: Double, var doseMG: Double)

    private fun mergedInjections(events: List<DoseEvent>, nowH: Double, days: Int, pred: (DoseEvent) -> Boolean): List<MergedInj> {
        val injs = events
            .filter { (it.route == Route.INJECTION || it.route == Route.SC) && pred(it) && nowH - it.timeH in 0.0..(days * 24.0) }
            .sortedBy { it.timeH }
        val merged = mutableListOf<MergedInj>()
        val latest = mutableMapOf<Ester, MergedInj>()
        for (e in injs) {
            val prev = latest[e.ester]
            if (prev != null && e.timeH - prev.timeH < SPLIT_INJECTION_H) {
                prev.doseMG += e.doseMG
            } else {
                val m = MergedInj(e.ester, e.timeH, e.doseMG)
                merged.add(m)
                latest[e.ester] = m
            }
        }
        return merged
    }

    private fun injectionWeeklyRate(events: List<DoseEvent>, nowH: Double, pred: (DoseEvent) -> Boolean): Double {
        val merged = mergedInjections(events, nowH, 120, pred)
        var total = 0.0
        for ((_, group) in merged.groupBy { it.ester }) {
            if (group.size < 2) continue
            val gaps = (1 until group.size).map { group[it].timeH - group[it - 1].timeH }
            val recent = gaps.takeLast(4)
            val gapH = recent.average()
            if (gapH <= 0.0) continue
            val lastH = group.last().timeH
            if (nowH - lastH > 2.0 * gapH) continue
            total += group.last().doseMG / (gapH / 168.0)
        }
        return total
    }

    fun getDoseAdvisory(
        events: List<DoseEvent>,
        nowH: Double = System.currentTimeMillis() / 3600_000.0,
    ): DoseAdvisoryKind? {
        if (events.isEmpty()) return null
        val isE2 = { e: DoseEvent -> PkConstants.isEstradiolEster(e.ester) }
        val isT = { e: DoseEvent -> PkConstants.isTestosteroneEster(e.ester) }

        val cpaPerDay = cpaDailyAverage(events, nowH, 14)
        val e2Daily = e2DailyRatio(events, nowH, 14)
        val tGelDay = maxDailyDose(events, nowH, 14) { isT(it) && it.route == Route.GEL }

        val e2InjWk = injectionWeeklyRate(events, nowH, isE2)
        val tInjWk = injectionWeeklyRate(events, nowH, isT)
        val e2InjSingle = mergedInjections(events, nowH, 30, isE2).maxOfOrNull { it.doseMG } ?: 0.0

        val cpaRatio = cpaPerDay / CPA_PER_DAY_CEILING
        val e2Ratio = maxOf(e2Daily, e2InjWk / E2_INJ_PER_WEEK, e2InjSingle / E2_INJ_SINGLE)
        val tRatio = maxOf(tGelDay / T_GEL_PER_DAY, tInjWk / T_INJ_PER_WEEK)

        if (e2Ratio > 1.0 && cpaRatio > 1.0) return DoseAdvisoryKind.E2_CPA
        val hits = listOf(
            DoseAdvisoryKind.CPA to cpaRatio,
            DoseAdvisoryKind.E2 to e2Ratio,
            DoseAdvisoryKind.T to tRatio,
        ).filter { it.second > 1.0 }.sortedByDescending { it.second }
        return hits.firstOrNull()?.first
    }

    fun getHormoneLevelAdvisory(labs: List<LabResult>): HormoneLevelAdvisoryKind? {
        val e2Labs = labs.filter { !PkConstants.isTLabUnit(it.unit) }
        val tLabs = labs.filter { PkConstants.isTLabUnit(it.unit) }
        if (e2Labs.isEmpty() || tLabs.isEmpty()) return null

        val maxE2T = e2Labs.maxOf { it.timeH }
        val latestE2 = e2Labs.filter { it.timeH == maxE2T }
            .map { PkConstants.toCanonicalE2PgMl(it.concValue, it.unit) }.average()

        val maxTT = tLabs.maxOf { it.timeH }
        val latestT = tLabs.filter { it.timeH == maxTT }
            .map { PkConstants.toCanonicalTNgDl(it.concValue, it.unit) }.average()

        if (abs(maxE2T - maxTT) > 30.0 * 24.0) return null
        if (latestE2 < 30.0 && latestT < 50.0) return HormoneLevelAdvisoryKind.BOTH_LOW
        if (latestE2 > 300.0 && latestT > 300.0) return HormoneLevelAdvisoryKind.BOTH_HIGH
        return null
    }

    /**
     * Calendar-day plan status (matches Oyama's planStatus):
     * - Daily items (everyDays <= 1): Due(done, timesPerDay) or Taken(done)
     * - Multi-day items (everyDays > 1): Taken if logged today; Rest(nextH) if within interval; Due(0, 1) if due today or overdue
     */
    fun planStatus(item: PlanItem, events: List<DoseEvent>, nowH: Double): PlanDayStatus {
        val today = localDay(nowH)
        val matching = events.filter {
            it.route == item.route && it.ester == item.ester &&
                (item.ester != Ester.CUSTOM || it.customName == item.customName) &&
                it.timeH <= nowH + 1.0
        }
        val todayCount = matching.count { localDay(it.timeH) == today }

        if (item.everyDays <= 1.0) {
            return if (todayCount >= item.timesPerDay) PlanDayStatus.Taken(todayCount)
            else PlanDayStatus.Due(todayCount, item.timesPerDay)
        }

        if (todayCount > 0) return PlanDayStatus.Taken(todayCount)
        val last = matching.maxByOrNull { it.timeH } ?: return PlanDayStatus.Due(0, 1)
        val lastDay = localDay(last.timeH)
        val nextH = last.timeH + item.everyDays * 24.0
        val nextDay = localDay(nextH)
        return if (today < nextDay) {
            PlanDayStatus.Rest(nextTimeH = nextH, yesterday = (today - lastDay) == 1L)
        } else {
            PlanDayStatus.Due(0, 1)
        }
    }
}
