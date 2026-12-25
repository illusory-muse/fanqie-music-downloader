package io.github.becomeillusory.fanqiemusic.smb

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.msfscc.fileinformation.FileIdBothDirectoryInformation
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig as SmbjConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.share.DiskShare
import io.github.becomeillusory.fanqiemusic.core.SmbConfig
import java.io.File
import java.util.EnumSet
import java.util.concurrent.TimeUnit

data class SmbEntry(val name: String, val isDirectory: Boolean)

/**
 * 飞牛共享文件夹的连接与读写。每次操作开一个连接、用完关闭，
 * 简单可靠；密码只在内存里传给连接，不打日志。
 */
class SmbClient(private val config: SmbConfig) {

    private fun <T> withShare(block: (DiskShare) -> T): T {
        val smbjConfig = SmbjConfig.builder()
            .withTimeout(25, TimeUnit.SECONDS)
            .withSoTimeout(60, TimeUnit.SECONDS)
            .build()
        SMBClient(smbjConfig).use { client ->
            client.connect(config.host, config.port).use { connection ->
                val auth = if (config.username.isBlank()) {
                    AuthenticationContext.anonymous()
                } else {
                    AuthenticationContext(
                        config.username,
                        config.password.toCharArray(),
                        config.domain.ifBlank { null },
                    )
                }
                val session = connection.authenticate(auth)
                (session.connectShare(config.share) as DiskShare).use { share ->
                    return block(share)
                }
            }
        }
    }

    /** 测试连接：能连上、能登录、共享存在。失败抛异常，由 SmbErrors 翻译。 */
    fun testConnection() {
        withShare { share ->
            // 列一下根目录，确认共享真的可用
            share.list("")
        }
    }

    /** 列出共享内某目录下的子文件夹（浏览选保存位置用）。 */
    fun listDirectories(dirPath: String): List<SmbEntry> = withShare { share ->
        share.list(toSmbPath(dirPath))
            .filter { it.fileName != "." && it.fileName != ".." }
            .map { SmbEntry(it.fileName, isDirectory(it)) }
            .filter { it.isDirectory }
            .sortedBy { it.name.lowercase() }
    }

    fun createDirectory(dirPath: String) {
        withShare { share -> ensureDirectory(share, dirPath) }
    }

    /** 某目录下已有文件名集合（同名判断用）。目录不存在返回空集。 */
    fun existingNames(dirPath: String): Set<String> = withShare { share ->
        val path = toSmbPath(dirPath)
        if (path.isNotEmpty() && !share.folderExists(path)) return@withShare emptySet()
        share.list(path).map { it.fileName }.toSet()
    }

    /**
     * 把本地文件上传到共享目录。目录不存在会自动建好。
     * onProgress(已上传字节, 总字节)。
     */
    fun upload(
        local: File,
        dirPath: String,
        fileName: String,
        isCancelled: () -> Boolean,
        onProgress: (Long, Long) -> Unit,
    ) {
        withShare { share ->
            ensureDirectory(share, dirPath)
            val target = join(dirPath, fileName)
            share.openFile(
                toSmbPath(target),
                EnumSet.of(AccessMask.GENERIC_WRITE),
                null,
                SMB2ShareAccess.ALL,
                SMB2CreateDisposition.FILE_OVERWRITE_IF,
                null,
            ).use { remote ->
                remote.outputStream.use { out ->
                    val total = local.length()
                    var sent = 0L
                    local.inputStream().use { input ->
                        val buf = ByteArray(128 * 1024)
                        while (true) {
                            if (isCancelled()) throw InterruptedException("cancelled")
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            sent += n
                            onProgress(sent, total)
                        }
                    }
                    out.flush()
                }
            }
        }
    }

    /** 上传一小段文本（歌词文件）。 */
    fun uploadText(dirPath: String, fileName: String, content: String) {
        withShare { share ->
            ensureDirectory(share, dirPath)
            share.openFile(
                toSmbPath(join(dirPath, fileName)),
                EnumSet.of(AccessMask.GENERIC_WRITE),
                null,
                SMB2ShareAccess.ALL,
                SMB2CreateDisposition.FILE_OVERWRITE_IF,
                null,
            ).use { remote ->
                remote.outputStream.use { it.write(content.toByteArray(Charsets.UTF_8)) }
            }
        }
    }

    private fun ensureDirectory(share: DiskShare, dirPath: String) {
        val parts = dirPath.split('/').filter { it.isNotBlank() }
        var current = ""
        for (part in parts) {
            current = if (current.isEmpty()) part else "$current\\$part"
            if (!share.folderExists(current)) share.mkdir(current)
        }
    }

    private fun isDirectory(info: FileIdBothDirectoryInformation): Boolean =
        (info.fileAttributes and 0x10L) != 0L // FILE_ATTRIBUTE_DIRECTORY

    companion object {
        fun join(dir: String, name: String): String =
            if (dir.isBlank()) name else dir.trim('/') + "/" + name

        /** 应用内统一用 /，传给共享时换成 \。 */
        fun toSmbPath(path: String): String =
            path.trim('/').replace('/', '\\')
    }
}
