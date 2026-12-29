package uk.mahiro.hrt.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiBarGroup
import ui.feice.mochi.basic.MochiBarGroupItem
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSegmentedDefaults
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme
import uk.mahiro.hrt.data.AppLang
import uk.mahiro.hrt.data.HrtStore
import uk.mahiro.hrt.domain.AdvisoriesEngine
import uk.mahiro.hrt.domain.Ester
import uk.mahiro.hrt.domain.HRTMode
import uk.mahiro.hrt.domain.PkConstants
import uk.mahiro.hrt.domain.PkEngine
import uk.mahiro.hrt.domain.PlanDayStatus
import uk.mahiro.hrt.domain.PlanItem
import java.util.Locale

@Composable
fun OverviewScreen(
    store: HrtStore,
    onOpenAddDose: () -> Unit,
    onOpenPlan: () -> Unit,
    onOpenSupplies: () -> Unit,
    onOpenWhatIf: () -> Unit,
    onOpenPicture: () -> Unit,
    onOpenYearReview: () -> Unit,
    onSwitchToLabs: () -> Unit,
    onShowToast: (String) -> Unit,
) {
    val data = store.data
    val sim = store.simulation
    val simAhead = store.simulationAhead
    val cal = store.calibration
    val isZh = data.lang == AppLang.ZH
    val cs = MochiTheme.colorScheme
    val isT = data.mode == HRTMode.TRANSMASC
    val active = data.activeModeData

    var rangeIdx by rememberSaveable { mutableIntStateOf(0) } // 0=7d, 1=30d, 2=All
    var showEstimateInfo by rememberSaveable { mutableStateOf(false) }
    var earlyConfirmItem by remember { mutableStateOf<Pair<PlanItem, Double>?>(null) }

    val windowDays = when (rangeIdx) {
        0 -> 7
        1 -> 30
        else -> null
    }

    val nowH = remember(sim, active.events) { System.currentTimeMillis() / 3600_000.0 }
    val hasPrimaryHormone = if (isT) {
        active.events.any { PkConstants.isTestosteroneEster(it.ester) }
    } else {
        active.events.any { PkConstants.isEstradiolEster(it.ester) }
    }

    // Modeled adjuncts present (prioritize CPA, just like Home.tsx)
    val adjunctEsters = remember(active.events, data.bicaModelEnabled) {
        active.events
            .map { it.ester }
            .filter { PkConstants.isModeledAdjunct(it) && (it != Ester.BICA || data.bicaModelEnabled) }
            .distinct()
            .sortedBy { if (it == Ester.CPA) 0 else 1 }
    }
    val topAdjunct = adjunctEsters.firstOrNull()
    val topAdjunctNow = if (topAdjunct != null) PkEngine.adjunctAt(sim, topAdjunct, nowH) else 0.0

    val rawPrimaryNow = if (isT) PkEngine.tAt(sim, nowH) else PkEngine.e2At(sim, nowH)
    val canonicalNow = if (isT) rawPrimaryNow else rawPrimaryNow * cal.factorFn(nowH)
    val dispNow = Formatters.convertPrimary(canonicalNow, data)
    val primaryUnit = Formatters.primaryUnit(data)
    val targetRange = if (isT) data.targetRanges.transmasc else data.targetRanges.transfem

    // Companion reading on the right:
    // - Transfem: CPA / modeled adjunct in ng/mL
    // - Transmasc: nmol/L companion for T (or modeled adjunct in ng/mL if no T)
    data class CompanionReading(val label: String, val valueText: String, val unit: String)
    val companion: CompanionReading? = when {
        !hasPrimaryHormone -> null
        isT && canonicalNow > 0.1 -> CompanionReading(
            label = if (isZh) "换算" else "SI",
            valueText = String.format(Locale.US, "%.1f", canonicalNow * PkConstants.T_NGDL_TO_NMOLL),
            unit = "nmol/L",
        )
        topAdjunct != null -> CompanionReading(
            label = Formatters.esterLabel(topAdjunct, null, data.lang),
            valueText = if (topAdjunctNow >= PkConstants.CPA_MIN_NGML) String.format(Locale.US, "%.1f", topAdjunctNow) else "--",
            unit = "ng/mL",
        )
        else -> null
    }

    // Advisories (CPA > 12.5 mg/d, E2 excess, E2+CPA combined, T excess, and lab both_low/both_high)
    val doseAdvisory = remember(active.events) { AdvisoriesEngine.getDoseAdvisory(active.events, nowH) }
    val labAdvisory = remember(active.labResults) { AdvisoriesEngine.getHormoneLevelAdvisory(active.labResults) }
    val hasModeLab = active.labResults.any { if (isT) PkConstants.isTLabUnit(it.unit) else !PkConstants.isTLabUnit(it.unit) }

    // Low supply check
    val lowSupplies = active.supplies.filter { s ->
        val matchingPlan = active.plan.firstOrNull { it.route == s.route && it.ester == s.ester }
        val dailyUse = if (matchingPlan != null) {
            val mgPerDay = matchingPlan.doseMG * matchingPlan.timesPerDay / matchingPlan.everyDays.coerceAtLeast(1.0)
            if (s.unit == "mg") mgPerDay else mgPerDay / s.unitDoseMG.coerceAtLeast(0.01)
        } else 0.0
        if (dailyUse > 0.0) (s.remaining / dailyUse) <= data.supplyLeadDays else s.remaining <= 3.0
    }

    MochiLazyCompactTitleScaffold(
        title = if (isZh) "概览" else "Overview",
        actions = {
            MochiBarGroup(navId = "overview.actions") {
                MochiBarGroupItem(
                    onClick = onOpenPicture,
                    navId = "overview.picture",
                    contentKey = "image",
                ) {
                    MochiLucideIcon("image", contentDescription = if (isZh) "保存为图片" else "Save picture")
                }
                MochiBarGroupItem(
                    onClick = onOpenAddDose,
                    navId = "overview.add",
                    contentKey = "plus",
                ) {
                    MochiLucideIcon("plus", contentDescription = if (isZh) "记录用药" else "Add dose")
                }
            }
        },
    ) {
        // 1. Hero Readout (Primary + Companion CPA/Adjunct side by side)
        item(key = "hero") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val primaryTitle = when {
                        !hasPrimaryHormone && topAdjunct != null -> Formatters.esterLabel(topAdjunct, null, data.lang)
                        isT -> if (isZh) "当前估算总睾酮" else "Estimated testosterone"
                        else -> if (isZh) "当前估算雌二醇" else "Estimated estradiol"
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(text = primaryTitle, style = MochiTheme.textStyles.subhead, color = cs.onSurfaceVariant)
                        MochiChip(
                            selected = showEstimateInfo,
                            onClick = { showEstimateInfo = !showEstimateInfo },
                            label = if (isZh) "说明" else "Info",
                        )
                    }
                    if (companion != null) {
                        Text(
                            text = companion.label,
                            style = MochiTheme.textStyles.footnote,
                            color = cs.tertiary,
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom,
                ) {
                    // Left: Primary value
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val heroValText = when {
                            !hasPrimaryHormone && topAdjunct != null ->
                                if (topAdjunctNow >= PkConstants.CPA_MIN_NGML) String.format(Locale.US, "%.1f", topAdjunctNow) else "--"
                            canonicalNow > 0.05 ->
                                String.format(Locale.US, if (isT) "%.0f" else "%.1f", dispNow)
                            else -> "--"
                        }
                        val heroUnit = if (!hasPrimaryHormone && topAdjunct != null) "ng/mL" else primaryUnit
                        Text(text = heroValText, style = MochiTheme.textStyles.displayMedium, color = cs.onSurface)
                        Text(
                            text = heroUnit,
                            style = MochiTheme.textStyles.titleLarge,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 5.dp),
                        )
                    }

                    // Right: Companion CPA / Adjunct / nmol/L value
                    if (companion != null) {
                        Row(
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.padding(bottom = 2.dp),
                        ) {
                            Text(
                                text = companion.valueText,
                                style = MochiTheme.textStyles.headlineMedium,
                                color = cs.tertiary,
                            )
                            Text(
                                text = companion.unit,
                                style = MochiTheme.textStyles.footnote,
                                color = cs.onSurfaceVariant,
                                modifier = Modifier.padding(bottom = 3.dp),
                            )
                        }
                    }
                }

                // Extra modeled adjuncts summary if more than 1 (e.g. CPA + P4 + Spiro)
                if (adjunctEsters.size > 1) {
                    Spacer(Modifier.height(4.dp))
                    val extrasText = adjunctEsters.drop(if (hasPrimaryHormone) 1 else 1).mapNotNull { adj ->
                        val v = PkEngine.adjunctAt(sim, adj, nowH)
                        if (v >= PkConstants.CPA_MIN_NGML) "${adj.wire} ${String.format(Locale.US, "%.1f", v)} ng/mL" else null
                    }.joinToString("   ")
                    if (extrasText.isNotEmpty()) {
                        Text(text = extrasText, style = MochiTheme.textStyles.labelSmall, color = cs.onSurfaceVariant)
                    }
                }

                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (hasPrimaryHormone) Formatters.levelZoneLabel(canonicalNow, data)
                        else if (topAdjunct != null) (if (isZh) "仅记录辅助药物" else "Adjunct only")
                        else (if (isZh) "暂无估算数据" else "No estimate yet"),
                        style = MochiTheme.textStyles.footnote,
                        color = cs.primary,
                    )
                    if (active.events.isNotEmpty() && !hasModeLab) {
                        MochiChip(
                            selected = false,
                            onClick = onSwitchToLabs,
                            label = if (isZh) "添加血检校准 ›" else "Add lab to calibrate ›",
                        )
                    }
                }

                if (hasPrimaryHormone) {
                    Spacer(Modifier.height(10.dp))
                    HormoneRulerGauge(
                        canonicalValue = canonicalNow,
                        targetMin = targetRange.min,
                        targetMax = targetRange.max,
                        targetEnabled = targetRange.enabled,
                        isTransmasc = isT,
                    )
                }

                if (showEstimateInfo) {
                    Spacer(Modifier.height(10.dp))
                    MochiListCard {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = if (isZh) "关于浓度估算" else "About these estimates",
                                style = MochiTheme.textStyles.titleSmall,
                                color = cs.onSurface,
                            )
                            Text(
                                text = if (isZh) {
                                    "数值由药代动力学隔室模型结合体重与年龄推算，仅作参考，并非医疗建议。个体吸收与清除差异较大，录入血液化验单后模型会自动向你的真实水平校准。"
                                } else {
                                    "Estimated from a pharmacokinetic compartment model adjusted for weight and age. Individual response varies widely; add blood test results in Labs to calibrate the curve to you."
                                },
                                style = MochiTheme.textStyles.footnote,
                                color = cs.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        // 2. Dose / Hormone Safety Advisories (CPA ceiling, E2 ceiling, E2+CPA, T, Both Low/High labs)
        if (doseAdvisory != null || labAdvisory != null) {
            item(key = "advisories") {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (doseAdvisory != null) {
                        val (title, body) = Formatters.doseAdvisoryText(doseAdvisory, data.lang)
                        MochiListCard {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    MochiLucideIcon("triangle-alert", tint = cs.error, size = 18.dp)
                                    Text(text = title, style = MochiTheme.textStyles.titleSmall, color = cs.error)
                                }
                                Text(text = body, style = MochiTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                            }
                        }
                    }
                    if (labAdvisory != null) {
                        val (title, body) = Formatters.hormoneAdvisoryText(labAdvisory, data.lang)
                        MochiListCard {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    MochiLucideIcon("triangle-alert", tint = cs.error, size = 18.dp)
                                    Text(text = title, style = MochiTheme.textStyles.titleSmall, color = cs.error)
                                }
                                Text(text = body, style = MochiTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }

        // 3. Low supply alert
        if (lowSupplies.isNotEmpty()) {
            item(key = "supply_warn") {
                MochiListSection(
                    header = if (isZh) "库存提醒" else "Low supplies",
                    modifier = Modifier.padding(top = 8.dp),
                ) {
                    lowSupplies.forEach { sup ->
                        MochiListRow(
                            title = sup.name,
                            subtitle = if (isZh) "剩余 ${Formatters.trimZero(sup.remaining)} ${sup.unit}" else "${Formatters.trimZero(sup.remaining)} ${sup.unit} left",
                            leading = { MochiLucideIcon("triangle-alert", tint = cs.error) },
                            chevron = true,
                            onClick = onOpenSupplies,
                        )
                    }
                }
            }
        }

        // 4. Today's Medication Plan (with exact Due / Taken / Rest status + Undo)
        item(key = "today_plan") {
            MochiListSection(
                header = if (isZh) "用药计划" else "Medication plan",
                modifier = Modifier.padding(top = 12.dp),
            ) {
                if (active.plan.isEmpty()) {
                    MochiListRow(
                        title = if (isZh) "设置常用用药计划" else "Set up medication plan",
                        subtitle = if (isZh) "设置后可在此一键记录今日用药并开启未来预测曲线" else "One-tap logging and ahead forecast curve",
                        leading = { MochiLucideIcon("calendar-clock") },
                        chevron = true,
                        onClick = onOpenPlan,
                    )
                } else {
                    active.plan.forEach { planItem ->
                        val st = AdvisoriesEngine.planStatus(planItem, active.events, nowH)
                        val undoable = store.undoablePlanLogs.containsKey(planItem.id)
                        val statusText = when (st) {
                            is PlanDayStatus.Taken -> if (isZh) "今日已完成" else "Done today"
                            is PlanDayStatus.Due -> if (st.done > 0) {
                                if (isZh) "今日已完成 ${st.done}/${st.total}" else "${st.done} of ${st.total} done"
                            } else {
                                if (isZh) "今日待服 · ${Formatters.trimZero(planItem.doseMG)} mg" else "Due today · ${Formatters.trimZero(planItem.doseMG)} mg"
                            }
                            is PlanDayStatus.Rest -> {
                                val nextStr = Formatters.formatDueDay(st.nextTimeH, nowH, data.lang)
                                if (isZh) "今日无需服用 · 下次 $nextStr" else "None today, next $nextStr"
                            }
                        }

                        MochiListRow(
                            title = Formatters.esterLabel(planItem.ester, planItem.customName, data.lang),
                            subtitle = statusText,
                            trailing = {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (undoable) {
                                        MochiButton(
                                            onClick = {
                                                if (store.undoPlanLog(planItem.id)) {
                                                    onShowToast(if (isZh) "已撤销刚才的记录" else "Undone")
                                                }
                                            },
                                            style = MochiButtonStyle.Tonal,
                                            minHeight = 32.dp,
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        ) {
                                            Text(if (isZh) "撤销" else "Undo")
                                        }
                                    }
                                    MochiButton(
                                        onClick = {
                                            if (st is PlanDayStatus.Rest) {
                                                earlyConfirmItem = planItem to st.nextTimeH
                                            } else {
                                                store.logPlanItemNow(planItem)
                                                onShowToast(if (isZh) "已记录一次用药" else "Dose logged")
                                            }
                                        },
                                        style = if (st is PlanDayStatus.Due) MochiButtonStyle.Filled else MochiButtonStyle.Tonal,
                                        minHeight = 32.dp,
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                                    ) {
                                        Text(
                                            when (st) {
                                                is PlanDayStatus.Due -> if (isZh) "记录" else "Log"
                                                is PlanDayStatus.Taken -> if (isZh) "再记" else "Done"
                                                is PlanDayStatus.Rest -> if (isZh) "提前记" else "Log"
                                            },
                                        )
                                    }
                                }
                            },
                        )
                    }
                    MochiListRow(
                        title = if (isZh) "管理用药计划" else "Manage medication plan",
                        value = "${active.plan.size}",
                        chevron = true,
                        onClick = onOpenPlan,
                    )
                }
            }
        }

        // 5. Hormone Level Timeline Chart (with Split CPA/Adjunct plot + Ahead forecast toggle)
        item(key = "timeline") {
            Column(modifier = Modifier.padding(top = 20.dp, start = 16.dp, end = 16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text(
                            text = if (isZh) "激素浓度曲线" else "Hormone level timeline",
                            style = MochiTheme.textStyles.titleMedium,
                            color = cs.onSurface,
                        )
                        val calBadge = buildList {
                            if (cal.n > 0) {
                                add(if (isZh) "校准 ×${String.format(Locale.US, "%.2f", cal.scale)}" else "Cal ×${String.format(Locale.US, "%.2f", cal.scale)}")
                            }
                            if (cal.fitErrPct != null) {
                                add("±${String.format(Locale.US, "%.0f", cal.fitErrPct)}%")
                            }
                        }.joinToString(" ")
                        if (calBadge.isNotEmpty()) {
                            Text(text = calBadge, style = MochiTheme.textStyles.labelSmall, color = cs.primary)
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (active.plan.isNotEmpty()) {
                            MochiChip(
                                selected = data.showPrediction,
                                onClick = { store.setShowPrediction(!data.showPrediction) },
                                label = if (isZh) "预测" else "Ahead",
                            )
                        }
                        MochiSegmentedControl(
                            selectedIndex = rangeIdx,
                            onSelect = { rangeIdx = it },
                            items = if (isZh) persistentListOf("7天", "30天", "全部") else persistentListOf("7d", "30d", "All"),
                            behavior = MochiSegmentedDefaults.behavior(height = 30.dp, segmentPadding = 8.dp),
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                MochiListCard {
                    Box(modifier = Modifier.padding(14.dp)) {
                        HormoneTimelineChart(
                            sim = sim,
                            simAhead = simAhead,
                            calibration = cal,
                            data = data,
                            windowDays = windowDays,
                        )
                    }
                }
            }
        }

        // 6. Heatmap Activity Card
        item(key = "heatmap") {
            Column(modifier = Modifier.padding(top = 20.dp, start = 16.dp, end = 16.dp)) {
                MochiListCard {
                    Box(modifier = Modifier.padding(14.dp)) {
                        DoseHeatmapGrid(events = active.events, lang = data.lang)
                    }
                }
            }
        }

        // 7. Tools (What-if, Supplies, Year Review)
        item(key = "tools") {
            MochiListSection(
                header = if (isZh) "工具" else "Tools",
                modifier = Modifier.padding(top = 20.dp, bottom = 24.dp),
            ) {
                MochiListRow(
                    title = if (isZh) "方案推演 (What-if)" else "What-if planner",
                    subtitle = if (isZh) "对比当前方案与计划调整后的稳态浓度" else "Compare current regimen with a planned change",
                    leading = { MochiLucideIcon("chart-spline") },
                    chevron = true,
                    onClick = onOpenWhatIf,
                )
                MochiListRow(
                    title = if (isZh) "物资库存" else "Supplies",
                    value = if (isZh) "${active.supplies.size} 项" else "${active.supplies.size}",
                    leading = { MochiLucideIcon("package") },
                    chevron = true,
                    onClick = onOpenSupplies,
                )
                MochiListRow(
                    title = if (isZh) "年度回顾" else "Year in review",
                    subtitle = if (isZh) "按年份统计用药总量、月度曲线与血检回顾" else "Annual totals, level trend and calendar",
                    leading = { MochiLucideIcon("sparkles") },
                    chevron = true,
                    onClick = onOpenYearReview,
                )
            }
        }
    }

    // Confirmation dialog for logging on a rest day
    val confirmPair = earlyConfirmItem
    MochiDialog(
        visible = confirmPair != null,
        onDismissRequest = { earlyConfirmItem = null },
        title = confirmPair?.let { Formatters.esterLabel(it.first.ester, it.first.customName, data.lang) } ?: "",
        message = confirmPair?.let {
            val nextStr = Formatters.formatDueDay(it.second, nowH, data.lang)
            if (isZh) "按计划下次应服时间为 $nextStr，确认现在提前记录一次用药吗？" else "Next scheduled dose is $nextStr. Log an early dose now?"
        } ?: "",
        actions = persistentListOf(
            MochiDialogAction(if (isZh) "取消" else "Cancel", MochiDialogActionRole.Cancel),
            MochiDialogAction(if (isZh) "确认记录" else "Log now", MochiDialogActionRole.Primary) {
                confirmPair?.let {
                    store.logPlanItemNow(it.first)
                    onShowToast(if (isZh) "已记录一次用药" else "Dose logged")
                }
            },
        ),
    )
}
