package uk.mahiro.hrt.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.Text
import ui.feice.mochi.icons.MochiLucideIcon
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiLazyCompactTitleScaffold
import ui.feice.mochi.theme.MochiTheme
import uk.mahiro.hrt.data.AppLang
import uk.mahiro.hrt.data.BackupCodec
import uk.mahiro.hrt.data.HrtStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ImportExportScreen(
    store: HrtStore,
    onShowToast: (String) -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val data = store.data
    val isZh = data.lang == AppLang.ZH
    val cs = MochiTheme.colorScheme

    var pastedJson by remember { mutableStateOf("") }
    var preview by remember { mutableStateOf<BackupCodec.ImportPreview?>(null) }
    var showClearDialog by remember { mutableStateOf(false) }

    val exportJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(store.exportBackupJson().toByteArray(Charsets.UTF_8))
                }
            }.onSuccess {
                onShowToast(if (isZh) "已导出 JSON 完整备份" else "Exported JSON backup")
            }.onFailure {
                onShowToast(if (isZh) "导出失败：${it.message}" else "Export failed")
            }
        }
    }

    val exportCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(store.exportCsv().toByteArray(Charsets.UTF_8))
                }
            }.onSuccess {
                onShowToast(if (isZh) "已导出 CSV 表格" else "Exported CSV")
            }.onFailure {
                onShowToast(if (isZh) "导出失败：${it.message}" else "Export failed")
            }
        }
    }

    val importJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            }.onSuccess { text ->
                val p = BackupCodec.parseImportJson(text)
                preview = p
                if (!p.ok) {
                    onShowToast(p.error ?: (if (isZh) "无法解析该文件" else "Invalid backup file"))
                }
            }.onFailure {
                onShowToast(if (isZh) "读取文件失败：${it.message}" else "Failed to read file")
            }
        }
    }

    val dateStamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())

    MochiLazyCompactTitleScaffold(
        title = if (isZh) "数据导入与导出" else "Import & Export",
        navigationIcon = { MochiBackButton() },
    ) {
        // 1. Export section
        item(key = "export") {
            MochiListSection(
                header = if (isZh) "导出备份" else "Export Backup",
                footer = if (isZh) "完整 JSON 备份格式与网页版 Oyama's HRT Tracker 兼容，包含双模式用药、血检、计划、库存与自定义 PK 参数。" else "Complete JSON backup is compatible with Oyama's HRT Tracker web/desktop.",
                modifier = Modifier.padding(top = 8.dp),
            ) {
                MochiListRow(
                    title = if (isZh) "导出完整备份文件 (.json)" else "Export complete backup (.json)",
                    leading = { MochiLucideIcon("download") },
                    chevron = true,
                    onClick = { exportJsonLauncher.launch("oyama-hrt-backup-$dateStamp.json") },
                )
                MochiListRow(
                    title = if (isZh) "复制完整备份 JSON" else "Copy backup JSON",
                    leading = { MochiLucideIcon("copy") },
                    onClick = {
                        clipboard.setText(AnnotatedString(store.exportBackupJson()))
                        onShowToast(if (isZh) "已复制完整 JSON 备份" else "Copied JSON backup")
                    },
                )
                MochiListRow(
                    title = if (isZh) "导出当前模式表格 (.csv)" else "Export CSV spreadsheet (.csv)",
                    leading = { MochiLucideIcon("file-spreadsheet") },
                    chevron = true,
                    onClick = { exportCsvLauncher.launch("oyama-hrt-$dateStamp.csv") },
                )
            }
        }

        // 2. Import from file
        item(key = "import_file") {
            MochiListSection(
                header = if (isZh) "从文件导入" else "Import from File",
                footer = if (isZh) "支持 Oyama HRT 完整备份 JSON 及旧版平铺 JSON。选择文件后可先预览再决定合并或覆盖。" else "Supports complete v1 backups and legacy flat JSON. Preview before merging or replacing.",
                modifier = Modifier.padding(top = 16.dp),
            ) {
                MochiListRow(
                    title = if (isZh) "选择 JSON 备份文件" else "Choose JSON backup file",
                    leading = { MochiLucideIcon("upload") },
                    chevron = true,
                    onClick = { importJsonLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                )
            }
        }

        // 3. Paste JSON directly
        item(key = "import_paste") {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = if (isZh) "或粘贴 JSON 文本" else "Or paste JSON text",
                    style = MochiTheme.textStyles.footnote,
                    color = cs.onSurfaceVariant,
                )
                MochiTextField(
                    value = pastedJson,
                    onValueChange = { pastedJson = it },
                    placeholder = "{\"format\": \"oyama-hrt-complete-backup\", ...}",
                    singleLine = false,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MochiButton(
                        onClick = {
                            val clip = clipboard.getText()?.text ?: ""
                            if (clip.isBlank()) {
                                onShowToast(if (isZh) "剪贴板为空" else "Clipboard is empty")
                            } else {
                                pastedJson = clip
                                preview = BackupCodec.parseImportJson(clip)
                            }
                        },
                        style = MochiButtonStyle.Tonal,
                    ) {
                        Text(if (isZh) "从剪贴板粘贴并解析" else "Paste & parse")
                    }
                    MochiButton(
                        onClick = {
                            val p = BackupCodec.parseImportJson(pastedJson)
                            preview = p
                            if (!p.ok) onShowToast(p.error ?: "Invalid JSON")
                        },
                        style = MochiButtonStyle.Filled,
                    ) {
                        Text(if (isZh) "解析" else "Parse")
                    }
                }
            }
        }

        // 4. Import Preview Card
        val p = preview
        if (p != null) {
            item(key = "preview") {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    MochiListCard {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (!p.ok) {
                                Text(
                                    text = p.error ?: (if (isZh) "解析失败" else "Parse failed"),
                                    style = MochiTheme.textStyles.subhead,
                                    color = cs.error,
                                )
                            } else {
                                Text(
                                    text = if (isZh) "解析成功：${p.formatLabel}" else "Parsed: ${p.formatLabel}",
                                    style = MochiTheme.textStyles.titleMedium,
                                    color = cs.primary,
                                )
                                Text(
                                    text = if (isZh) {
                                        "包含 ${p.totalEvents} 条用药记录、${p.totalLabs} 条血检记录、${p.totalTemplates} 个模板、${p.totalPlans} 项计划、${p.totalSupplies} 项库存"
                                    } else {
                                        "${p.totalEvents} doses, ${p.totalLabs} labs, ${p.totalTemplates} templates, ${p.totalPlans} plan items, ${p.totalSupplies} supplies"
                                    },
                                    style = MochiTheme.textStyles.subhead,
                                    color = cs.onSurface,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    MochiButton(
                                        onClick = {
                                            store.importBackup(p, replaceAll = false)
                                            preview = null
                                            pastedJson = ""
                                            onShowToast(if (isZh) "已合并导入数据" else "Merged imported data")
                                        },
                                        style = MochiButtonStyle.Filled,
                                    ) {
                                        Text(if (isZh) "合并导入" else "Merge")
                                    }
                                    MochiButton(
                                        onClick = {
                                            store.importBackup(p, replaceAll = true)
                                            preview = null
                                            pastedJson = ""
                                            onShowToast(if (isZh) "已覆盖导入数据" else "Replaced local data")
                                        },
                                        style = MochiButtonStyle.Tonal,
                                    ) {
                                        Text(if (isZh) "完全覆盖" else "Replace all")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 5. Danger zone: clear local data
        item(key = "danger") {
            MochiListSection(
                header = if (isZh) "本地数据管理" else "Local Storage",
                modifier = Modifier.padding(top = 16.dp, bottom = 28.dp),
            ) {
                MochiListRow(
                    title = if (isZh) "清空全部本地数据" else "Clear all local data",
                    subtitle = if (isZh) "删除所有用药、检查、计划与库存记录" else "Delete all doses, labs, plans and supplies",
                    leading = { MochiLucideIcon("trash-2", tint = cs.error) },
                    onClick = { showClearDialog = true },
                )
            }
        }
    }

    MochiDialog(
        visible = showClearDialog,
        onDismissRequest = { showClearDialog = false },
        title = if (isZh) "清空全部本地数据？" else "Clear all local data?",
        message = if (isZh) "清空后无法恢复，建议先导出 JSON 备份文件。" else "This cannot be undone. Export a JSON backup first.",
        actions = persistentListOf(
            MochiDialogAction(if (isZh) "取消" else "Cancel", MochiDialogActionRole.Cancel),
            MochiDialogAction(if (isZh) "确认清空" else "Clear all", MochiDialogActionRole.Destructive) {
                store.clearAllLocalData()
                onShowToast(if (isZh) "已清空全部本地数据" else "Cleared all local data")
            },
        ),
    )
}
