package uk.mahiro.hrt.sync

import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.JSch
import com.jcraft.jsch.SftpException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPReply
import org.apache.commons.net.ftp.FTPSClient
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Properties
import java.util.concurrent.TimeUnit

interface RemoteBackupTransport {
    suspend fun testConnection(target: BackupTarget): Result<String>
    suspend fun download(target: BackupTarget): Result<String?>
    suspend fun upload(target: BackupTarget, content: String): Result<Unit>
}

object RemoteTransports : RemoteBackupTransport {

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    override suspend fun testConnection(target: BackupTarget): Result<String> = withContext(Dispatchers.IO) {
        when (target.type) {
            BackupTargetType.WEBDAV -> testWebDav(target)
            BackupTargetType.SFTP -> testSftp(target)
            BackupTargetType.FTP -> testFtp(target)
        }
    }

    override suspend fun download(target: BackupTarget): Result<String?> = withContext(Dispatchers.IO) {
        when (target.type) {
            BackupTargetType.WEBDAV -> downloadWebDav(target)
            BackupTargetType.SFTP -> downloadSftp(target)
            BackupTargetType.FTP -> downloadFtp(target)
        }
    }

    override suspend fun upload(target: BackupTarget, content: String): Result<Unit> = withContext(Dispatchers.IO) {
        when (target.type) {
            BackupTargetType.WEBDAV -> uploadWebDav(target, content)
            BackupTargetType.SFTP -> uploadSftp(target, content)
            BackupTargetType.FTP -> uploadFtp(target, content)
        }
    }

    // =========================================================================
    // WebDAV (OkHttp)
    // =========================================================================

    private fun Request.Builder.withOptionalBasicAuth(target: BackupTarget): Request.Builder {
        if (target.username.isNotBlank() || target.password.isNotBlank()) {
            header("Authorization", Credentials.basic(target.username, target.password, Charsets.UTF_8))
        }
        return this
    }

    private fun parentDirUrl(fileUrl: String): String? {
        val clean = fileUrl.trimEnd('/')
        val idx = clean.lastIndexOf('/')
        val schemeIdx = clean.indexOf("://")
        if (idx <= schemeIdx + 3) return null
        return clean.substring(0, idx + 1)
    }

