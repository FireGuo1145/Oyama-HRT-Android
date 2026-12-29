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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.toImmutableList
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.rememberMochiSheetState
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.list.MochiSwipeAction
import ui.feice.mochi.list.MochiSwipeRow
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme
import uk.mahiro.hrt.data.AppLang
import uk.mahiro.hrt.data.HrtStore
import uk.mahiro.hrt.domain.Ester
import uk.mahiro.hrt.domain.ExtraKey
import uk.mahiro.hrt.domain.PkConstants
import uk.mahiro.hrt.domain.PlanItem
import uk.mahiro.hrt.domain.Route
import java.util.UUID

@Composable
fun PlanScreen(
    store: HrtStore,
    onShowToast: (String) -> Unit,
) {
    val data = store.data
    val isZh = data.lang == AppLang.ZH
    val cs = MochiTheme.colorScheme
    val plan = data.activeModeData.plan
    val routes = PkConstants.routesForMode(data.mode)

    val sheet = rememberMochiSheetState()
    var editing by remember { mutableStateOf<PlanItem?>(null) }
    var route by remember { mutableStateOf(routes.first()) }
    var ester by remember { mutableStateOf(PkConstants.drugsFor(data.mode, routes.first()).first()) }
    var doseText by remember { mutableStateOf("4") }
    var customName by remember { mutableStateOf("") }
    var freqIdx by remember { mutableIntStateOf(7) } // e7 default

    fun openEditor(item: PlanItem?) {
        editing = item
        if (item != null) {
            route = item.route
            ester = item.ester
            doseText = Formatters.trimZero(
                if (item.route == Route.PATCH_APPLY) item.extras[ExtraKey.RELEASE_RATE_UG_PER_DAY] ?: item.doseMG else item.doseMG,
            )
            customName = item.customName ?: ""
            freqIdx = PkConstants.FREQUENCIES.indexOfFirst {
                it.everyDays == item.everyDays && it.timesPerDay == item.timesPerDay
            }.coerceAtLeast(0)
        } else {
            route = routes.first()
            ester = PkConstants.drugsFor(data.mode, route).first()
            val (d, f) = PkConstants.usualDoseAndFreq(route, ester)
            doseText = Formatters.trimZero(d)
            customName = ""
            freqIdx = PkConstants.FREQUENCIES.indexOf(f).coerceAtLeast(0)
        }
        sheet.show()
    }

    MochiLazyCompactTitleScaffold(
        title = if (isZh) "用药计划" else "Medication Plan",
        navigationIcon = { MochiBackButton() },
        actions = {
            MochiBarIconButton(onClick = { openEditor(null) }) {
                MochiLucideIcon("plus", contentDescription = if (isZh) "添加计划" else "Add plan item")
            }
        },
    ) {
        if (plan.isEmpty()) {
            item(key = "empty") {
                MochiEmptyState(
                    icon = { MochiLucideIcon("calendar-clock", size = 40.dp) },
                    title = if (isZh) "尚未添加用药计划" else "No medication plan yet",
                    message = if (isZh) "添加常用给药方案后，可在概览页一键打卡并用于方案推演" else "Add your regimen for one-tap logging and What-if simulation",
                    modifier = Modifier.padding(top = 48.dp),
                )
            }
        } else {
            item(key = "plan_list") {
                MochiListSection(
                    header = if (isZh) "当前方案 (${plan.size})" else "Active regimen (${plan.size})",
                    modifier = Modifier.padding(top = 8.dp),
                ) {
                    plan.forEach { item ->
                        MochiSwipeRow(
                            actions = listOf(
                                MochiSwipeAction(
                                    label = if (isZh) "删除" else "Delete",
                                    color = cs.error,
                                    onClick = {
                                        store.deletePlanItem(item.id)
                                        onShowToast(if (isZh) "已移除计划项" else "Removed")
                                    },
                                    removesRow = true,
                                ),
                            ),
                        ) {
                            MochiListRow(
                                title = Formatters.esterLabel(item.ester, item.customName, data.lang),
                                subtitle = "${Formatters.routeLabel(item.route, data.lang)} · ${Formatters.trimZero(item.doseMG)} mg · ${Formatters.formatFreq(item, data.lang)}",
                                onClick = { openEditor(item) },
                                trailing = {
                                    MochiButton(
                                        onClick = {
                                            store.logPlanItemNow(item)
                                            onShowToast(if (isZh) "已记录一次用药" else "Dose logged")
                                        },
                                        style = MochiButtonStyle.Tonal,
                                        minHeight = 32.dp,
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                                    ) {
                                        Text(if (isZh) "记录" else "Log")
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    MochiSheet(state = sheet) {
        val availableEsters = PkConstants.drugsFor(data.mode, route)
        if (ester !in availableEsters) ester = availableEsters.first()

        MochiSheetHeader(
            title = if (editing != null) (if (isZh) "编辑计划项" else "Edit Plan Item") else (if (isZh) "添加计划项" else "Add Plan Item"),
            navigationIcon = {
                MochiBarIconButton(onClick = { sheet.hide() }) {
                    MochiLucideIcon("x", contentDescription = "Close")
                }
            },
            actions = {
                MochiBarIconButton(
                    onClick = {
                        val d = doseText.toDoubleOrNull()
                        if (d == null || d <= 0.0) {
                            onShowToast(if (isZh) "请输入有效剂量" else "Invalid dose")
                            return@MochiBarIconButton
                        }
                        val freq = PkConstants.FREQUENCIES[freqIdx]
                        val extras = if (route == Route.PATCH_APPLY) {
                            mapOf(ExtraKey.RELEASE_RATE_UG_PER_DAY to d, ExtraKey.PATCH_WEAR_H to freq.everyDays * 24.0)
                        } else emptyMap()
                        store.upsertPlanItem(
                            PlanItem(
                                id = editing?.id ?: UUID.randomUUID().toString(),
                                route = route,
                                ester = ester,
                                doseMG = if (route == Route.PATCH_APPLY) 0.0 else d,
                                extras = extras,
                                customName = if (ester == Ester.CUSTOM) customName.trim().takeIf { it.isNotEmpty() } else null,
                                everyDays = freq.everyDays,
                                timesPerDay = freq.timesPerDay,
                            ),
                        )
                        sheet.hide()
                        onShowToast(if (isZh) "已保存用药计划" else "Plan saved")
                    },
                    colors = MochiButtonDefaults.colors(MochiButtonStyle.Filled),
                ) {
                    MochiLucideIcon("check", contentDescription = "Save")
                }
            },
        )
        MochiSheetContent {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(if (isZh) "给药途径" else "Route", style = MochiTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                MochiSegmentedControl(
                    selectedIndex = routes.indexOf(route).coerceAtLeast(0),
                    onSelect = { idx ->
                        route = routes[idx]
                        val nextDrugs = PkConstants.drugsFor(data.mode, route)
                        if (ester !in nextDrugs) ester = nextDrugs.first()
                        val (d, f) = PkConstants.usualDoseAndFreq(route, ester)
                        doseText = Formatters.trimZero(d)
                        freqIdx = PkConstants.FREQUENCIES.indexOf(f).coerceAtLeast(0)
                    },
                    items = routes.map { Formatters.routeLabel(it, data.lang) }.toImmutableList(),
                    modifier = Modifier.fillMaxWidth(),
                )

                Text(if (isZh) "药物成分" else "Compound", style = MochiTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    availableEsters.forEach { e ->
                        MochiChip(
                            selected = ester == e,
                            onClick = {
                                ester = e
                                val (d, f) = PkConstants.usualDoseAndFreq(route, e)
                                doseText = Formatters.trimZero(d)
                                freqIdx = PkConstants.FREQUENCIES.indexOf(f).coerceAtLeast(0)
                            },
                            label = Formatters.esterLabel(e, null, data.lang),
                        )
                    }
                }
                if (ester == Ester.CUSTOM) {
                    MochiTextField(
                        value = customName,
                        onValueChange = { customName = it },
                        placeholder = if (isZh) "自定义药物名称" else "Custom name",
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                Text(
                    if (route == Route.PATCH_APPLY) (if (isZh) "释放速率 (µg/天)" else "Release rate (µg/day)")
                    else (if (isZh) "每次剂量 (mg)" else "Dose (mg)"),
                    style = MochiTheme.textStyles.footnote,
                    color = cs.onSurfaceVariant,
                )
                MochiTextField(
                    value = doseText,
                    onValueChange = { doseText = it },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )

                Text(if (isZh) "给药频率" else "Frequency", style = MochiTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PkConstants.FREQUENCIES.forEachIndexed { i, f ->
                        MochiChip(
                            selected = freqIdx == i,
                            onClick = { freqIdx = i },
                            label = if (isZh) f.zhLabel else f.enLabel,
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}
