package uk.mahiro.hrt.sync

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import uk.mahiro.hrt.domain.HRTMode

@Serializable
enum class BackupTargetType { WEBDAV, SFTP, FTP }

@Serializable
enum class SyncDirection { BIDIRECTIONAL, UPLOAD_ONLY, DOWNLOAD_ONLY }

@Serializable
enum class ConflictPolicy { ASK_USER, KEEP_NEWER, KEEP_LOCAL, KEEP_REMOTE }

@Serializable
enum class ConflictKind { DOSE_EVENT, LAB_RESULT, PLAN_ITEM, SUPPLY_ITEM, DOSE_TEMPLATE, WEIGHT }

@Immutable
@Serializable
data class BackupTarget(
    val id: String,
    val name: String,
    val type: BackupTargetType,
    val enabled: Boolean = true,
    val direction: SyncDirection = SyncDirection.BIDIRECTIONAL,
    val conflictPolicy: ConflictPolicy = ConflictPolicy.ASK_USER,
    // WebDAV full file URL (e.g. https://dav.example.com/dav/OyamaHRT/backup.json)
    val url: String = "",
    // SFTP / FTP host & port & remote file path
    val host: String = "",
    val port: Int = 22,
    val remotePath: String = "/oyama-hrt-backup.json",
    val username: String = "",
    val password: String = "",
    val privateKey: String = "",
    val useFtps: Boolean = false,
    val passiveMode: Boolean = true,
    // Runtime sync metadata
    val lastSyncAt: Long? = null,
    val lastStatus: String? = null, // "OK", "CONFLICT", "ERROR"
    val lastMessage: String? = null,
    val lastSyncedHash: String? = null,
)

@Immutable
@Serializable
data class AutoBackupSettings(
    val enabled: Boolean = false,
    val syncOnChange: Boolean = true,
    val intervalMinutes: Int = 60,
    val wifiOnly: Boolean = false,
)

@Immutable
@Serializable
data class SyncConflict(
    val id: String,
    val targetId: String,
    val targetName: String,
    val mode: HRTMode,
    val kind: ConflictKind,
    val recordId: String,
    val title: String,
    val localSummary: String,
    val remoteSummary: String,
    val localJson: String? = null,
    val remoteJson: String? = null,
    val detectedAt: Long = System.currentTimeMillis(),
)