    private fun testWebDav(target: BackupTarget): Result<String> = runCatching {
        val url = target.url.trim()
        require(url.startsWith("http://") || url.startsWith("https://")) { "WebDAV URL 必须以 http:// 或 https:// 开头" }
        val testUrl = parentDirUrl(url) ?: url
        val req = Request.Builder()
            .url(testUrl)
            .method("PROPFIND", null)
            .header("Depth", "0")
            .withOptionalBasicAuth(target)
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (resp.code in 200..299 || resp.code == 207 || resp.code == 404) {
                "WebDAV 连接成功 (HTTP ${resp.code})"
            } else if (resp.code == 405) {
                // Fallback to HEAD/GET on servers that reject PROPFIND without body
                val headReq = Request.Builder().url(url).head().withOptionalBasicAuth(target).build()
                httpClient.newCall(headReq).execute().use { r2 ->
                    if (r2.code in 200..299 || r2.code == 404) "WebDAV 连接成功 (HTTP ${r2.code})"
                    else error("WebDAV 返回 HTTP ${r2.code}")
                }
            } else {
                error("WebDAV 认证或路径失败 (HTTP ${resp.code})")
            }
        }
    }

    private fun downloadWebDav(target: BackupTarget): Result<String?> = runCatching {
        val url = target.url.trim()
        require(url.isNotBlank()) { "WebDAV URL 为空" }
        val req = Request.Builder()
            .url(url)
            .get()
            .withOptionalBasicAuth(target)
            .build()
        httpClient.newCall(req).execute().use { resp ->
            when {
                resp.code == 404 -> null
                resp.isSuccessful -> resp.body?.string() ?: ""
                else -> error("WebDAV 下载失败 (HTTP ${resp.code})")
            }
        }
    }

    private fun ensureWebDavParents(target: BackupTarget, fileUrl: String) {
        val schemeEnd = fileUrl.indexOf("://")
        if (schemeEnd < 0) return
        val hostEnd = fileUrl.indexOf('/', schemeEnd + 3)
        if (hostEnd < 0) return
        val base = fileUrl.substring(0, hostEnd)
        val pathParts = fileUrl.substring(hostEnd + 1).split('/').filter { it.isNotEmpty() }
        if (pathParts.size <= 1) return
        var cur = base
        for (i in 0 until pathParts.size - 1) {
            cur = "$cur/${pathParts[i]}"
            val mkcol = Request.Builder()
                .url("$cur/")
                .method("MKCOL", ByteArray(0).toRequestBody(null))
                .withOptionalBasicAuth(target)
                .build()
            runCatching { httpClient.newCall(mkcol).execute().close() }
        }
    }

    private fun uploadWebDav(target: BackupTarget, content: String): Result<Unit> = runCatching {
        val url = target.url.trim()
        require(url.isNotBlank()) { "WebDAV URL 为空" }
        ensureWebDavParents(target, url)
        val body = content.toByteArray(Charsets.UTF_8).toRequestBody("application/json; charset=utf-8".toMediaType())
        val req = Request.Builder()
            .url(url)
            .put(body)
            .withOptionalBasicAuth(target)
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful && resp.code != 201 && resp.code != 204) {
                error("WebDAV 上传失败 (HTTP ${resp.code})")
            }
        }
    }

    // =========================================================================
    // SFTP (mwiede JSch)
    // =========================================================================

    private fun <T> withSftp(target: BackupTarget, block: (ChannelSftp) -> T): T {
        val host = target.host.trim()
        require(host.isNotBlank()) { "SFTP 主机地址为空" }
        val port = target.port.takeIf { it in 1..65535 } ?: 22
        val jsch = JSch()
        if (target.privateKey.isNotBlank()) {
            val passphrase = target.password.takeIf { it.isNotEmpty() }?.toByteArray(Charsets.UTF_8)
            jsch.addIdentity("oyama-key", target.privateKey.trim().toByteArray(Charsets.UTF_8), null, passphrase)
        }
        val session = jsch.getSession(target.username.trim(), host, port)
        if (target.privateKey.isBlank() && target.password.isNotEmpty()) {
            session.setPassword(target.password)
        }
        val config = Properties().apply {
            put("StrictHostKeyChecking", "no")
            put("PreferredAuthentications", "publickey,password,keyboard-interactive")
        }
        session.setConfig(config)
        session.connect(15_000)
        val channel = session.openChannel("sftp") as ChannelSftp
        try {
            channel.connect(15_000)
            return block(channel)
        } finally {
            runCatching { channel.disconnect() }
            runCatching { session.disconnect() }
        }
    }

    private fun ensureSftpParents(sftp: ChannelSftp, remotePath: String) {
        val idx = remotePath.lastIndexOf('/')
        if (idx <= 0) return
        val dir = remotePath.substring(0, idx)
        val parts = dir.split('/').filter { it.isNotEmpty() }
        var cur = if (remotePath.startsWith("/")) "" else "."
        for (p in parts) {
            cur = "$cur/$p"
            runCatching { sftp.stat(cur) }.onFailure {
                runCatching { sftp.mkdir(cur) }
            }
        }
    }

    private fun testSftp(target: BackupTarget): Result<String> = runCatching {
        withSftp(target) { sftp ->
            val pwd = sftp.pwd()
            "SFTP 连接成功 ($pwd)"
        }
    }

    private fun downloadSftp(target: BackupTarget): Result<String?> = runCatching {
        val path = target.remotePath.trim().ifBlank { "/oyama-hrt-backup.json" }
        withSftp(target) { sftp ->
            try {
                val out = ByteArrayOutputStream()
                sftp.get(path, out)
                out.toString(Charsets.UTF_8.name())
            } catch (e: SftpException) {
                if (e.id == ChannelSftp.SSH_FX_NO_SUCH_FILE) null else throw e
            }
        }
    }

    private fun uploadSftp(target: BackupTarget, content: String): Result<Unit> = runCatching {
        val path = target.remotePath.trim().ifBlank { "/oyama-hrt-backup.json" }
        val tmpPath = "$path.tmp"
        withSftp(target) { sftp ->
            ensureSftpParents(sftp, path)
            val bytes = content.toByteArray(Charsets.UTF_8)
            sftp.put(ByteArrayInputStream(bytes), tmpPath, ChannelSftp.OVERWRITE)
            runCatching { sftp.rm(path) }
            sftp.rename(tmpPath, path)
        }
    }

    // =========================================================================
    // FTP / FTPS (Apache Commons Net)
    // =========================================================================

    private fun <T> withFtp(target: BackupTarget, block: (FTPClient) -> T): T {
        val host = target.host.trim()
        require(host.isNotBlank()) { "FTP 主机地址为空" }
        val port = target.port.takeIf { it in 1..65535 } ?: 21
        val client: FTPClient = if (target.useFtps) FTPSClient("TLS", false) else FTPClient()
        client.controlEncoding = "UTF-8"
        client.connectTimeout = 15_000
        client.defaultTimeout = 20_000
        try {
            client.connect(host, port)
            if (!FTPReply.isPositiveCompletion(client.replyCode)) {
                error("FTP 服务器拒绝连接 (${client.replyString.trim()})")
            }
            if (client is FTPSClient) {
                client.execPBSZ(0)
                client.execPROT("P")
            }
            val user = target.username.ifBlank { "anonymous" }
            if (!client.login(user, target.password)) {
                error("FTP 登录认证失败 (${client.replyString.trim()})")
            }
            if (target.passiveMode) client.enterLocalPassiveMode() else client.enterLocalActiveMode()
            client.setFileType(FTP.BINARY_FILE_TYPE)
            return block(client)
        } finally {
            runCatching { if (client.isConnected) { client.logout(); client.disconnect() } }
        }
    }

    private fun ensureFtpParents(ftp: FTPClient, remotePath: String) {
        val idx = remotePath.lastIndexOf('/')
        if (idx <= 0) return
        val dir = remotePath.substring(0, idx)
        val parts = dir.split('/').filter { it.isNotEmpty() }
        var cur = if (remotePath.startsWith("/")) "" else ""
        for (p in parts) {
            cur = if (remotePath.startsWith("/")) "$cur/$p" else if (cur.isEmpty()) p else "$cur/$p"
            ftp.makeDirectory(cur)
        }
    }

    private fun testFtp(target: BackupTarget): Result<String> = runCatching {
        withFtp(target) { ftp ->
            val pwd = ftp.printWorkingDirectory() ?: "/"
            val proto = if (target.useFtps) "FTPS" else "FTP"
            "$proto 连接成功 ($pwd)"
        }
    }

    private fun downloadFtp(target: BackupTarget): Result<String?> = runCatching {
        val path = target.remotePath.trim().ifBlank { "/oyama-hrt-backup.json" }
        withFtp(target) { ftp ->
            val out = ByteArrayOutputStream()
            val ok = ftp.retrieveFile(path, out)
            if (!ok) {
                if (ftp.replyCode == 550) return@withFtp null
                error("FTP 下载失败 (${ftp.replyString.trim()})")
            }
            out.toString(Charsets.UTF_8.name())
        }
    }

    private fun uploadFtp(target: BackupTarget, content: String): Result<Unit> = runCatching {
        val path = target.remotePath.trim().ifBlank { "/oyama-hrt-backup.json" }
        withFtp(target) { ftp ->
            ensureFtpParents(ftp, path)
            val ok = ftp.storeFile(path, ByteArrayInputStream(content.toByteArray(Charsets.UTF_8)))
            if (!ok) {
                error("FTP 上传失败 (${ftp.replyString.trim()})")
            }
        }
    }
}
