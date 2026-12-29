package uk.mahiro.hrt.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import ui.feice.mochi.basic.MochiBarButton
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiRemovableChip
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSlider
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.list.MochiSwipeAction
import ui.feice.mochi.list.MochiSwipeRow
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme
import uk.mahiro.hrt.data.AppLang
import uk.mahiro.hrt.data.HrtStore
import uk.mahiro.hrt.domain.DoseEvent
import uk.mahiro.hrt.domain.DoseTemplate
import uk.mahiro.hrt.domain.Ester
import uk.mahiro.hrt.domain.ExtraKey
import uk.mahiro.hrt.domain.GelSite
import uk.mahiro.hrt.domain.PkConstants
import uk.mahiro.hrt.domain.PkEngine
import uk.mahiro.hrt.domain.Route
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

@Composable
fun HistoryScreen(
    store: HrtStore,
    onOpenAddDose: () -> Unit,
    onEditDose: (DoseEvent) -> Unit,
    onShowToast: (String) -> Unit,
) {
    val data = store.data
    val isZh = data.lang == AppLang.ZH
    val cs = MochiTheme.colorScheme
    val events = data.activeModeData.events
    val routes = PkConstants.routesForMode(data.mode, includeRemove = true)
    var selectedRoute by rememberSaveable { mutableStateOf<String?>(null) }

    val filtered = remember(events, selectedRoute) {
        val r = selectedRoute?.let { Route.fromWire(it) }
        val base = if (r == null) events else events.filter { it.route == r }
        base.sortedByDescending { it.timeH }
    }

    val grouped = remember(filtered, data.lang) {
        filtered.groupBy { Formatters.formatDateHeader(it.timeH, data.lang) }
    }

    MochiLazyCompactTitleScaffold(
        title = if (isZh) "用药记录" else "Dose History",
        actions = {
            MochiBarIconButton(onClick = onOpenAddDose) {
                MochiLucideIcon("plus", contentDescription = if (isZh) "添加用药" else "Add dose")
            }
        },
    ) {
        item(key = "filters") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MochiChip(
                    selected = selectedRoute == null,
                    onClick = { selectedRoute = null },
                    label = if (isZh) "全部 (${events.size})" else "All (${events.size})",
                )
                routes.forEach { r ->
                    MochiChip(
                        selected = selectedRoute == r.wire,
                        onClick = { selectedRoute = if (selectedRoute == r.wire) null else r.wire },
                        label = Formatters.routeLabel(r, data.lang),
                    )
                }
            }
        }

        if (filtered.isEmpty()) {
            item(key = "empty") {
                MochiEmptyState(
                    icon = { MochiLucideIcon("syringe", size = 40.dp) },
                    title = if (isZh) "暂无用药记录" else "No dose records yet",
                    message = if (isZh) "点击右上角 + 记录第一次用药" else "Tap + in the top bar to log your first dose",
                    modifier = Modifier.padding(top = 48.dp),
                )
            }
        } else {
            grouped.forEach { (dateHeader, dayEvents) ->
                item(key = "day_$dateHeader") {
                    MochiListSection(
                        header = dateHeader,
                        modifier = Modifier.padding(top = 8.dp),
                    ) {
                        dayEvents.forEach { event ->
                            MochiSwipeRow(
                                actions = listOf(
                                    MochiSwipeAction(
                                        label = if (isZh) "删除" else "Delete",
                                        color = cs.error,
                                        onClick = {
                                            store.deleteDose(event.id)
                                            onShowToast(if (isZh) "已删除用药记录" else "Dose deleted")
                                        },
                                        removesRow = true,
                                    ),
                                ),
                            ) {
                                MochiListRow(
                                    title = Formatters.esterLabel(event.ester, event.customName, data.lang),
                                    subtitle = "${Formatters.routeLabel(event.route, data.lang)} · ${Formatters.formatDoseAmount(event, data.lang)}",
                                    value = Formatters.formatTimeHm(event.timeH),
                                    chevron = true,
                                    onClick = { onEditDose(event) },
                                )
                            }
                        }
                    }
                }
            }
            item(key = "spacer_bottom") {
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
fun DoseEditorScreen(
    store: HrtStore,
    editingEvent: DoseEvent?,
    onBack: () -> Unit,
    onShowToast: (String) -> Unit,
) {
    val data = store.data
    val isZh = data.lang == AppLang.ZH
    val cs = MochiTheme.colorScheme
    val routes = PkConstants.routesForMode(data.mode, includeRemove = true)
    val templates = data.activeModeData.doseTemplates

    val lastEvent = data.activeModeData.events.firstOrNull()
    var route by remember {
        mutableStateOf(
            editingEvent?.route ?: lastEvent?.route?.takeIf { it in routes && it != Route.PATCH_REMOVE } ?: routes.first(),
        )
    }
    val availableEsters = remember(data.mode, route) { PkConstants.drugsFor(data.mode, route) }
    var ester by remember {
        mutableStateOf(
            editingEvent?.ester?.takeIf { it in availableEsters }
                ?: lastEvent?.ester?.takeIf { it in availableEsters }
                ?: availableEsters.first(),
        )
    }
    if (ester !in availableEsters) ester = availableEsters.first()

    var customName by remember { mutableStateOf(editingEvent?.customName ?: "") }

    // Dual raw <-> equivalent dose fields
    val initRaw = editingEvent?.doseMG ?: PkConstants.usualDoseAndFreq(route, ester).first
    var rawDoseText by remember { mutableStateOf(if (route == Route.PATCH_REMOVE) "0" else Formatters.trimZero(initRaw)) }
    var eqDoseText by remember {
        mutableStateOf(Formatters.trimZero(initRaw * PkConstants.getToHormoneFactor(ester)))
    }

    // Patch dual mode: 0 = rate (µg/day), 1 = reservoir total dose (mg)
    var patchModeIdx by remember {
        mutableIntStateOf(
            if (editingEvent?.route == Route.PATCH_APPLY && editingEvent.extras[ExtraKey.RELEASE_RATE_UG_PER_DAY] == null && editingEvent.doseMG > 0.0) 1 else 0,
        )
    }
    var patchRateText by remember {
        mutableStateOf(
            Formatters.trimZero(editingEvent?.extras?.get(ExtraKey.RELEASE_RATE_UG_PER_DAY) ?: 100.0),
        )
    }
    var patchWearDaysText by remember {
        mutableStateOf(
            editingEvent?.extras?.get(ExtraKey.PATCH_WEAR_H)?.let { Formatters.trimZero(it / 24.0) } ?: "3.5",
        )
    }

    // Sublingual: preset tier vs custom hold minutes slider
    val initCustomTheta = editingEvent?.extras?.get(ExtraKey.SUBLINGUAL_THETA)
    var slUseCustom by remember { mutableStateOf(initCustomTheta != null) }
    var slTierIdx by remember { mutableIntStateOf(editingEvent?.extras?.get(ExtraKey.SUBLINGUAL_TIER)?.toInt()?.coerceIn(0, 3) ?: 2) }
    var slCustomHoldMin by remember {
        mutableFloatStateOf(
            initCustomTheta?.let { PkEngine.sublingualHoldFromTheta(it, data.pkParams).toFloat().coerceIn(1f, 60f) } ?: 10f,
        )
    }

    // Gel site & product converter
    var gelSiteIdx by remember { mutableIntStateOf(editingEvent?.extras?.get(ExtraKey.GEL_SITE)?.toInt()?.coerceIn(0, 2) ?: 0) }
    var showGelCalc by remember { mutableStateOf(false) }
    var gelPresetIdx by remember { mutableIntStateOf(0) }
    var gelCountText by remember { mutableStateOf("1") }

    // Injection concentration calculator
    var showInjCalc by remember { mutableStateOf(false) }
    var injConcText by remember { mutableStateOf("20") } // mg/mL
    var injVolText by remember { mutableStateOf("0.2") } // mL

    // Time
    var timestampMs by remember {
        mutableLongStateOf(
            if (editingEvent != null) (editingEvent.timeH * 3600_000.0).toLong() else System.currentTimeMillis(),
        )
    }
    var dateInputText by remember {
        mutableStateOf(SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(timestampMs)))
    }

    // Batch add
    var batchEnabled by remember { mutableStateOf(false) }
    var batchIntervalDays by remember { mutableStateOf("7") }
    var batchCount by remember { mutableStateOf("4") }

    var deductSupply by remember { mutableStateOf(true) }
    var showSaveTemplateDialog by remember { mutableStateOf(false) }
    var templateNameInput by remember { mutableStateOf("") }
    var managingTemplates by remember { mutableStateOf(false) }

    fun syncFromRaw(newRaw: String, targetEster: Ester = ester) {
        rawDoseText = newRaw
        val v = newRaw.toDoubleOrNull()
        if (v != null && v >= 0.0) {
            eqDoseText = Formatters.trimZero(v * PkConstants.getToHormoneFactor(targetEster))
        }
    }

    fun syncFromEq(newEq: String, targetEster: Ester = ester) {
        eqDoseText = newEq
        val v = newEq.toDoubleOrNull()
        val f = PkConstants.getToHormoneFactor(targetEster)
        if (v != null && v >= 0.0 && f > 0.0) {
            rawDoseText = Formatters.trimZero(v / f)
        }
    }

    fun applyTemplate(tpl: DoseTemplate) {
        route = tpl.route
        ester = tpl.ester
        customName = tpl.customName ?: ""
        syncFromRaw(Formatters.trimZero(tpl.doseMG), tpl.ester)
        if (tpl.route == Route.PATCH_APPLY) {
            val rate = tpl.extras[ExtraKey.RELEASE_RATE_UG_PER_DAY]
            if (rate != null && rate > 0.0) {
                patchModeIdx = 0
                patchRateText = Formatters.trimZero(rate)
            } else {
                patchModeIdx = 1
            }
            patchWearDaysText = tpl.extras[ExtraKey.PATCH_WEAR_H]?.let { Formatters.trimZero(it / 24.0) } ?: ""
        }
        if (tpl.route == Route.SUBLINGUAL) {
            val th = tpl.extras[ExtraKey.SUBLINGUAL_THETA]
            if (th != null) {
                slUseCustom = true
                slCustomHoldMin = PkEngine.sublingualHoldFromTheta(th, data.pkParams).toFloat().coerceIn(1f, 60f)
            } else {
                slUseCustom = false
                slTierIdx = tpl.extras[ExtraKey.SUBLINGUAL_TIER]?.toInt()?.coerceIn(0, 3) ?: 2
            }
        }
        if (tpl.route == Route.GEL) {
            gelSiteIdx = tpl.extras[ExtraKey.GEL_SITE]?.toInt()?.coerceIn(0, 2) ?: 0
        }
        onShowToast(if (isZh) "已套用模板「${tpl.name}」" else "Applied template ${tpl.name}")
    }

    fun buildCurrentExtras(): Map<String, Double> {
        val extras = mutableMapOf<String, Double>()
        when (route) {
            Route.SUBLINGUAL -> {
                if (slUseCustom) {
                    extras[ExtraKey.SUBLINGUAL_THETA] = PkEngine.sublingualThetaFromHold(slCustomHoldMin.toDouble(), data.pkParams)
                } else {
                    extras[ExtraKey.SUBLINGUAL_TIER] = slTierIdx.toDouble()
                }
            }
            Route.GEL -> extras[ExtraKey.GEL_SITE] = gelSiteIdx.toDouble()
            Route.PATCH_APPLY -> {
                if (patchModeIdx == 0) {
                    val r = patchRateText.toDoubleOrNull() ?: 0.0
                    if (r > 0.0) extras[ExtraKey.RELEASE_RATE_UG_PER_DAY] = r
                }
                val days = patchWearDaysText.trim().toDoubleOrNull()
                if (days != null && days > 0.0) extras[ExtraKey.PATCH_WEAR_H] = days * 24.0
            }
            else -> Unit
        }
        return extras
    }

    fun adjustTimestamp(deltaHours: Long) {
        timestampMs += deltaHours * 3600_000L
        dateInputText = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(timestampMs))
    }

    fun saveDose() {
        val extras = buildCurrentExtras()
        val actualDoseMg = when (route) {
            Route.PATCH_REMOVE -> 0.0
            Route.PATCH_APPLY -> {
                if (patchModeIdx == 0) {
                    val rate = patchRateText.toDoubleOrNull()
                    if (rate == null || rate <= 0.0) {
                        onShowToast(if (isZh) "请输入有效的贴片释放速率 (µg/天)" else "Enter a valid release rate")
                        return
                    }
                    0.0
                } else {
                    val d = rawDoseText.toDoubleOrNull()
                    if (d == null || d <= 0.0 || d > PkConstants.DOSE_MG_MAX) {
                        onShowToast(if (isZh) "请输入有效的剂量数值" else "Enter a valid dose")
                        return
                    }
                    d
                }
            }
            else -> {
                val d = rawDoseText.toDoubleOrNull()
                if (d == null || d <= 0.0 || d > PkConstants.DOSE_MG_MAX) {
                    onShowToast(if (isZh) "请输入有效的剂量数值" else "Enter a valid dose")
                    return
                }
                d
            }
        }

        val parsedDate = runCatching {
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).parse(dateInputText.trim())?.time
        }.getOrNull() ?: timestampMs

        val timeH = parsedDate / 3600_000.0
        val cleanCustom = if (ester == Ester.CUSTOM) customName.trim().takeIf { it.isNotEmpty() } else null

        if (editingEvent == null && batchEnabled && route != Route.PATCH_REMOVE) {
            val interval = (batchIntervalDays.toDoubleOrNull() ?: 7.0).coerceIn(0.5, 180.0)
            val count = (batchCount.toIntOrNull() ?: 4).coerceIn(1, 60)
            val list = (0 until count).map { i ->
                DoseEvent(
                    id = UUID.randomUUID().toString(),
                    route = route,
                    timeH = timeH - i * interval * 24.0,
                    doseMG = actualDoseMg,
                    ester = ester,
                    extras = extras,
                    customName = cleanCustom,
                )
            }
            store.addBatchDoses(list, deductSupply = deductSupply)
            onShowToast(if (isZh) "已批量添加 $count 条记录" else "Added $count doses")
        } else {
            val ev = DoseEvent(
                id = editingEvent?.id ?: UUID.randomUUID().toString(),
                route = route,
                timeH = timeH,
                doseMG = actualDoseMg,
                ester = ester,
                extras = extras,
                customName = cleanCustom,
            )
            store.upsertDose(ev, deductSupply = deductSupply)
            onShowToast(if (isZh) "已保存用药记录" else "Dose saved")
        }
        onBack()
    }

    MochiLazyCompactTitleScaffold(
        title = if (editingEvent != null) (if (isZh) "编辑用药记录" else "Edit Dose") else (if (isZh) "添加用药记录" else "Add Dose"),
        navigationIcon = { MochiBackButton() },
        actions = {
            MochiBarButton(
                text = if (isZh) "保存" else "Save",
                onClick = ::saveDose,
            )
        },
    ) {
        // 0. Saved Templates strip
        if (templates.isNotEmpty()) {
            item(key = "templates") {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (isZh) "常用模板" else "Templates",
                            style = MochiTheme.textStyles.footnote,
                            color = cs.onSurfaceVariant,
                        )
                        MochiChip(
                            selected = managingTemplates,
                            onClick = { managingTemplates = !managingTemplates },
                            label = if (managingTemplates) (if (isZh) "完成" else "Done") else (if (isZh) "管理" else "Manage"),
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        templates.forEach { tpl ->
                            if (managingTemplates) {
                                MochiRemovableChip(
                                    label = tpl.name,
                                    onRemove = {
                                        store.deleteTemplate(tpl.id)
                                        onShowToast(if (isZh) "已删除模板" else "Template removed")
                                    },
                                )
                            } else {
                                MochiChip(
                                    selected = false,
                                    onClick = { applyTemplate(tpl) },
                                    label = tpl.name,
                                )
                            }
                        }
                    }
                }
            }
        }

        // 1. Batch add toggle (new only)
        if (editingEvent == null && route != Route.PATCH_REMOVE) {
            item(key = "batch") {
                MochiListSection(modifier = Modifier.padding(top = 6.dp)) {
                    MochiListRow(
                        title = if (isZh) "批量补录" else "Batch add",
                        subtitle = if (isZh) "按固定间隔向过去连续添加多条记录" else "Repeat this dose at a fixed interval",
                        trailing = { MochiSwitch(checked = batchEnabled, onCheckedChange = { batchEnabled = it }) },
                    )
                }
                if (batchEnabled) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        MochiTextField(
                            value = batchIntervalDays,
                            onValueChange = { batchIntervalDays = it },
                            placeholder = if (isZh) "间隔天数" else "Every N days",
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f),
                        )
                        MochiTextField(
                            value = batchCount,
                            onValueChange = { batchCount = it },
                            placeholder = if (isZh) "次数" else "Count",
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        // 2. Time
        item(key = "time") {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                Text(
                    text = if (isZh) "用药时间 (yyyy-MM-dd HH:mm)" else "Time (yyyy-MM-dd HH:mm)",
                    style = MochiTheme.textStyles.footnote,
                    color = cs.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                MochiTextField(
                    value = dateInputText,
                    onValueChange = { dateInputText = it },
                    placeholder = "2026-10-15 14:00",
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MochiChip(
                        selected = false,
                        onClick = {
                            timestampMs = System.currentTimeMillis()
                            dateInputText = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(timestampMs))
                        },
                        label = if (isZh) "此刻" else "Now",
                    )
                    MochiChip(selected = false, onClick = { adjustTimestamp(-1) }, label = "-1h")
                    MochiChip(selected = false, onClick = { adjustTimestamp(-12) }, label = "-12h")
                    MochiChip(selected = false, onClick = { adjustTimestamp(-24) }, label = "-1d")
                }
            }
        }

        // 3. Route chips (supports all routes including patchRemove / sc / nasal / pellet)
        item(key = "route") {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(
                    text = if (isZh) "给药途径" else "Route",
                    style = MochiTheme.textStyles.footnote,
                    color = cs.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    routes.forEach { r ->
                        MochiChip(
                            selected = route == r,
                            onClick = {
                                route = r
                                val nextDrugs = PkConstants.drugsFor(data.mode, r)
                                if (ester !in nextDrugs) {
                                    ester = nextDrugs.first()
                                }
                                if (editingEvent == null) {
                                    val def = PkConstants.usualDoseAndFreq(r, ester).first
                                    if (r == Route.PATCH_APPLY) patchRateText = Formatters.trimZero(def)
                                    else syncFromRaw(Formatters.trimZero(def), ester)
                                }
                            },
                            label = Formatters.routeLabel(r, data.lang),
                        )
                    }
                }
            }
        }

        // 4. Compound / Ester
        item(key = "compound") {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(
                    text = if (isZh) "药物成分" else "Compound",
                    style = MochiTheme.textStyles.footnote,
                    color = cs.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    availableEsters.forEach { e ->
                        MochiChip(
                            selected = ester == e,
                            onClick = {
                                ester = e
                                if (editingEvent == null && route != Route.PATCH_REMOVE) {
                                    val def = PkConstants.usualDoseAndFreq(route, e).first
                                    syncFromRaw(Formatters.trimZero(def), e)
                                }
                            },
                            label = Formatters.esterLabel(e, null, data.lang),
                        )
                    }
                }
                if (ester == Ester.CUSTOM) {
                    Spacer(Modifier.height(8.dp))
                    MochiTextField(
                        value = customName,
                        onValueChange = { customName = it },
                        placeholder = if (isZh) "输入自定义药物名称" else "Custom medication name",
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        // 5. Route-specific Dose Fields & Calculators
        if (route == Route.PATCH_REMOVE) {
            item(key = "patch_remove_note") {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    MochiListCard {
                        Text(
                            text = if (isZh) "记录移除贴片时间后，药代动力学模型将在该时刻停止吸收并按半衰期衰减。" else "Logging patch removal stops absorption at this time in the PK model.",
                            style = MochiTheme.textStyles.footnote,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                }
            }
        } else if (route == Route.PATCH_APPLY) {
            item(key = "patch_fields") {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    MochiSegmentedControl(
                        selectedIndex = patchModeIdx,
                        onSelect = { patchModeIdx = it },
                        items = if (isZh) persistentListOf("按释放速率 (µg/天)", "按总含药量 (mg)") else persistentListOf("Release rate", "Total dose"),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (patchModeIdx == 0) {
                        MochiTextField(
                            value = patchRateText,
                            onValueChange = { patchRateText = it },
                            placeholder = "100",
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            PkConstants.PATCH_RATE_PRESETS.forEach { preset ->
                                MochiChip(
                                    selected = patchRateText.toDoubleOrNull() == preset,
                                    onClick = { patchRateText = Formatters.trimZero(preset) },
                                    label = "${Formatters.trimZero(preset)} µg/d",
                                )
                            }
                        }
                    } else {
                        MochiTextField(
                            value = rawDoseText,
                            onValueChange = { syncFromRaw(it) },
                            placeholder = "1.5",
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Text(
                        text = if (isZh) "计划佩戴天数（留空表示直到手动移除贴片）" else "Planned wear days (blank = until removed)",
                        style = MochiTheme.textStyles.footnote,
                        color = cs.onSurfaceVariant,
                    )
                    MochiTextField(
                        value = patchWearDaysText,
                        onValueChange = { patchWearDaysText = it },
                        placeholder = "3.5",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MochiChip(
                            selected = patchWearDaysText == "3.5",
                            onClick = { patchWearDaysText = "3.5" },
                            label = if (isZh) "一周两次 (3.5天)" else "Twice/wk (3.5d)",
                        )
                        MochiChip(
                            selected = patchWearDaysText == "7",
                            onClick = { patchWearDaysText = "7" },
                            label = if (isZh) "每周一次 (7天)" else "Weekly (7d)",
                        )
                        MochiChip(
                            selected = patchWearDaysText.isBlank(),
                            onClick = { patchWearDaysText = "" },
                            label = if (isZh) "直到移除" else "Until removed",
                        )
                    }
                }
            }
        } else {
            // Standard / Bidirectional Dose Input
            item(key = "dose_fields") {
                val hasDual = !PkConstants.hasNoHormoneEquivalent(ester) && ester != Ester.E2 && ester != Ester.T
                val hormoneWord = if (PkConstants.isTestosteroneEster(ester)) "T" else "E2"
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isZh) "药物剂量 (mg)" else "Compound dose (mg)",
                                style = MochiTheme.textStyles.footnote,
                                color = cs.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(4.dp))
                            MochiTextField(
                                value = rawDoseText,
                                onValueChange = { syncFromRaw(it) },
                                placeholder = "4.0",
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (hasDual) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (isZh) "等效 $hormoneWord (mg)" else "$hormoneWord equiv (mg)",
                                    style = MochiTheme.textStyles.footnote,
                                    color = cs.onSurfaceVariant,
                                )
                                Spacer(Modifier.height(4.dp))
                                MochiTextField(
                                    value = eqDoseText,
                                    onValueChange = { syncFromEq(it) },
                                    placeholder = "3.05",
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }

                    // Dose reference guide level (E2 oral/SL/gel)
                    if (PkConstants.isEstradiolEster(ester)) {
                        val e2Val = eqDoseText.toDoubleOrNull() ?: 0.0
                        val level = PkConstants.classifyE2Dose(route, e2Val)
                        if (level != null) {
                            val tint = when (level) {
                                PkConstants.DoseLevel.LOW, PkConstants.DoseLevel.MEDIUM -> cs.primary
                                else -> cs.error
                            }
                            Text(
                                text = Formatters.doseLevelLabel(level, data.lang),
                                style = MochiTheme.textStyles.footnote,
                                color = tint,
                            )
                        }
                    }

                    // Injection concentration × volume calculator
                    if (route == Route.INJECTION || route == Route.SC) {
                        MochiChip(
                            selected = showInjCalc,
                            onClick = { showInjCalc = !showInjCalc },
                            label = if (isZh) "按注射液浓度与体积换算 ›" else "Convert concentration × volume ›",
                        )
                        if (showInjCalc) {
                            MochiListCard {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        MochiTextField(
                                            value = injConcText,
                                            onValueChange = { injConcText = it },
                                            placeholder = "mg/mL",
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            modifier = Modifier.weight(1f),
                                        )
                                        MochiTextField(
                                            value = injVolText,
                                            onValueChange = { injVolText = it },
                                            placeholder = "mL",
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                    val calcMg = (injConcText.toDoubleOrNull() ?: 0.0) * (injVolText.toDoubleOrNull() ?: 0.0)
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "= ${Formatters.trimZero(calcMg)} mg",
                                            style = MochiTheme.textStyles.titleSmall,
                                            color = cs.primary,
                                        )
                                        MochiButton(
                                            onClick = { if (calcMg > 0.0) syncFromRaw(Formatters.trimZero(calcMg)) },
                                            style = MochiButtonStyle.Tonal,
                                            minHeight = 32.dp,
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                        ) {
                                            Text(if (isZh) "填入" else "Apply")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 6. Sublingual hold presets + custom slider
        if (route == Route.SUBLINGUAL) {
            item(key = "sl_hold") {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (isZh) "舌下含服时长" else "Sublingual hold duration",
                            style = MochiTheme.textStyles.footnote,
                            color = cs.onSurfaceVariant,
                        )
                        MochiChip(
                            selected = slUseCustom,
                            onClick = { slUseCustom = !slUseCustom },
                            label = if (slUseCustom) (if (isZh) "切换预设档位" else "Use presets") else (if (isZh) "自定义分钟" else "Custom minutes"),
                        )
                    }
                    if (!slUseCustom) {
                        MochiSegmentedControl(
                            selectedIndex = slTierIdx,
                            onSelect = { slTierIdx = it },
                            items = if (isZh) persistentListOf("快 2分", "随意 5分", "标准 10分", "严 15分") else persistentListOf("2m", "5m", "10m", "15m"),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        val theta = PkEngine.sublingualThetaFromHold(slCustomHoldMin.toDouble(), data.pkParams)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = if (isZh) "含服 ${slCustomHoldMin.roundToInt()} 分钟" else "Hold ${slCustomHoldMin.roundToInt()} min",
                                style = MochiTheme.textStyles.subhead,
                                color = cs.onSurface,
                            )
                            Text(
                                text = "θ ≈ ${String.format(Locale.US, "%.3f", theta)}",
                                style = MochiTheme.textStyles.footnote,
                                color = cs.primary,
                            )
                        }
                        MochiSlider(
                            value = slCustomHoldMin,
                            onValueChange = { slCustomHoldMin = it },
                            valueRange = 1f..60f,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }

        // 7. Gel application site + bioavailability + product ruler/pump converter
        if (route == Route.GEL) {
            item(key = "gel_site") {
                val bio = PkEngine.getBioavailabilityMultiplier(
                    Route.GEL,
                    ester,
                    mapOf(ExtraKey.GEL_SITE to gelSiteIdx.toDouble()),
                    data.pkParams,
                )
                val doseVal = rawDoseText.toDoubleOrNull() ?: 0.0
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = if (isZh) "涂抹部位" else "Application site",
                        style = MochiTheme.textStyles.footnote,
                        color = cs.onSurfaceVariant,
                    )
                    MochiSegmentedControl(
                        selectedIndex = gelSiteIdx,
                        onSelect = { gelSiteIdx = it },
                        items = GelSite.entries.map { Formatters.gelSiteLabel(it, data.lang) }.toImmutableList(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = if (isZh) {
                            "估算吸收率：${(bio * 100).roundToInt()}%" + if (doseVal > 0.0) " · 预计入血约 ${Formatters.trimZero(doseVal * bio)} mg" else ""
                        } else {
                            "Bioavailability: ${(bio * 100).roundToInt()}%" + if (doseVal > 0.0) " · Absorbed ≈ ${Formatters.trimZero(doseVal * bio)} mg" else ""
                        },
                        style = MochiTheme.textStyles.footnote,
                        color = cs.primary,
                    )

                    if (ester == Ester.E2) {
                        MochiChip(
                            selected = showGelCalc,
                            onClick = { showGelCalc = !showGelCalc },
                            label = if (isZh) "按计量尺 / 泵 / 袋换算为 mg ›" else "Convert rulers / pumps / sachets ›",
                        )
                        if (showGelCalc) {
                            val preset = PkConstants.GEL_PRESETS[gelPresetIdx]
                            val cnt = gelCountText.toDoubleOrNull() ?: 0.0
                            val mg = cnt * preset.mgPerUnit
                            MochiListCard {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        PkConstants.GEL_PRESETS.forEachIndexed { idx, p ->
                                            MochiChip(
                                                selected = gelPresetIdx == idx,
                                                onClick = { gelPresetIdx = idx },
                                                label = if (isZh) p.zhName else p.enName,
                                            )
                                        }
                                    }
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        MochiTextField(
                                            value = gelCountText,
                                            onValueChange = { gelCountText = it },
                                            placeholder = if (isZh) "数量 (${preset.unitZh})" else "Amount (${preset.unitEn})",
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            text = "= ${Formatters.trimZero(mg)} mg",
                                            style = MochiTheme.textStyles.titleSmall,
                                            color = cs.primary,
                                        )
                                        MochiButton(
                                            onClick = { if (mg > 0.0) syncFromRaw(Formatters.trimZero(mg)) },
                                            style = MochiButtonStyle.Tonal,
                                            minHeight = 32.dp,
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                        ) {
                                            Text(if (isZh) "填入" else "Apply")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 8. Auto deduct supply
        if (editingEvent == null && route != Route.PATCH_REMOVE) {
            item(key = "deduct") {
                MochiListSection(modifier = Modifier.padding(top = 8.dp)) {
                    MochiListRow(
                        title = if (isZh) "自动扣减匹配库存" else "Deduct from supplies",
                        trailing = { MochiSwitch(checked = deductSupply, onCheckedChange = { deductSupply = it }) },
                    )
                }
            }
        }

        // 9. Usage advisory
        val advisory = PkConstants.usageAdvisoryZh(route, ester)
        if (advisory != null) {
            item(key = "advisory") {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    MochiListCard {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                text = if (isZh) "用药提示" else "Usage & Safety Note",
                                style = MochiTheme.textStyles.footnote,
                                color = cs.primary,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = advisory,
                                style = MochiTheme.textStyles.footnote,
                                color = cs.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        // 10. Footer buttons (Save, Save as template, Delete)
        item(key = "actions") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                MochiButton(
                    onClick = ::saveDose,
                    style = MochiButtonStyle.Filled,
                ) {
                    Text(if (isZh) "保存记录" else "Save")
                }
                if (route != Route.PATCH_REMOVE) {
                    MochiButton(
                        onClick = {
                            templateNameInput = "${Formatters.esterLabel(ester, customName.takeIf { it.isNotBlank() }, data.lang)} ${rawDoseText}mg"
                            showSaveTemplateDialog = true
                        },
                        style = MochiButtonStyle.Tonal,
                    ) {
                        Text(if (isZh) "存为模板" else "Save template")
                    }
                }
                if (editingEvent != null) {
                    MochiButton(
                        onClick = {
                            store.deleteDose(editingEvent.id)
                            onShowToast(if (isZh) "已删除记录" else "Deleted")
                            onBack()
                        },
                        style = MochiButtonStyle.Tonal,
                    ) {
                        Text(if (isZh) "删除" else "Delete")
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    // Save template dialog
    MochiDialog(
        visible = showSaveTemplateDialog,
        onDismissRequest = { showSaveTemplateDialog = false },
        title = if (isZh) "保存为常用模板" else "Save as Template",
        content = {
            MochiTextField(
                value = templateNameInput,
                onValueChange = { templateNameInput = it },
                placeholder = if (isZh) "模板名称" else "Template name",
                modifier = Modifier.fillMaxWidth(),
            )
        },
        actions = persistentListOf(
            MochiDialogAction(if (isZh) "取消" else "Cancel", MochiDialogActionRole.Cancel),
            MochiDialogAction(if (isZh) "保存" else "Save", MochiDialogActionRole.Primary) {
                val name = templateNameInput.trim().ifEmpty { Formatters.esterLabel(ester, null, data.lang) }
                val doseVal = rawDoseText.toDoubleOrNull() ?: 0.0
                store.saveTemplate(
                    DoseTemplate(
                        id = UUID.randomUUID().toString(),
                        name = name,
                        route = route,
                        ester = ester,
                        doseMG = if (route == Route.PATCH_APPLY && patchModeIdx == 0) 0.0 else doseVal,
                        extras = buildCurrentExtras(),
                        customName = if (ester == Ester.CUSTOM) customName.trim().takeIf { it.isNotEmpty() } else null,
                    ),
                )
                onShowToast(if (isZh) "已保存模板「$name」" else "Saved template $name")
            },
        ),
    )
}
