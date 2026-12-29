package uk.mahiro.hrt.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSegmentedDefaults
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.rememberMochiSheetState
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme
import uk.mahiro.hrt.data.AppGlassMode
import uk.mahiro.hrt.data.AppLang
import uk.mahiro.hrt.data.AppMochiLook
import uk.mahiro.hrt.data.AppThemeMode
import uk.mahiro.hrt.data.HrtStore
import uk.mahiro.hrt.domain.HRTMode
import uk.mahiro.hrt.domain.TargetRange

@Composable
fun SettingsScreen(
    store: HrtStore,
    onOpenPlan: () -> Unit,
    onOpenSupplies: () -> Unit,
    onOpenWhatIf: () -> Unit,
    onOpenCalibration: () -> Unit,
    onOpenPkParams: () -> Unit,
    onOpenImportExport: () -> Unit,
    onOpenBackupSync: () -> Unit,
    onOpenYearReview: () -> Unit,
    onOpenPicture: () -> Unit,
    onShowToast: (String) -> Unit,
) {
    val data = store.data
    val isZh = data.lang == AppLang.ZH
    val cs = MochiTheme.colorScheme
    val isT = data.mode == HRTMode.TRANSMASC
    val targetRange = if (isT) data.targetRanges.transmasc else data.targetRanges.transfem

    // Sheets for Weight/Age & Target Range
    val bodySheet = rememberMochiSheetState()
    var weightInput by remember { mutableStateOf(Formatters.trimZero(data.weightKg)) }
    var birthYearInput by remember { mutableStateOf(data.birthYear?.toString() ?: "") }

    val targetSheet = rememberMochiSheetState()
    var targetEnabled by remember { mutableStateOf(targetRange.enabled) }
    var targetMinInput by remember { mutableStateOf(Formatters.trimZero(targetRange.min)) }
    var targetMaxInput by remember { mutableStateOf(Formatters.trimZero(targetRange.max)) }

    var showDisclaimer by remember { mutableStateOf(false) }

    MochiLazyCompactTitleScaffold(
        title = if (isZh) "设置" else "Settings",
    ) {
        // 1. General & Profile (No Login / Pure Local)
        item(key = "general") {
            MochiListSection(
                header = if (isZh) "通用与个人参数" else "General & Profile",
                footer = if (isZh) "纯本地离线运行，无需登录，所有数据仅保存在本机。" else "100% local & offline. No account required.",
                modifier = Modifier.padding(top = 8.dp),
            ) {
                MochiListRow(
                    title = if (isZh) "HRT 模式" else "HRT Mode",
                    trailing = {
                        MochiSegmentedControl(
                            selectedIndex = if (isT) 1 else 0,
                            onSelect = { store.setMode(if (it == 1) HRTMode.TRANSMASC else HRTMode.TRANSFEM) },
                            items = if (isZh) persistentListOf("女性化", "男性化") else persistentListOf("Transfem", "Transmasc"),
                            behavior = MochiSegmentedDefaults.behavior(height = 30.dp, segmentPadding = 10.dp),
                        )
                    },
                )
                MochiListRow(
                    title = if (isZh) "体重与出生年份" else "Weight & Birth year",
                    value = "${Formatters.trimZero(data.weightKg)} kg" + (data.birthYear?.let { " · $it" } ?: ""),
                    leading = { MochiLucideIcon("scale") },
                    chevron = true,
                    onClick = {
                        weightInput = Formatters.trimZero(data.weightKg)
                        birthYearInput = data.birthYear?.toString() ?: ""
                        bodySheet.show()
                    },
                )
                MochiListRow(
                    title = if (isZh) "目标范围" else "Target range",
                    value = if (targetRange.enabled) "${Formatters.trimZero(targetRange.min)}–${Formatters.trimZero(targetRange.max)}" else (if (isZh) "已关闭" else "Off"),
                    leading = { MochiLucideIcon("target") },
                    chevron = true,
                    onClick = {
                        targetEnabled = targetRange.enabled
                        targetMinInput = Formatters.trimZero(targetRange.min)
                        targetMaxInput = Formatters.trimZero(targetRange.max)
                        targetSheet.show()
                    },
                )
                MochiListRow(
                    title = if (isZh) "浓度单位" else "Concentration unit",
                    trailing = {
                        MochiSegmentedControl(
                            selectedIndex = if (isT) (if (data.useNmolForT) 1 else 0) else (if (data.usePmolForE2) 1 else 0),
                            onSelect = { idx ->
                                if (isT) store.setUseNmolForT(idx == 1) else store.setUsePmolForE2(idx == 1)
                            },
                            items = if (isT) persistentListOf("ng/dL", "nmol/L") else persistentListOf("pg/mL", "pmol/L"),
                            behavior = MochiSegmentedDefaults.behavior(height = 30.dp, segmentPadding = 10.dp),
                        )
                    },
                )
                MochiListRow(
                    title = if (isZh) "界面语言" else "Language",
                    trailing = {
                        MochiSegmentedControl(
                            selectedIndex = if (data.lang == AppLang.EN) 1 else 0,
                            onSelect = { store.setLang(if (it == 1) AppLang.EN else AppLang.ZH) },
                            items = persistentListOf("中文", "EN"),
                            behavior = MochiSegmentedDefaults.behavior(height = 30.dp, segmentPadding = 10.dp),
                        )
                    },
                )
            }
        }

        // 2. Tools & PK Model
        item(key = "tools_model") {
            MochiListSection(
                header = if (isZh) "工具与药代动力学模型" else "Tools & PK Model",
                modifier = Modifier.padding(top = 16.dp),
            ) {
                MochiListRow(
                    title = if (isZh) "用药计划" else "Medication plan",
                    value = "${data.activeModeData.plan.size}",
                    leading = { MochiLucideIcon("calendar-clock") },
                    chevron = true,
                    onClick = onOpenPlan,
                )
                MochiListRow(
                    title = if (isZh) "物资库存" else "Supplies",
                    value = "${data.activeModeData.supplies.size}",
                    leading = { MochiLucideIcon("package") },
                    chevron = true,
                    onClick = onOpenSupplies,
                )
                MochiListRow(
                    title = if (isZh) "方案推演 (What-if)" else "What-if planner",
                    leading = { MochiLucideIcon("chart-spline") },
                    chevron = true,
                    onClick = onOpenWhatIf,
                )
                MochiListRow(
                    title = if (isZh) "校准设置" else "Calibration",
                    value = Formatters.calibrationMethodLabel(data.calibrationMethod, data.lang),
                    leading = { MochiLucideIcon("sliders-horizontal") },
                    chevron = true,
                    onClick = onOpenCalibration,
                )
                MochiListRow(
                    title = if (isZh) "自定义 PK 参数" else "Custom PK parameters",
                    leading = { MochiLucideIcon("cpu") },
                    chevron = true,
                    onClick = onOpenPkParams,
                )
                MochiListRow(
                    title = if (isZh) "在曲线显示此刻之后的预测" else "Show ahead forecast on chart",
                    subtitle = if (isZh) "根据用药计划在当前时间右侧绘制虚线预测" else "Draw dashed future curve from your medication plan",
                    trailing = {
                        MochiSwitch(
                            checked = data.showPrediction,
                            onCheckedChange = { store.setShowPrediction(it) },
                        )
                    },
                )
                if (!isT) {
                    MochiListRow(
                        title = if (isZh) "比卡鲁胺浓度模型" else "Bicalutamide PK model",
                        subtitle = if (isZh) "实验性单室模型（默认关闭）" else "Optional PK submodel",
                        trailing = {
                            MochiSwitch(
                                checked = data.bicaModelEnabled,
                                onCheckedChange = { store.setBicaModelEnabled(it) },
                            )
                        },
                    )
                }
            }
        }

        // 3. Data Import / Export & Year Review
        item(key = "data_backup") {
            MochiListSection(
                header = if (isZh) "数据与回顾" else "Data & Review",
                modifier = Modifier.padding(top = 16.dp),
            ) {
                MochiListRow(
                    title = if (isZh) "自动备份与多端同步" else "Auto Backup & Sync",
                    subtitle = if (isZh) {
                        val c = data.pendingConflicts.size
                        if (c > 0) "有 $c 项同步冲突待解决 · WebDAV / SFTP / FTP" else "WebDAV / SFTP / FTP 多目标双向同步"
                    } else {
                        val c = data.pendingConflicts.size
                        if (c > 0) "$c conflicts pending · WebDAV / SFTP / FTP" else "Multi-target WebDAV / SFTP / FTP sync"
                    },
                    value = if (data.pendingConflicts.isNotEmpty()) "${data.pendingConflicts.size}!" else "${data.backupTargets.size}",
                    leading = { MochiLucideIcon("cloud-upload") },
                    chevron = true,
                    onClick = onOpenBackupSync,
                )
                MochiListRow(
                    title = if (isZh) "导入 / 导出数据" else "Import & Export Data",
                    subtitle = if (isZh) "支持 Oyama HRT 完整 JSON 备份与 CSV 导出" else "JSON backup (compatible with web) & CSV export",
                    leading = { MochiLucideIcon("arrow-down-up") },
                    chevron = true,
                    onClick = onOpenImportExport,
                )
                MochiListRow(
                    title = if (isZh) "保存概览为图片" else "Save overview as picture",
                    leading = { MochiLucideIcon("image") },
                    chevron = true,
                    onClick = onOpenPicture,
                )
                MochiListRow(
                    title = if (isZh) "年度回顾" else "Year in review",
                    leading = { MochiLucideIcon("sparkles") },
                    chevron = true,
                    onClick = onOpenYearReview,
                )
            }
        }

        // 4. Appearance (Mochi Compose theme & look)
        item(key = "appearance") {
            MochiListSection(
                header = if (isZh) "外观与界面" else "Appearance",
                modifier = Modifier.padding(top = 16.dp),
            ) {
                MochiListRow(
                    title = if (isZh) "深色模式" else "Color mode",
                    trailing = {
                        MochiSegmentedControl(
                            selectedIndex = data.themeMode.ordinal,
                            onSelect = { store.setThemeMode(AppThemeMode.entries[it]) },
                            items = if (isZh) persistentListOf("自动", "浅色", "深色") else persistentListOf("Auto", "Light", "Dark"),
                            behavior = MochiSegmentedDefaults.behavior(height = 30.dp, segmentPadding = 8.dp),
                        )
                    },
                )
                MochiListRow(
                    title = if (isZh) "组件外观" else "Mochi look",
                    trailing = {
                        MochiSegmentedControl(
                            selectedIndex = data.mochiLook.ordinal,
                            onSelect = { store.setMochiLook(AppMochiLook.entries[it]) },
                            items = persistentListOf("Mochi", "iOS", "M3"),
                            behavior = MochiSegmentedDefaults.behavior(height = 30.dp, segmentPadding = 8.dp),
                        )
                    },
                )
                MochiListRow(
                    title = if (isZh) "玻璃材质" else "Glass material",
                    subtitle = if (isZh) "默认开启流畅优化版液态玻璃" else "Optimized liquid glass enabled by default",
                    trailing = {
                        MochiSegmentedControl(
                            selectedIndex = data.glassMode.ordinal,
                            onSelect = { store.setGlassMode(AppGlassMode.entries[it]) },
                            items = if (isZh) persistentListOf("液态", "毛玻璃", "关闭") else persistentListOf("Liquid", "Frosted", "Off"),
                            behavior = MochiSegmentedDefaults.behavior(height = 30.dp, segmentPadding = 8.dp),
                        )
                    },
                )
            }
        }

        // 5. About & Disclaimer
        item(key = "about") {
            MochiListSection(
                header = if (isZh) "关于" else "About",
                modifier = Modifier.padding(top = 16.dp, bottom = 28.dp),
            ) {
                MochiListRow(
                    title = if (isZh) "医疗免责声明与模型致谢" else "Medical Disclaimer & Credits",
                    leading = { MochiLucideIcon("info") },
                    chevron = true,
                    onClick = { showDisclaimer = true },
                )
                MochiListRow(
                    title = if (isZh) "版本" else "Version",
                    value = "1.0.0 Local",
                )
            }
        }
    }

    // Body weight & birth year sheet
    MochiSheet(state = bodySheet) {
        MochiSheetHeader(
            title = if (isZh) "体重与出生年份" else "Weight & Birth Year",
            navigationIcon = {
                MochiBarIconButton(onClick = { bodySheet.hide() }) {
                    MochiLucideIcon("x", contentDescription = "Close")
                }
            },
            actions = {
                MochiBarIconButton(
                    onClick = {
                        val w = weightInput.toDoubleOrNull()
                        if (w == null || w < 20.0 || w > 400.0) {
                            onShowToast(if (isZh) "体重需在 20–400 kg 之间" else "Weight must be 20–400 kg")
                            return@MochiBarIconButton
                        }
                        val y = birthYearInput.trim().takeIf { it.isNotEmpty() }?.toIntOrNull()
                        store.setWeight(w)
                        store.setBirthYear(y)
                        bodySheet.hide()
                        onShowToast(if (isZh) "已更新个人参数" else "Profile updated")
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
                Text(if (isZh) "体重 (kg)" else "Body weight (kg)", style = MochiTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                MochiTextField(
                    value = weightInput,
                    onValueChange = { weightInput = it },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(if (isZh) "出生年份（可选，留空按成人默认值计算）" else "Birth year (optional)", style = MochiTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                MochiTextField(
                    value = birthYearInput,
                    onValueChange = { birthYearInput = it },
                    placeholder = "2000",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    // Target Range sheet
    MochiSheet(state = targetSheet) {
        MochiSheetHeader(
            title = if (isZh) "目标浓度范围" else "Target Range",
            navigationIcon = {
                MochiBarIconButton(onClick = { targetSheet.hide() }) {
                    MochiLucideIcon("x", contentDescription = "Close")
                }
            },
            actions = {
                MochiBarIconButton(
                    onClick = {
                        val mn = targetMinInput.toDoubleOrNull() ?: targetRange.min
                        val mx = targetMaxInput.toDoubleOrNull() ?: targetRange.max
                        if (mx <= mn) {
                            onShowToast(if (isZh) "上限需大于下限" else "Max must exceed min")
                            return@MochiBarIconButton
                        }
                        store.setTargetRange(TargetRange(targetEnabled, mn, mx))
                        targetSheet.hide()
                        onShowToast(if (isZh) "已更新目标范围" else "Target range updated")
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
                MochiListSection {
                    MochiListRow(
                        title = if (isZh) "在概览与图表中显示目标范围" else "Show target range",
                        trailing = { MochiSwitch(checked = targetEnabled, onCheckedChange = { targetEnabled = it }) },
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    MochiTextField(
                        value = targetMinInput,
                        onValueChange = { targetMinInput = it },
                        placeholder = if (isZh) "下限" else "Min",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                    MochiTextField(
                        value = targetMaxInput,
                        onValueChange = { targetMaxInput = it },
                        placeholder = if (isZh) "上限" else "Max",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                    )
                }
                Text(
                    text = if (isZh) "单位为标准基准单位（E2: pg/mL，T: ng/dL）。" else "Stored in canonical units (E2: pg/mL, T: ng/dL).",
                    style = MochiTheme.textStyles.footnote,
                    color = cs.onSurfaceVariant,
                )
            }
        }
    }

    // Medical disclaimer & credits dialog
    MochiDialog(
        visible = showDisclaimer,
        onDismissRequest = { showDisclaimer = false },
        title = if (isZh) "免责声明与致谢" else "Disclaimer & Credits",
        message = if (isZh) {
            "本应用基于药代动力学数学模型提供估算，仅供参考，不构成任何医疗建议，亦不可替代血液化验与临床医生诊断。请勿仅凭本应用自行开始、停止或调整任何药物。\n\n模型与设计致谢：Oyama's HRT Tracker（SmirnovaOyama）及原始三室模型作者 @LaoZhong-Mihari（HRT-Recorder-PKcomponent-Test）。UI 基于 mochi-compose 构建。"
        } else {
            "Not medical advice. Estimates come from a pharmacokinetic model and are no substitute for blood tests or a clinician.\n\nBased on Oyama's HRT Tracker (SmirnovaOyama) and the original PK model by @LaoZhong-Mihari (HRT-Recorder-PKcomponent-Test). Built with mochi-compose."
        },
        actions = persistentListOf(
            MochiDialogAction(if (isZh) "我知道了" else "OK", MochiDialogActionRole.Primary),
        ),
    )
}
