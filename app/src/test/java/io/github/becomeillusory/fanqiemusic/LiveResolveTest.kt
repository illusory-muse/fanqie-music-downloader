package io.github.becomeillusory.fanqiemusic

import io.github.becomeillusory.fanqiemusic.core.FanqieResolver
import io.github.becomeillusory.fanqiemusic.core.M4aTagger
import io.github.becomeillusory.fanqiemusic.core.ShareLinkExtractor
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * 真实链路验证（不进 APK）：环境变量 FANQIE_LIVE_TEXT 传整段分享文案时才跑。
 * 解析→下载到 FANQIE_LIVE_OUT 目录→写标签，打印歌名/大小供 ffprobe 对拍。
 * 直链不打印。
 */
class LiveResolveTest {
    @Test fun liveResolveAndDownload() = runBlocking {
        val text = System.getenv("FANQIE_LIVE_TEXT")
        assumeTrue("live test not configured", !text.isNullOrBlank())
        val links = ShareLinkExtractor.extract(text)
        assertEquals(1, links.size)
        val resolver = FanqieResolver(testClient())
        val song = resolver.resolveSong(links[0])
        println("LIVE title=${song.title} artist=${song.artist} album=${song.album}")
        assertTrue(song.title.isNotBlank())

        val outDir = File(System.getenv("FANQIE_LIVE_OUT") ?: "live-out").apply { mkdirs() }
        val raw = File(outDir, "live-raw.m4a")
        val size = resolver.downloadAudio(song, raw, { false }) { _, _ -> }
        println("LIVE downloadedBytes=$size")
        assertTrue(size > 100_000)

        val cover = resolver.downloadCover(song.coverUrl)
        println("LIVE coverBytes=${cover?.size ?: 0} lyricChars=${song.lyric?.length ?: 0}")
        val tagged = File(outDir, "live-tagged.m4a")
        M4aTagger.embed(raw, tagged, song.title, song.artist, song.album, cover)
        println("LIVE taggedBytes=${tagged.length()}")
        assertTrue(tagged.length() > size)
    }

    /** 解析真实落地页 HTML 文件（本地抓取对拍用，文件不进仓库）。 */
    @Test fun parseRealLandingHtml() {
        val path = System.getenv("FANQIE_LANDING_HTML")
        assumeTrue("landing html not configured", !path.isNullOrBlank())
        val html = File(path!!).readText(Charsets.UTF_8)
        val song = io.github.becomeillusory.fanqiemusic.core.RouterDataParser.parseSong(html)
        println("LANDING title=${song.title} artist=${song.artist} album=${song.album} " +
            "lyricChars=${song.lyric?.length ?: 0} hasCover=${song.coverUrl != null}")
        assertTrue(song.title.isNotBlank())
        assertTrue(song.mainUrl.startsWith("http"))
    }

    /**
     * 本地 JVM 验证时若环境需要代理（https.proxyHost 等系统属性），
     * 给 OkHttp 配上代理与认证；真机上不需要，应用代码不含代理逻辑。
     */
    private fun testClient(): okhttp3.OkHttpClient {
        val host = System.getProperty("https.proxyHost")
        val base = FanqieResolver.defaultClient().newBuilder()
        if (!host.isNullOrBlank()) {
            val port = System.getProperty("https.proxyPort")?.toIntOrNull() ?: 8080
            base.proxy(java.net.Proxy(java.net.Proxy.Type.HTTP, java.net.InetSocketAddress(host, port)))
            val user = System.getProperty("https.proxyUser")
            val pass = System.getProperty("https.proxyPassword")
            if (!user.isNullOrBlank()) {
                base.proxyAuthenticator { _, response ->
                    val credential = okhttp3.Credentials.basic(user, pass ?: "")
                    response.request.newBuilder()
                        .header("Proxy-Authorization", credential).build()
                }
            }
        }
        return base.build()
    }
}
