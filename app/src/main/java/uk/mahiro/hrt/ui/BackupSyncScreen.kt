package uk.mahiro.hrt.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiBarGroup
import ui.feice.mochi.basic.MochiBarGroupItem
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiEmptyState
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
import uk.mahiro.hrt.sync.BackupTarget
import uk.mahiro.hrt.sync.BackupTargetType
import uk.mahiro.hrt.sync.ConflictPolicy
import uk.mahiro.hrt.sync.RemoteTransports
import uk.mahiro.hrt.sync.SyncDirection
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

@Composable
fun BackupSyncScreen(
    store: HrtStore,
    onShowToast: (String) -> Unit,
) {
    val data = store.data
    val isZh = data.lang == AppLang.ZH
    val cs = MochiTheme.colorScheme
    val scope = rememberCoroutineScope()

    val targets = data.backupTargets
    val conflicts = data.pendingConflicts
    val auto = data.autoBackup
    val intervals = listOf(15, 30, 60, 360, 1440)

    // Add / Edit Target Sheet
    val editorSheet = rememberMochiSheetState()
    var editingTarget by remember { mutableStateOf<BackupTarget?>(null) }
    var targetType by remember { mutableStateOf(BackupTargetType.WEBDAV) }
    var nameText by remember { mutableStateOf("") }
    var urlText by remember { mutableStateOf("") }
    var hostText by remember { mutableStateOf("") }
    var portText by remember { mutableStateOf("22") }
    var remotePathText by remember { mutableStateOf("/oyama-hrt-backup.json") }
    var usernameText by remember { mutableStateOf("") }
    var passwordText by remember { mutableStateOf("") }
    var privateKeyText by remember { mutableStateOf("") }
    var useFtps by remember { mutableStateOf(false) }
    var passiveMode by remember { mutableStateOf(true) }
    var enabledFlag by remember { mutableStateOf(true) }
    var directionIdx by remember { mutableIntStateOf(0) }
    var conflictPolicyIdx by remember { mutableIntStateOf(0) }
    var testingConn by remember { mutableStateOf(false) }
    var testResultMsg by remember { mutableStateOf<String?>(null) }

    fun openEditor(t: BackupTarget?) {
        editingTarget = t
        testResultMsg = null
        if (t != null) {
            targetType = t.type
            nameText = t.name
            urlText = t.url
            hostText = t.host
            portText = t.port.toString()
            remotePathText = t.remotePath
            usernameText = t.username
            passwordText = t.password
            privateKeyText = t.privateKey
            useFtps = t.useFtps
            passiveMode = t.passiveMode
            enabledFlag = t.enabled
            directionIdx = t.direction.ordinal
            conflictPolicyIdx = t.conflictPolicy.ordinal
        } else {
            targetType = BackupTargetType.WEBDAV
            nameText = ""
            urlText = "https://"
            hostText = ""
            portText = "22"
            remotePathText = "/oyama-hrt-backup.json"
            usernameText = ""
            passwordText = ""
            privateKeyText = ""
            useFtps = false
            passiveMode = true
            enabledFlag = true
            directionIdx = 0
            conflictPolicyIdx = 0
        }
        editorSheet.show()
    }

    fun buildTargetFromForm(): BackupTarget {
        val defaultPort = if (targetType == BackupTargetType.SFTP) 22 else 21
        val finalName = nameText.trim().ifEmpty {
            when (targetType) {
                BackupTargetType.WEBDAV -> "WebDAV"
                BackupTargetType.SFTP -> "SFTP (${hostText.trim()})"
                BackupTargetType.FTP -> (if (useFtps) "FTPS" else "FTP") + " (${hostText.trim()})"
            }
        }
        return BackupTarget(
            id = editingTarget?.id ?: UUID.randomUUID().toString(),
            name = finalName,
            type = targetType,
            enabled = enabledFlag,
            direction = SyncDirection.entries[directionIdx],
            conflictPolicy = ConflictPolicy.entries[conflictPolicyIdx],
            url = urlText.trim(),
            host = hostText.trim(),
            port = portText.toIntOrNull()?.coerceIn(1, 65535) ?: defaultPort,
            remotePath = remotePathText.trim().ifEmpty { "/oyama-hrt-backup.json" },
            username = usernameText.trim(),
            password = passwordText,
            privateKey = privateKeyText.trim(),
            useFtps = useFtps,
            passiveMode = passiveMode,
            lastSyncAt = editingTarget?.lastSyncAt,
            lastStatus = editingTarget?.lastStatus,
            lastMessage = editingTarget?.lastMessage,
            lastSyncedHash = editingTarget?.lastSyncedHash,
        )
    }

    MochiLazyCompactTitleScaffold(
        title = if (isZh) "自动备份与多端同步" else "Auto Backup & Sync",
        navigationIcon = { MochiBackButton() },
        actions = {
            MochiBarGroup(navId = "backup.actions") {
                MochiBarGroupItem(
                    onClick = {
                        if (store.isSyncing) return@MochiBarGroupItem
                        if (targets.none { it.enabled }) {
                            onShowToast(if (isZh) "请先添加并启用至少一个备份目标" else "Add and enable a target first")
                            return@MochiBarGroupItem
                        }
                        scope.launch {
                            val res = store.syncAllEnabledTargets()
                            val errs = res.count { it.second.status == "ERROR" }
                            val confs = res.sumOf { it.second.newConflicts }
                            val msg = when {
                                confs > 0 -> if (isZh) "同步发现 $confs 项冲突，请处理" else "$confs conflicts found"
                                errs > 0 -> if (isZh) "部分目标同步失败 ($errs/${res.size})" else "$errs/${res.size} targets failed"
                                else -> if (isZh) "全部 ${res.size} 个目标同步完成" else "Synced ${res.size} targets"
                            }
                            onShowToast(msg)
                        }
                    },
                    navId = "backup.sync_all",
                    contentKey = "refresh-cw",
                ) {
                    MochiLucideIcon("refresh-cw", contentDescription = if (isZh) "全部同步" else "Sync all")
                }
                MochiBarGroupItem(
                    onClick = { openEditor(null) },
                    navId = "backup.add",
                    contentKey = "plus",
                ) {
                    MochiLucideIcon("plus", contentDescription = if (isZh) "添加备份目标" else "Add target")
                }
            }
        },
    ) {
        // 1. Pending Conflicts Section (pinned at top when present!)
        if (conflicts.isNotEmpty()) {
            item(key = "conflicts_header") {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            MochiLucideIcon("triangle-alert", tint = cs.error, size = 18.dp)
                            Text(
                                text = if (isZh) "冲突管理 (${conflicts.size} 项待解决)" else "Conflicts (${conflicts.size})",
                                style = MochiTheme.textStyles.titleMedium,
                                color = cs.error,
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MochiButton(
                            onClick = {
                                store.resolveAllConflicts(useRemote = false)
                                onShowToast(if (isZh) "已全部保留本地版本，请点击右上角重新同步" else "Kept all local")
                            },
                            style = MochiButtonStyle.Tonal,
                            minHeight = 32.dp,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        ) {
                            Text(if (isZh) "全部保留本地" else "Keep all local")
                        }
                        MochiButton(
                            onClick = {
                                store.resolveAllConflicts(useRemote = true)
                                onShowToast(if (isZh) "已全部采用远端版本" else "Adopted all remote")
                            },
                            style = MochiButtonStyle.Tonal,
                            minHeight = 32.dp,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        ) {
                            Text(if (isZh) "全部采用远端" else "Use all remote")
                        }
                    }
                }
            }

            conflicts.forEach { conflict ->
                item(key = "conflict_${conflict.id}") {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 5.dp)) {
                        MochiListCard {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = "${conflict.title}  [${conflict.targetName}]",
                                    style = MochiTheme.textStyles.titleSmall,
                                    color = cs.onSurface,
                                )
                                Text(
                                    text = (if (isZh) "本地：" else "Local: ") + conflict.localSummary,
                                    style = MochiTheme.textStyles.footnote,
                                    color = cs.primary,
                                )
                                Text(
                                    text = (if (isZh) "远端：" else "Remote: ") + conflict.remoteSummary,
                                    style = MochiTheme.textStyles.footnote,
                                    color = cs.tertiary,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    MochiButton(
                                        onClick = {
                                            store.resolveConflict(conflict, useRemote = false)
                                            onShowToast(if (isZh) "已保留本地版本" else "Kept local")
                                        },
                                        style = MochiButtonStyle.Filled,
                                        minHeight = 32.dp,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    ) {
                                        Text(if (isZh) "保留本地" else "Keep local")
                                    }
                                    MochiButton(
                                        onClick = {
                                            store.resolveConflict(conflict, useRemote = true)
                                            onShowToast(if (isZh) "已采用远端版本" else "Used remote")
                                        },
                                        style = MochiButtonStyle.Tonal,
                                        minHeight = 32.dp,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    ) {
                                        Text(if (isZh) "采用远端" else "Use remote")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 2. Auto Backup Scheduler Settings
        item(key = "auto_settings") {
            MochiListSection(
                header = if (isZh) "自动备份调度" else "Automatic Backup",
                footer = if (isZh) "支持在后台定时执行，以及每次修改记录后自动防抖同步到所有已启用的目标。" else "Runs periodically via WorkManager and optionally after edits.",
                modifier = Modifier.padding(top = 8.dp),
            ) {
                MochiListRow(
                    title = if (isZh) "开启后台自动备份" else "Enable auto backup",
                    trailing = {
                        MochiSwitch(
                            checked = auto.enabled,
                            onCheckedChange = { store.updateAutoBackup(auto.copy(enabled = it)) },
                        )
                    },
                )
                MochiListRow(
                    title = if (isZh) "数据变动后自动同步" else "Auto sync after changes",
                    subtitle = if (isZh) "修改用药、血检、计划或库存 15 秒后自动同步" else "Debounced sync 15s after local edits",
                    trailing = {
                        MochiSwitch(
                            checked = auto.syncOnChange,
                            onCheckedChange = { store.updateAutoBackup(auto.copy(syncOnChange = it)) },
                        )
                    },
                )
                MochiListRow(
                    title = if (isZh) "仅在 Wi-Fi 下自动同步" else "Wi-Fi only",
                    trailing = {
                        MochiSwitch(
                            checked = auto.wifiOnly,
                            onCheckedChange = { store.updateAutoBackup(auto.copy(wifiOnly = it)) },
                        )
                    },
                )
                MochiListRow(
                    title = if (isZh) "定时同步间隔" else "Sync interval",
                    trailing = {
                        val idx = intervals.indexOf(auto.intervalMinutes).coerceAtLeast(2)
                        MochiSegmentedControl(
                            selectedIndex = idx,
                            onSelect = { i -> store.updateAutoBackup(auto.copy(intervalMinutes = intervals[i])) },
                            items = if (isZh) persistentListOf("15分", "30分", "1时", "6时", "每天") else persistentListOf("15m", "30m", "1h", "6h", "1d"),
                            behavior = MochiSegmentedDefaults.behavior(height = 28.dp, segmentPadding = 6.dp),
                        )
                    },
                )
            }
        }

        // 3. Multi-Target List (WebDAV / SFTP / FTP)
        if (targets.isEmpty()) {
            item(key = "empty_targets") {
                MochiEmptyState(
                    icon = { MochiLucideIcon("cloud-upload", size = 40.dp) },
                    title = if (isZh) "尚未添加备份目标" else "No backup targets yet",
                    message = if (isZh) "点击右上角 + 可添加多个 WebDAV、SFTP 或 FTP 目标，并支持双向同步与冲突管理" else "Tap + to add WebDAV, SFTP, or FTP backup targets",
                    modifier = Modifier.padding(top = 36.dp, bottom = 36.dp),
                )
            }
        } else {
            item(key = "targets_list") {
                MochiListSection(
                    header = if (isZh) "备份目标 (${targets.size})" else "Backup Targets (${targets.size})",
                    modifier = Modifier.padding(top = 16.dp, bottom = 28.dp),
                ) {
                    targets.forEach { target ->
                        val protoTag = when (target.type) {
                            BackupTargetType.WEBDAV -> "WebDAV"
                            BackupTargetType.SFTP -> "SFTP"
                            BackupTargetType.FTP -> if (target.useFtps) "FTPS" else "FTP"
                        }
                        val dirTag = when (target.direction) {
                            SyncDirection.BIDIRECTIONAL -> if (isZh) "双向" else "2-way"
                            SyncDirection.UPLOAD_ONLY -> if (isZh) "仅上传" else "Upload"
                            SyncDirection.DOWNLOAD_ONLY -> if (isZh) "仅拉取" else "Download"
                        }
                        val timeStr = target.lastSyncAt?.let {
                            SimpleDateFormat("M/d HH:mm", Locale.US).format(Date(it))
                        }
                        val sub = buildString {
                            append("$protoTag · $dirTag")
                            if (!target.enabled) append(if (isZh) " · 已停用" else " · Disabled")
                            if (timeStr != null) append(" · $timeStr")
                            if (!target.lastMessage.isNullOrBlank()) append("\n${target.lastMessage}")
                        }

                        MochiSwipeRow(
                            actions = listOf(
                                MochiSwipeAction(
                                    label = if (isZh) "删除" else "Delete",
                                    color = cs.error,
                                    onClick = {
                                        store.deleteBackupTarget(target.id)
                                        onShowToast(if (isZh) "已删除备份目标" else "Target deleted")
                                    },
                                    removesRow = true,
                                ),
                            ),
                        ) {
                            MochiListRow(
                                title = target.name,
                                subtitle = sub,
                                loading = store.isSyncing,
                                onClick = { openEditor(target) },
                                trailing = {
                                    MochiButton(
                                        onClick = {
                                            if (store.isSyncing) return@MochiButton
                                            scope.launch {
                                                val out = store.syncSingleTarget(target.id)
                                                if (out != null) onShowToast(out.message)
                                            }
                                        },
                                        style = if (target.lastStatus == "ERROR" || target.lastStatus == "CONFLICT") MochiButtonStyle.Filled else MochiButtonStyle.Tonal,
                                        minHeight = 32.dp,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    ) {
                                        Text(if (isZh) "同步" else "Sync")
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    // ---- Add / Edit Backup Target Sheet ----
    MochiSheet(state = editorSheet) {
        MochiSheetHeader(
            title = if (editingTarget != null) (if (isZh) "编辑备份目标" else "Edit Target") else (if (isZh) "添加备份目标" else "Add Backup Target"),
            navigationIcon = {
                MochiBarIconButton(onClick = { editorSheet.hide() }) {
                    MochiLucideIcon("x", contentDescription = "Close")
                }
            },
            actions = {
                MochiBarIconButton(
                    onClick = {
                        val built = buildTargetFromForm()
                        if (built.type == BackupTargetType.WEBDAV && !built.url.startsWith("http")) {
                            onShowToast(if (isZh) "请填写有效的 WebDAV URL" else "Enter valid WebDAV URL")
                            return@MochiBarIconButton
                        }
                        if (built.type != BackupTargetType.WEBDAV && built.host.isBlank()) {
                            onShowToast(if (isZh) "请填写服务器主机地址" else "Enter host address")
                            return@MochiBarIconButton
                        }
                        store.upsertBackupTarget(built)
                        editorSheet.hide()
                        onShowToast(if (isZh) "已保存备份目标「${built.name}」" else "Saved target")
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
                Text(if (isZh) "协议类型" else "Protocol", style = MochiTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                MochiSegmentedControl(
                    selectedIndex = targetType.ordinal,
                    onSelect = { idx ->
                        val nextType = BackupTargetType.entries[idx]
                        targetType = nextType
                        if (nextType == BackupTargetType.SFTP && (portText == "21" || portText.isBlank())) portText = "22"
                        if (nextType == BackupTargetType.FTP && (portText == "22" || portText.isBlank())) portText = "21"
                        testResultMsg = null
                    },
                    items = persistentListOf("WebDAV", "SFTP", "FTP"),
                    modifier = Modifier.fillMaxWidth(),
                )

                Text(if (isZh) "目标名称" else "Name", style = MochiTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                MochiTextField(
                    value = nameText,
                    onValueChange = { nameText = it },
                    placeholder = if (isZh) "例如：坚果云 / 家庭 NAS" else "e.g. Nextcloud / Home NAS",
                    modifier = Modifier.fillMaxWidth(),
                )

                if (targetType == BackupTargetType.WEBDAV) {
                    Text(if (isZh) "WebDAV 文件完整 URL" else "WebDAV file URL", style = MochiTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                    MochiTextField(
                        value = urlText,
                        onValueChange = { urlText = it },
                        placeholder = "https://dav.jianguoyun.com/dav/OyamaHRT/backup.json",
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(modifier = Modifier.weight(2f)) {
                            Text(if (isZh) "主机地址" else "Host", style = MochiTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                            Spacer(Modifier.height(4.dp))
                            MochiTextField(
                                value = hostText,
                                onValueChange = { hostText = it },
                                placeholder = "192.168.1.10 / nas.example.com",
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(if (isZh) "端口" else "Port", style = MochiTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                            Spacer(Modifier.height(4.dp))
                            MochiTextField(
                                value = portText,
                                onValueChange = { portText = it },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    Text(if (isZh) "远端文件路径" else "Remote file path", style = MochiTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                    MochiTextField(
                        value = remotePathText,
                        onValueChange = { remotePathText = it },
                        placeholder = "/backup/oyama-hrt-backup.json",
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                Text(if (isZh) "用户名" else "Username", style = MochiTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                MochiTextField(
                    value = usernameText,
                    onValueChange = { usernameText = it },
                    placeholder = if (isZh) "用户名（可留空）" else "Username",
                    modifier = Modifier.fillMaxWidth(),
                )

                Text(
                    if (targetType == BackupTargetType.SFTP && privateKeyText.isNotBlank()) (if (isZh) "私钥口令（如无请留空）" else "Key passphrase (optional)")
                    else (if (isZh) "密码 / 应用专用密码" else "Password / App password"),
                    style = MochiTheme.textStyles.footnote,
                    color = cs.onSurfaceVariant,
                )
                MochiTextField(
                    value = passwordText,
                    onValueChange = { passwordText = it },
                    secure = true,
                    placeholder = "••••••••",
                    modifier = Modifier.fillMaxWidth(),
                )

                if (targetType == BackupTargetType.SFTP) {
                    Text(if (isZh) "SSH 私钥 PEM（可选，留空则使用密码登录）" else "SSH Private Key PEM (optional)", style = MochiTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                    MochiTextField(
                        value = privateKeyText,
                        onValueChange = { privateKeyText = it },
                        singleLine = false,
                        placeholder = "-----BEGIN OPENSSH PRIVATE KEY-----",
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                if (targetType == BackupTargetType.FTP) {
                    MochiListSection {
                        MochiListRow(
                            title = if (isZh) "启用 FTPS (TLS 加密)" else "Use FTPS (TLS)",
                            trailing = { MochiSwitch(checked = useFtps, onCheckedChange = { useFtps = it }) },
                        )
                        MochiListRow(
                            title = if (isZh) "被动模式 (PASV)" else "Passive mode",
                            trailing = { MochiSwitch(checked = passiveMode, onCheckedChange = { passiveMode = it }) },
                        )
                    }
                }

                Text(if (isZh) "同步方向" else "Sync direction", style = MochiTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                MochiSegmentedControl(
                    selectedIndex = directionIdx,
                    onSelect = { directionIdx = it },
                    items = if (isZh) persistentListOf("双向同步", "仅上传", "仅拉取") else persistentListOf("2-way", "Upload", "Download"),
                    modifier = Modifier.fillMaxWidth(),
                )

                if (directionIdx != 1) {
                    Text(if (isZh) "冲突解决策略" else "Conflict policy", style = MochiTheme.textStyles.footnote, color = cs.onSurfaceVariant)
                    MochiSegmentedControl(
                        selectedIndex = conflictPolicyIdx,
                        onSelect = { conflictPolicyIdx = it },
                        items = if (isZh) persistentListOf("手动处理", "保留较新", "优先本地", "优先远端") else persistentListOf("Ask", "Newer", "Local", "Remote"),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                MochiListSection {
                    MochiListRow(
                        title = if (isZh) "启用此备份目标" else "Enable target",
                        trailing = { MochiSwitch(checked = enabledFlag, onCheckedChange = { enabledFlag = it }) },
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MochiButton(
                        onClick = {
                            if (testingConn) return@MochiButton
                            testingConn = true
                            testResultMsg = if (isZh) "正在测试连接..." else "Testing..."
                            val candidate = buildTargetFromForm()
                            scope.launch {
                                val res = RemoteTransports.testConnection(candidate)
                                testResultMsg = res.fold(
                                    onSuccess = { "✓ $it" },
                                    onFailure = { "✗ ${it.message ?: "连接失败"}" },
                                )
                                testingConn = false
                            }
                        },
                        style = MochiButtonStyle.Tonal,
                        enabled = !testingConn,
                    ) {
                        Text(if (isZh) "测试连接" else "Test connection")
                    }
                    if (testResultMsg != null) {
                        Text(
                            text = testResultMsg!!,
                            style = MochiTheme.textStyles.footnote,
                            color = if (testResultMsg!!.startsWith("✓")) cs.primary else cs.error,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}
