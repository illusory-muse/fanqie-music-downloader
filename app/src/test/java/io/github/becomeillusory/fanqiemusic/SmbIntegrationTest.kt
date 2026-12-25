package io.github.becomeillusory.fanqiemusic

import io.github.becomeillusory.fanqiemusic.core.SmbConfig
import io.github.becomeillusory.fanqiemusic.smb.SmbClient
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * 真实 SMB 写入验证：CI 里起一个 Samba 服务时才跑
 * （环境变量 FANQIE_SMB_HOST 等）。本地/普通 CI 自动跳过。
 */
class SmbIntegrationTest {
    @Test fun uploadListAndExists() {
        val host = System.getenv("FANQIE_SMB_HOST")
        assumeTrue("smb integration not configured", !host.isNullOrBlank())
        val config = SmbConfig(
            host = host!!,
            port = System.getenv("FANQIE_SMB_PORT")?.toIntOrNull() ?: 445,
            share = System.getenv("FANQIE_SMB_SHARE") ?: "music",
            username = System.getenv("FANQIE_SMB_USER") ?: "",
            password = System.getenv("FANQIE_SMB_PASS") ?: "",
            dirPath = "歌单1",
        )
        val client = SmbClient(config)
        client.testConnection()
        client.createDirectory("歌单1")
        val dirs = client.listDirectories("")
        assertTrue(dirs.any { it.name == "歌单1" && it.isDirectory })

        val tmp = File.createTempFile("smb-test", ".m4a").apply {
            writeBytes(ByteArray(300_000) { (it % 251).toByte() })
        }
        var progressed = false
        client.upload(tmp, "歌单1", "测试歌曲 - 测试歌手.m4a", { false }) { done, total ->
            if (done > 0 && total > 0) progressed = true
        }
        assertTrue(progressed)
        client.uploadText("歌单1", "测试歌曲 - 测试歌手.lrc", "[00:01.00]测试歌词")
        val names = client.existingNames("歌单1")
        assertTrue("测试歌曲 - 测试歌手.m4a" in names)
        assertTrue("测试歌曲 - 测试歌手.lrc" in names)
        tmp.delete()
    }
}
