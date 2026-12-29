package uk.mahiro.hrt.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme
import uk.mahiro.hrt.data.AppLang
import uk.mahiro.hrt.data.HrtStore
import uk.mahiro.hrt.domain.HRTMode
import uk.mahiro.hrt.domain.PkConstants
import uk.mahiro.hrt.domain.PkEngine
import uk.mahiro.hrt.domain.PlanItem
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun WhatIfScreen(
    store: HrtStore,
) {
    val data = store.data
    val isZh = data.lang == AppLang.ZH
    val cs = MochiTheme.colorScheme
    val isT = data.mode == HRTMode.TRANSMASC
    val routes = PkConstants.routesForMode(data.mode)

    var replaceCurrent by remember { mutableStateOf(true) }
    var horizonIdx by remember { mutableIntStateOf(1) } // 0=4w, 1=8w, 2=12w
    val horizonWeeks = when (horizonIdx) {
        0 -> 4
        1 -> 8
        else -> 12
    }

    val defaultPlan = data.activeModeData.plan.firstOrNull()
    var simRoute by remember { mutableStateOf(defaultPlan?.route ?: routes.first()) }
    val availEsters = PkConstants.drugsFor(data.mode, simRoute)
    var simEster by remember { mutableStateOf(defaultPlan?.ester?.takeIf { it in availEsters } ?: availEsters.first()) }
    if (simEster !in availEsters) simEster = availEsters.first()
    var simDoseText by remember {
        mutableStateOf(
            Formatters.trimZero(defaultPlan?.doseMG ?: PkConstants.usualDoseAndFreq(simRoute, simEster).first),
        )
    }
    var simFreqIdx by remember { mutableIntStateOf(7) } // e7

    val nowH = remember { System.currentTimeMillis() / 3600_000.0 }
    val endH = nowH + horizonWeeks * 7.0 * 24.0

    // Current regimen projection (past events + current plan repeated)
    val currentProjectedEvents = remember(data.activeModeData.events, data.activeModeData.plan, horizonWeeks) {
        data.activeModeData.events + PkEngine.expandPlanToFutureEvents(data.activeModeData.plan, nowH, endH)
    }
    val currentSim = remember(currentProjectedEvents, data.weightKg, data.birthYear, data.pkParams) {
        PkEngine.runSimulation(currentProjectedEvents, data.weightKg, data.birthYear, data.pkParams, data.bicaModelEnabled, nowH, endH)
    }

    // Plan A projection
    val parsedDose = simDoseText.toDoubleOrNull()?.takeIf { it > 0.0 } ?: 4.0
    val freq = PkConstants.FREQUENCIES[simFreqIdx]
    val planAItem = PlanItem(
        id = "whatif_a",
        route = simRoute,
        ester = simEster,
        doseMG = parsedDose,
        everyDays = freq.everyDays,
        timesPerDay = freq.timesPerDay,
    )
    val planAEvents = remember(data.activeModeData.events, data.activeModeData.plan, replaceCurrent, planAItem, horizonWeeks) {
        val futureBase = if (replaceCurrent) emptyList() else PkEngine.expandPlanToFutureEvents(data.activeModeData.plan, nowH, endH)
        data.activeModeData.events + futureBase + PkEngine.expandPlanToFutureEvents(listOf(planAItem), nowH, endH)
    }
    val planASim = remember(planAEvents, data.weightKg, data.birthYear, data.pkParams) {
        PkEngine.runSimulation(planAEvents, data.weightKg, data.birthYear, data.pkParams, data.bicaModelEnabled, nowH, endH)
    }

    // Steady-state metrics over last week of horizon
    data class Metrics(val trough: Double, val peak: Double, val avg: Double, val inRangePct: Int)
    fun computeMetrics(sim: uk.mahiro.hrt.domain.SimulationResult?): Metrics {
        if (sim == null) return Metrics(0.0, 0.0, 0.0, 0)
        val wStart = endH - 7.0 * 24.0
        val n = 168
        val range = if (isT) data.targetRanges.transmasc else data.targetRanges.transfem
        var mn = Double.MAX_VALUE
        var mx = 0.0
        var sum = 0.0
        var inR = 0
        for (i in 0 until n) {
            val t = wStart + i
            val v = if (isT) PkEngine.tAt(sim, t) else PkEngine.e2At(sim, t)
            if (v < mn) mn = v
            if (v > mx) mx = v
            sum += v
            if (v in range.min..range.max) inR++
        }
        return Metrics(
            trough = Formatters.convertPrimary(if (mn == Double.MAX_VALUE) 0.0 else mn, data),
            peak = Formatters.convertPrimary(mx, data),
            avg = Formatters.convertPrimary(sum / n, data),
            inRangePct = (inR * 100.0 / n).roundToInt(),
        )
    }

    val curMetrics = remember(currentSim, data.usePmolForE2, data.useNmolForT) { computeMetrics(currentSim) }
    val planMetrics = remember(planASim, data.usePmolForE2, data.useNmolForT) { computeMetrics(planASim) }
    val unit = Formatters.primaryUnit(data)

    MochiLazyCompactTitleScaffold(
        title = if (isZh) "方案推演 (What-if)" else "What-if",
        navigationIcon = { MochiBackButton() },
    ) {
        // 1. Replace vs Stack switch
        item(key = "replace_switch") {
            MochiListSection(modifier = Modifier.padding(top = 8.dp)) {
                MochiListRow(
                    title = if (isZh) "替换当前用药计划" else "Replace current regimen",
                    subtitle = if (isZh) "关闭则在当前方案基础上叠加" else "Off: stacks on the current regimen",
                    trailing = { MochiSwitch(checked = replaceCurrent, onCheckedChange = { replaceCurrent = it }) },
                )
            }
        }

        // 2. Horizon + Comparison Chart
        item(key = "chart") {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column {
                        Text(
                            text = if (isZh) "┄ 当前方案   ━ 方案 A" else "┄ As now   ━ Plan A",
                            style = MochiTheme.textStyles.footnote,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    MochiSegmentedControl(
                        selectedIndex = horizonIdx,
                        onSelect = { horizonIdx = it },
                        items = if (isZh) persistentListOf("4周", "8周", "12周") else persistentListOf("4 wk", "8 wk", "12 wk"),
                    )
                }
                Spacer(Modifier.height(10.dp))
                MochiListCard {
                    Box(modifier = Modifier.padding(14.dp)) {
                        WhatIfComparisonChart(
                            nowH = nowH,
                            endH = endH,
                            currentSim = currentSim,
                            planSim = planASim,
                            data = data,
                        )
                    }
                }
            }
        }

        // 3. Steady-State Metrics Table
        item(key = "metrics") {
            MochiListSection(
                header = if (isZh) "第 $horizonWeeks 周稳态对比 ($unit)" else "Week $horizonWeeks steady ($unit)",
                modifier = Modifier.padding(top = 8.dp),
            ) {
                MochiListRow(
                    title = if (isZh) "方案 A" else "Plan A",
                    subtitle = if (isZh) "谷 ${String.format(Locale.US, "%.0f", planMetrics.trough)} · 峰 ${String.format(Locale.US, "%.0f", planMetrics.peak)} · 均 ${String.format(Locale.US, "%.0f", planMetrics.avg)}"
                    else "Trough ${String.format(Locale.US, "%.0f", planMetrics.trough)} · Peak ${String.format(Locale.US, "%.0f", planMetrics.peak)} · Avg ${String.format(Locale.US, "%.0f", planMetrics.avg)}",
                    value = "${planMetrics.inRangePct}%",
                )
                MochiListRow(
                    title = if (isZh) "维持当前方案" else "As now",
                    subtitle = if (isZh) "谷 ${String.format(Locale.US, "%.0f", curMetrics.trough)} · 峰 ${String.format(Locale.US, "%.0f", curMetrics.peak)} · 均 ${String.format(Locale.US, "%.0f", curMetrics.avg)}"
                    else "Trough ${String.format(Locale.US, "%.0f", curMetrics.trough)} · Peak ${String.format(Locale.US, "%.0f", curMetrics.peak)} · Avg ${String.format(Locale.US, "%.0f", curMetrics.avg)}",
                    value = "${curMetrics.inRangePct}%",
                )
            }
        }

        // 4. Plan A Parameter Controls
        item(key = "plan_controls") {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(if (isZh) "调整方案 A 参数" else "Configure Plan A", style = MochiTheme.textStyles.titleMedium, color = cs.onSurface)
                MochiSegmentedControl(
                    selectedIndex = routes.indexOf(simRoute).coerceAtLeast(0),
                    onSelect = { idx ->
                        simRoute = routes[idx]
                        val next = PkConstants.drugsFor(data.mode, simRoute)
                        if (simEster !in next) simEster = next.first()
                    },
                    items = routes.map { Formatters.routeLabel(it, data.lang) }.toImmutableList(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    availEsters.forEach { e ->
                        MochiChip(
                            selected = simEster == e,
                            onClick = { simEster = e },
                            label = Formatters.esterLabel(e, null, data.lang),
                        )
                    }
                }
                MochiTextField(
                    value = simDoseText,
                    onValueChange = { simDoseText = it },
                    placeholder = if (isZh) "剂量 (mg)" else "Dose (mg)",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PkConstants.FREQUENCIES.forEachIndexed { i, f ->
                        MochiChip(
                            selected = simFreqIdx == i,
                            onClick = { simFreqIdx = i },
                            label = if (isZh) f.zhLabel else f.enLabel,
                        )
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}
