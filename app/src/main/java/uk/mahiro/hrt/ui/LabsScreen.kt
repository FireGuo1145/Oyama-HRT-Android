package uk.mahiro.hrt.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiEmptyState
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.rememberMochiSheetState
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.list.MochiSwipeAction
import ui.feice.mochi.list.MochiSwipeRow
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme
import uk.mahiro.hrt.data.AppLang
import uk.mahiro.hrt.data.HrtStore
import uk.mahiro.hrt.domain.HRTMode
import uk.mahiro.hrt.domain.LabAssay
import uk.mahiro.hrt.domain.LabResult
import uk.mahiro.hrt.domain.PkConstants
import uk.mahiro.hrt.domain.PkEngine
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

@Composable
fun LabsScreen(
    store: HrtStore,
    onOpenCalibration: () -> Unit,
    onShowToast: (String) -> Unit,
) {
    val data = store.data
    val sim = store.simulation
    val cal = store.calibration
    val isZh = data.lang == AppLang.ZH
    val cs = MochiTheme.colorScheme
    val isT = data.mode == HRTMode.TRANSMASC
    val labs = data.activeModeData.labResults
    val events = data.activeModeData.events
    val clipboard = LocalClipboardManager.current

    val addSheet = rememberMochiSheetState()
    var editingLab by remember { mutableStateOf<LabResult?>(null) }
    var showClearDialog by remember { mutableStateOf(false) }

    // Editor state
    var valText by remember { mutableStateOf("") }
    var unitIdx by remember { mutableIntStateOf(0) }
    var assayIdx by remember { mutableIntStateOf(0) }
    var dateText by remember { mutableStateOf("") }

    fun openEditor(lab: LabResult?) {
        editingLab = lab
        valText = lab?.concValue?.let { Formatters.trimZero(it) } ?: ""
        unitIdx = if (lab != null) {
            if (lab.unit.equals("pmol/l", true) || lab.unit.equals("nmol/l", true)) 1 else 0
        } else {
            if ((isT && data.useNmolForT) || (!isT && data.usePmolForE2)) 1 else 0
        }
        assayIdx = when (lab?.assay) {
            LabAssay.LCMS -> 1
            LabAssay.IMMUNO -> 2
            LabAssay.CHEMI -> 3
            null -> 0
        }
        val ms = if (lab != null) (lab.timeH * 3600_000.0).toLong() else System.currentTimeMillis()
        dateText = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(ms))
        addSheet.show()
    }

    MochiLazyCompactTitleScaffold(
        title = if (isZh) "检查记录" else "Lab Results",
        actions = {
            MochiBarIconButton(onClick = { openEditor(null) }) {
                MochiLucideIcon("plus", contentDescription = if (isZh) "添加检查" else "Add lab")
            }
        },
    ) {
        // 1. Calibration settings summary card
        item(key = "cal_card") {
            val errPart = cal.fitErrPct?.let { " ±${String.format(Locale.US, "%.0f", it)}%" } ?: ""
            MochiListSection(
                header = if (isZh) "模型校准" else "Calibration",
                modifier = Modifier.padding(top = 8.dp),
            ) {
                MochiListRow(
                    title = if (isZh) "校准设置" else "Calibration settings",
                    subtitle = "${Formatters.calibrationMethodLabel(cal.method, data.lang)} · ×${String.format(Locale.US, "%.2f", cal.scale)}$errPart",
                    value = if (isZh) "${cal.n} 组" else "${cal.n}",
                    chevron = true,
                    onClick = onOpenCalibration,
                )
            }
        }

        // 2. Lab results list
        if (labs.isEmpty()) {
            item(key = "empty_labs") {
                MochiEmptyState(
                    icon = { MochiLucideIcon("flask-conical", size = 40.dp) },
                    title = if (isZh) "暂无血检记录" else "No lab results yet",
                    message = if (isZh) "录入抽血化验单后可自动校准个人模型" else "Log blood tests to calibrate your personal PK curve",
                    modifier = Modifier.padding(top = 36.dp),
                )
            }
        } else {
            item(key = "labs_list") {
                MochiListSection(
                    header = if (isZh) "历史血检 (${labs.size})" else "History (${labs.size})",
                    modifier = Modifier.padding(top = 12.dp),
                ) {
                    labs.forEach { lab ->
                        val obsCanon = if (PkConstants.isTLabUnit(lab.unit)) {
                            PkConstants.toCanonicalTNgDl(lab.concValue, lab.unit)
                        } else {
                            PkConstants.toCanonicalE2PgMl(lab.concValue, lab.unit)
                        }
                        val rawModel = if (PkConstants.isTLabUnit(lab.unit)) {
                            PkEngine.tAt(sim, lab.timeH)
                        } else {
                            PkEngine.e2At(sim, lab.timeH)
                        }
                        val prevDose = events.filter { it.timeH <= lab.timeH }.maxByOrNull { it.timeH }
                        val daysAfter = prevDose?.let { (lab.timeH - it.timeH) / 24.0 }
                        val diffPct = if (rawModel > 1.0) ((obsCanon - rawModel) / rawModel) * 100.0 else null
                        val subtitleParts = buildList {
                            add(Formatters.formatShortDate(lab.timeH, data.lang))
                            if (daysAfter != null && daysAfter >= 0.0) {
                                add(if (isZh) "用药后 ${String.format(Locale.US, "%.1f", daysAfter)} 天" else "${String.format(Locale.US, "%.1f", daysAfter)} d after dose")
                            }
                            if (rawModel > 0.5) {
                                val diffStr = diffPct?.let {
                                    val dir = if (it >= 0) (if (isZh) "高" else "above") else (if (isZh) "低" else "below")
                                    " (${String.format(Locale.US, "%.0f", abs(it))}% $dir)"
                                } ?: ""
                                add(if (isZh) "原始估算 ${String.format(Locale.US, "%.0f", rawModel)}$diffStr" else "Raw ${String.format(Locale.US, "%.0f", rawModel)}$diffStr")
                            }
                        }

                        MochiSwipeRow(
                            actions = listOf(
                                MochiSwipeAction(
                                    label = if (isZh) "删除" else "Delete",
                                    color = cs.error,
                                    onClick = {
                                        store.deleteLab(lab.id)
                                        onShowToast(if (isZh) "已删除检查记录" else "Lab deleted")
                                    },
                                    removesRow = true,
                                ),
                            ),
                        ) {
                            MochiListRow(
                                title = "${Formatters.trimZero(lab.concValue)} ${lab.unit}",
                                subtitle = subtitleParts.joinToString(" · "),
                                value = Formatters.formatTimeHm(lab.timeH),
                                chevron = true,
                                onClick = { openEditor(lab) },
                            )
                        }
                    }
                }
            }

            // Copy as table / Clear all row
            item(key = "lab_actions") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    MochiButton(
                        onClick = {
                            val header = if (isZh) "| 日期 | 数值 | 单位 | 检测方法 |\n| --- | --- | --- | --- |" else "| Date | Value | Unit | Assay |\n| --- | --- | --- | --- |"
                            val rows = labs.joinToString("\n") { l ->
                                "| ${Formatters.formatDateTime(l.timeH, data.lang)} | ${Formatters.trimZero(l.concValue)} | ${l.unit} | ${Formatters.assayLabel(l.assay, data.lang)} |"
                            }
                            clipboard.setText(AnnotatedString("$header\n$rows"))
                            onShowToast(if (isZh) "已复制检查表格到剪贴板" else "Copied lab table")
                        },
                        style = MochiButtonStyle.Tonal,
                    ) {
                        Text(if (isZh) "复制为表格" else "Copy as table")
                    }
                    MochiButton(
                        onClick = { showClearDialog = true },
                        style = MochiButtonStyle.Tonal,
                    ) {
                        Text(if (isZh) "清空全部" else "Delete all")
                    }
                }
            }
        }

        // 3. Model vs Lab Scatter Plot Card
        item(key = "scatter") {
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(
                    text = if (isZh) "模型与实测对比" else "Model vs lab",
                    style = MochiTheme.textStyles.titleMedium,
                    color = cs.onSurface,
                )
                Spacer(Modifier.height(8.dp))
                MochiListCard {
                    Box(modifier = Modifier.padding(14.dp)) {
                        ModelVsLabScatterChart(
                            points = cal.points,
                            calibration = cal,
                            data = data,
                        )
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    // Add/Edit Lab Sheet
    MochiSheet(state = addSheet) {
        MochiSheetHeader(
            title = if (editingLab != null) (if (isZh) "编辑检查记录" else "Edit Lab") else (if (isZh) "添加检查记录" else "Add Lab Result"),
            navigationIcon = {
                MochiBarIconButton(onClick = { addSheet.hide() }) {
                    MochiLucideIcon("x", contentDescription = if (isZh) "关闭" else "Close")
                }
            },
            actions = {
                MochiBarIconButton(
                    onClick = {
                        val v = valText.toDoubleOrNull()
                        if (v == null || v <= 0.0) {
                            onShowToast(if (isZh) "请输入有效数值" else "Enter a valid number")
                            return@MochiBarIconButton
                        }
                        val ms = runCatching {
                            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).parse(dateText.trim())?.time
                        }.getOrNull() ?: System.currentTimeMillis()
                        val unitStr = if (isT) {
                            if (unitIdx == 1) "nmol/l" else "ng/dl"
                        } else {
                            if (unitIdx == 1) "pmol/l" else "pg/ml"
                        }
                        val assay = when (assayIdx) {
                            1 -> LabAssay.LCMS
                            2 -> LabAssay.IMMUNO
                            3 -> LabAssay.CHEMI
                            else -> null
                        }
                        store.upsertLab(
                            LabResult(
                                id = editingLab?.id ?: UUID.randomUUID().toString(),
                                timeH = ms / 3600_000.0,
                                concValue = v,
                                unit = unitStr,
                                assay = assay,
                            ),
                        )
                        addSheet.hide()
                        onShowToast(if (isZh) "已保存检查记录" else "Lab saved")
                    },
                    colors = MochiButtonDefaults.colors(MochiButtonStyle.Filled),
                ) {
                    MochiLucideIcon("check", contentDescription = if (isZh) "保存" else "Save")
                }
            },
        )
        MochiSheetContent {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = if (isZh) "实测数值" else "Measured value",
                    style = MochiTheme.textStyles.footnote,
                    color = cs.onSurfaceVariant,
                )
                MochiTextField(
                    value = valText,
                    onValueChange = { valText = it },
                    placeholder = if (isT) "550" else "150",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                MochiSegmentedControl(
                    selectedIndex = unitIdx,
                    onSelect = { unitIdx = it },
                    items = if (isT) persistentListOf("ng/dL", "nmol/L") else persistentListOf("pg/mL", "pmol/L"),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = if (isZh) "抽血时间 (yyyy-MM-dd HH:mm)" else "Sample time",
                    style = MochiTheme.textStyles.footnote,
                    color = cs.onSurfaceVariant,
                )
                MochiTextField(
                    value = dateText,
                    onValueChange = { dateText = it },
                    placeholder = "2026-10-15 09:00",
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = if (isZh) "检测方法（可选）" else "Assay method (optional)",
                    style = MochiTheme.textStyles.footnote,
                    color = cs.onSurfaceVariant,
                )
                MochiSegmentedControl(
                    selectedIndex = assayIdx,
                    onSelect = { assayIdx = it },
                    items = if (isZh) persistentListOf("未指定", "LC-MS", "免疫", "化学发光") else persistentListOf("None", "LC-MS", "Immuno", "Chemi"),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    // Confirm clear all labs
    MochiDialog(
        visible = showClearDialog,
        onDismissRequest = { showClearDialog = false },
        title = if (isZh) "清空全部检查记录？" else "Delete all lab results?",
        message = if (isZh) "此操作不可恢复，建议先在设置中导出 JSON 备份。" else "This cannot be undone. Consider exporting a JSON backup first.",
        actions = persistentListOf(
            MochiDialogAction(if (isZh) "取消" else "Cancel", MochiDialogActionRole.Cancel),
            MochiDialogAction(if (isZh) "清空" else "Delete", MochiDialogActionRole.Destructive) {
                store.clearAllLabs()
                onShowToast(if (isZh) "已清空检查记录" else "Cleared all labs")
            },
        ),
    )
}
