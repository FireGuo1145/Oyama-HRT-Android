package uk.mahiro.hrt.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme
import uk.mahiro.hrt.data.AppLang
import uk.mahiro.hrt.data.HrtStore
import uk.mahiro.hrt.domain.AdvisoriesEngine
import uk.mahiro.hrt.domain.HRTMode
import uk.mahiro.hrt.domain.PkEngine
import java.util.Calendar
import java.util.Locale
import kotlin.math.max

@Composable
fun YearReviewScreen(
    store: HrtStore,
) {
    val data = store.data
    val sim = store.simulation
    val cal = store.calibration
    val isZh = data.lang == AppLang.ZH
    val cs = MochiTheme.colorScheme
    val isT = data.mode == HRTMode.TRANSMASC
    val events = data.activeModeData.events
    val labs = data.activeModeData.labResults

    val years = remember(events) {
        val c = Calendar.getInstance()
        events.map { e ->
            c.timeInMillis = (e.timeH * 3600_000.0).toLong()
            c.get(Calendar.YEAR)
        }.distinct().sortedDescending()
    }
    var selectedYear by remember(years) {
        mutableIntStateOf(years.firstOrNull() ?: Calendar.getInstance().get(Calendar.YEAR))
    }

    val yearStartCal = remember(selectedYear) {
        Calendar.getInstance().apply {
            set(selectedYear, Calendar.JANUARY, 1, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
    }
    val yearEndCal = remember(selectedYear) {
        Calendar.getInstance().apply {
            set(selectedYear + 1, Calendar.JANUARY, 1, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
    }
    val startH = yearStartCal.timeInMillis / 3600_000.0
    val endH = minOf(yearEndCal.timeInMillis / 3600_000.0, System.currentTimeMillis() / 3600_000.0)

    val yearEvents = remember(events, startH, endH) {
        events.filter { it.timeH in startH..endH }.sortedBy { it.timeH }
    }
    val yearLabs = remember(labs, startH, endH) {
        labs.filter { it.timeH in startH..endH }.sortedByDescending { it.timeH }
    }

    val doseDays = remember(yearEvents) {
        yearEvents.map { AdvisoriesEngine.localDay(it.timeH) }.distinct().sorted()
    }
    val longestStreak = remember(doseDays) {
        if (doseDays.isEmpty()) 0
        else {
            var best = 1
            var cur = 1
            for (i in 1 until doseDays.size) {
                if (doseDays[i] - doseDays[i - 1] <= 1L) cur++ else cur = 1
                if (cur > best) best = cur
            }
            best
        }
    }

    // Monthly average curve across the year
    val monthlyAvg = remember(sim, cal, selectedYear, startH, endH, isT, data.usePmolForE2, data.useNmolForT) {
        if (sim == null || yearEvents.isEmpty()) emptyList()
        else (0 until 12).map { m ->
            val mStart = Calendar.getInstance().apply {
                set(selectedYear, m, 1, 0, 0, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis / 3600_000.0
            val mEnd = Calendar.getInstance().apply {
                set(selectedYear, m + 1, 1, 0, 0, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis / 3600_000.0
            if (mStart > endH || mEnd < yearEvents.first().timeH) {
                0.0
            } else {
                val samples = 15
                var sum = 0.0
                for (i in 0 until samples) {
                    val t = mStart + (minOf(mEnd, endH) - mStart) * i / (samples - 1).coerceAtLeast(1)
                    val raw = if (isT) PkEngine.tAt(sim, t) else PkEngine.e2At(sim, t)
                    val v = if (isT) raw else raw * cal.factorFn(t)
                    sum += Formatters.convertPrimary(v, data)
                }
                sum / samples
            }
        }
    }
    val nonZeroAvg = monthlyAvg.filter { it > 0.5 }
    val yearAvg = if (nonZeroAvg.isNotEmpty()) nonZeroAvg.average() else null
    val unit = Formatters.primaryUnit(data)

    val byDrug = remember(yearEvents, data.lang) {
        yearEvents.groupBy {
            "${Formatters.esterLabel(it.ester, it.customName, data.lang)} · ${Formatters.routeLabel(it.route, data.lang)}"
        }.entries.sortedByDescending { it.value.size }
    }

    MochiLazyCompactTitleScaffold(
        title = if (isZh) "年度回顾" else "Year in Review",
        navigationIcon = { MochiBackButton() },
    ) {
        if (years.isEmpty()) {
            item(key = "empty") {
                MochiEmptyState(
                    icon = { MochiLucideIcon("sparkles", size = 40.dp) },
                    title = if (isZh) "暂无年度数据" else "No records to review",
                    message = if (isZh) "记录用药后，这里会按年份生成你的用药统计与趋势曲线" else "Log doses to see your annual review",
                    modifier = Modifier.padding(top = 48.dp),
                )
            }
        } else {
            // Year selector
            if (years.size > 1) {
                item(key = "years") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        years.forEach { y ->
                            MochiChip(
                                selected = selectedYear == y,
                                onClick = { selectedYear = y },
                                label = "$y",
                            )
                        }
                    }
                }
            }

            // Summary metrics
            item(key = "totals") {
                MochiListSection(
                    header = if (isZh) "${selectedYear} 年总览" else "$selectedYear Summary",
                    modifier = Modifier.padding(top = 8.dp),
                ) {
                    MochiListRow(
                        title = if (isZh) "总用药次数" else "Total doses",
                        value = "${yearEvents.size}",
                    )
                    MochiListRow(
                        title = if (isZh) "有用药天数" else "Days with doses",
                        value = if (isZh) "${doseDays.size} 天" else "${doseDays.size} d",
                    )
                    MochiListRow(
                        title = if (isZh) "最长连续打卡" else "Longest daily streak",
                        value = if (isZh) "$longestStreak 天" else "$longestStreak d",
                    )
                    if (yearAvg != null) {
                        MochiListRow(
                            title = if (isZh) "年度估算均值" else "Estimated average",
                            value = "${String.format(Locale.US, "%.1f", yearAvg)} $unit",
                        )
                    }
                }
            }

            // Monthly level curve
            if (monthlyAvg.any { it > 0.5 }) {
                item(key = "curve") {
                    val yMax = max(50.0, (monthlyAvg.maxOrNull() ?: 50.0) * 1.2)
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                        Text(
                            text = if (isZh) "月度估算浓度趋势 ($unit)" else "Monthly level trend ($unit)",
                            style = MochiTheme.textStyles.titleMedium,
                            color = cs.onSurface,
                        )
                        Spacer(Modifier.height(8.dp))
                        MochiListCard {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Canvas(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(150.dp),
                                ) {
                                    val w = size.width
                                    val h = size.height
                                    val path = Path()
                                    val fill = Path()
                                    var started = false
                                    for (m in 0 until 12) {
                                        val px = w * m / 11f
                                        val py = h - (monthlyAvg[m] / yMax).toFloat().coerceIn(0f, 1f) * h
                                        if (!started) {
                                            path.moveTo(px, py)
                                            fill.moveTo(px, h)
                                            fill.lineTo(px, py)
                                            started = true
                                        } else {
                                            path.lineTo(px, py)
                                            fill.lineTo(px, py)
                                        }
                                    }
                                    fill.lineTo(w, h)
                                    fill.close()
                                    drawPath(fill, color = cs.primary.copy(alpha = 0.12f))
                                    drawPath(path, color = cs.primary, style = Stroke(width = 4f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                                }
                                Spacer(Modifier.height(4.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    listOf(1, 3, 5, 7, 9, 11).forEach { m ->
                                        Text(
                                            text = if (isZh) "${m}月" else "M$m",
                                            style = MochiTheme.textStyles.labelSmall,
                                            color = cs.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Full-year 52-week mini heatmap
            item(key = "year_heatmap") {
                val startDay = AdvisoriesEngine.localDay(startH)
                val dayCounts = remember(yearEvents) {
                    val map = HashMap<Long, Int>()
                    yearEvents.forEach { e ->
                        val d = AdvisoriesEngine.localDay(e.timeH)
                        map[d] = (map[d] ?: 0) + 1
                    }
                    map
                }
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text(
                        text = if (isZh) "全年用药日历" else "Annual dose calendar",
                        style = MochiTheme.textStyles.titleMedium,
                        color = cs.onSurface,
                    )
                    Spacer(Modifier.height(8.dp))
                    MochiListCard {
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp)
                                .height(68.dp),
                        ) {
                            val cols = 53
                            val gap = 1.5.dp.toPx()
                            val cellW = (size.width - gap * (cols - 1)) / cols
                            val cellH = (size.height - gap * 6) / 7
                            val rad = CornerRadius(1.5.dp.toPx(), 1.5.dp.toPx())
                            for (c in 0 until cols) {
                                for (r in 0 until 7) {
                                    val dayNum = startDay + c * 7 + r
                                    val cnt = dayCounts[dayNum] ?: 0
                                    val color = when {
                                        cnt == 0 -> cs.surfaceContainerHighest.copy(alpha = 0.55f)
                                        cnt == 1 -> cs.primary.copy(alpha = 0.45f)
                                        else -> cs.primary
                                    }
                                    drawRoundRect(
                                        color = color,
                                        topLeft = Offset(c * (cellW + gap), r * (cellH + gap)),
                                        size = Size(cellW, cellH),
                                        cornerRadius = rad,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Medicines used
            if (byDrug.isNotEmpty()) {
                item(key = "drugs") {
                    MochiListSection(
                        header = if (isZh) "使用的药物" else "Medicines used",
                        modifier = Modifier.padding(top = 12.dp),
                    ) {
                        byDrug.forEach { (label, list) ->
                            val totalMg = list.sumOf { it.doseMG }
                            MochiListRow(
                                title = label,
                                subtitle = if (totalMg > 0.0) (if (isZh) "累计 ${Formatters.trimZero(totalMg)} mg" else "Total ${Formatters.trimZero(totalMg)} mg") else null,
                                value = if (isZh) "${list.size} 次" else "${list.size}",
                            )
                        }
                    }
                }
            }

            // Labs of that year
            if (yearLabs.isNotEmpty()) {
                item(key = "year_labs") {
                    MochiListSection(
                        header = if (isZh) "当年血检记录 (${yearLabs.size})" else "Labs in $selectedYear (${yearLabs.size})",
                        modifier = Modifier.padding(top = 12.dp, bottom = 28.dp),
                    ) {
                        yearLabs.forEach { l ->
                            MochiListRow(
                                title = "${Formatters.trimZero(l.concValue)} ${l.unit}",
                                value = Formatters.formatShortDate(l.timeH, data.lang),
                            )
                        }
                    }
                }
            } else {
                item(key = "bottom_pad") { Spacer(Modifier.height(28.dp)) }
            }
        }
    }
}
