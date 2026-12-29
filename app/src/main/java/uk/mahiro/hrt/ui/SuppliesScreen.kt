package uk.mahiro.hrt.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import ui.feice.mochi.basic.MochiBarIconButton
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
import uk.mahiro.hrt.domain.PkConstants
import uk.mahiro.hrt.domain.SupplyItem
import java.util.UUID
import kotlin.math.floor

@Composable
fun SuppliesScreen(
    store: HrtStore,
    onShowToast: (String) -> Unit,
) {
    val data = store.data
    val isZh = data.lang == AppLang.ZH
    val cs = MochiTheme.colorScheme
    val supplies = data.activeModeData.supplies
    val plan = data.activeModeData.plan
    val routes = PkConstants.routesForMode(data.mode)
    val unitOptions = listOf("mg", "tablets", "mL", "patches", "pumps")

    val sheet = rememberMochiSheetState()
    var editing by remember { mutableStateOf<SupplyItem?>(null) }
    var nameText by remember { mutableStateOf("") }
    var route by remember { mutableStateOf(routes.first()) }
    var ester by remember { mutableStateOf(PkConstants.drugsFor(data.mode, routes.first()).first()) }
    var remainingText by remember { mutableStateOf("28") }
    var unitIdx by remember { mutableIntStateOf(1) }
    var unitDoseText by remember { mutableStateOf("2") }

    fun openEditor(item: SupplyItem?) {
        editing = item
        if (item != null) {
            nameText = item.name
            route = item.route
            ester = item.ester
            remainingText = Formatters.trimZero(item.remaining)
            unitIdx = unitOptions.indexOf(item.unit).coerceAtLeast(0)
            unitDoseText = Formatters.trimZero(item.unitDoseMG)
        } else {
            route = routes.first()
            ester = PkConstants.drugsFor(data.mode, route).first()
            nameText = Formatters.esterLabel(ester, null, data.lang)
            remainingText = "28"
            unitIdx = 1
            unitDoseText = "2"
        }
        sheet.show()
    }

    MochiLazyCompactTitleScaffold(
        title = if (isZh) "物资库存" else "Supplies",
        navigationIcon = { MochiBackButton() },
        actions = {
            MochiBarIconButton(onClick = { openEditor(null) }) {
                MochiLucideIcon("plus", contentDescription = if (isZh) "添加库存" else "Add supply")
            }
        },
    ) {
        if (supplies.isEmpty()) {
            item(key = "empty") {
                MochiEmptyState(
                    icon = { MochiLucideIcon("package", size = 40.dp) },
                    title = if (isZh) "暂无库存记录" else "No supplies tracked",
                    message = if (isZh) "添加药物库存后，每次记录用药会自动扣减并在余量不足时提醒" else "Track stock levels with automatic deduction on dose logging",
                    modifier = Modifier.padding(top = 48.dp),
                )
            }
        } else {
            item(key = "list") {
                MochiListSection(
                    header = if (isZh) "当前库存 (${supplies.size})" else "Stock (${supplies.size})",
                    modifier = Modifier.padding(top = 8.dp),
                ) {
                    supplies.forEach { sup ->
                        val matchingPlan = plan.firstOrNull { it.route == sup.route && it.ester == sup.ester }
                        val daysLeft = if (matchingPlan != null) {
                            val mgPerDay = matchingPlan.doseMG * matchingPlan.timesPerDay / matchingPlan.everyDays.coerceAtLeast(1.0)
                            val unitsPerDay = if (sup.unit == "mg") mgPerDay else mgPerDay / sup.unitDoseMG.coerceAtLeast(0.01)
                            if (unitsPerDay > 0.0) floor(sup.remaining / unitsPerDay).toInt() else null
                        } else null
                        val sub = buildString {
                            append(Formatters.routeLabel(sup.route, data.lang))
                            if (daysLeft != null) {
                                append(if (isZh) " · 预计可用约 $daysLeft 天" else " · ~$daysLeft days left")
                            }
                        }

                        MochiSwipeRow(
                            actions = listOf(
                                MochiSwipeAction(
                                    label = if (isZh) "删除" else "Delete",
                                    color = cs.error,
                                    onClick = {
                                        store.deleteSupply(sup.id)
                                        onShowToast(if (isZh) "已删除库存" else "Supply deleted")
                                    },
                                    removesRow = true,
                                ),
                            ),
                        ) {
                            MochiListRow(
                                title = sup.name,
                                subtitle = sub,
                                value = "${Formatters.trimZero(sup.remaining)} ${sup.unit}",
                                chevron = true,
                                onClick = { openEditor(sup) },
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
            title = if (editing != null) (if (isZh) "编辑库存" else "Edit Supply") else (if (isZh) "添加库存" else "Add Supply"),
            navigationIcon = {
                MochiBarIconButton(onClick = { sheet.hide() }) {
                    MochiLucideIcon("x", contentDescription = "Close")
                }
            },
            actions = {
                MochiBarIconButton(
                    onClick = {
                        val rem = remainingText.toDoubleOrNull()
                        if (rem == null || rem < 0.0) {
                            onShowToast(if (isZh) "请输入有效余量" else "Invalid remaining amount")
                            return@MochiBarIconButton
                        }
                        val uDose = unitDoseText.toDoubleOrNull()?.takeIf { it > 0.0 } ?: 1.0
                        val finalName = nameText.trim().ifEmpty { Formatters.esterLabel(ester, null, data.lang) }
                        store.upsertSupply(
                            SupplyItem(
                                id = editing?.id ?: UUID.randomUUID().toString(),
                                name = finalName,
                                route = route,
                                ester = ester,
                                remaining = rem,
                                unit = unitOptions[unitIdx],
                                unitDoseMG = uDose,
                            ),
                        )
                        sheet.hide()
                        onShowToast(if (isZh) "已保存库存" else "Supply saved")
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
                Text(if (isZh) "名称" else "Name", style = MochiTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                MochiTextField(value = nameText, onValueChange = { nameText = it }, modifier = Modifier.fillMaxWidth())

                Text(if (isZh) "关联给药途径" else "Route", style = MochiTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                MochiSegmentedControl(
                    selectedIndex = routes.indexOf(route).coerceAtLeast(0),
                    onSelect = { idx ->
                        route = routes[idx]
                        val next = PkConstants.drugsFor(data.mode, route)
                        if (ester !in next) ester = next.first()
                    },
                    items = routes.map { Formatters.routeLabel(it, data.lang) }.toImmutableList(),
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    availableEsters.forEach { e ->
                        MochiChip(
                            selected = ester == e,
                            onClick = {
                                ester = e
                                if (editing == null) nameText = Formatters.esterLabel(e, null, data.lang)
                            },
                            label = Formatters.esterLabel(e, null, data.lang),
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(if (isZh) "剩余数量" else "Remaining", style = MochiTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                        Spacer(Modifier.height(4.dp))
                        MochiTextField(
                            value = remainingText,
                            onValueChange = { remainingText = it },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (unitOptions[unitIdx] != "mg") {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(if (isZh) "每单位含 mg" else "mg per unit", style = MochiTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                            Spacer(Modifier.height(4.dp))
                            MochiTextField(
                                value = unitDoseText,
                                onValueChange = { unitDoseText = it },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }

                Text(if (isZh) "单位" else "Unit", style = MochiTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                MochiSegmentedControl(
                    selectedIndex = unitIdx,
                    onSelect = { unitIdx = it },
                    items = persistentListOf("mg", "片/粒", "mL", "贴", "泵"),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}
