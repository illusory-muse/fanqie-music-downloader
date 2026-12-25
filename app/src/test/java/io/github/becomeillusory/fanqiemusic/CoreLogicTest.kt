package io.github.becomeillusory.fanqiemusic

import io.github.becomeillusory.fanqiemusic.core.Names
import io.github.becomeillusory.fanqiemusic.core.RouterDataParser
import io.github.becomeillusory.fanqiemusic.core.SameNamePolicy
import io.github.becomeillusory.fanqiemusic.core.ShareLinkExtractor
import io.github.becomeillusory.fanqiemusic.core.SmbUrlParser
import io.github.becomeillusory.fanqiemusic.smb.SmbClient
import io.github.becomeillusory.fanqiemusic.smb.SmbErrors
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareLinkExtractorTest {
    @Test fun singleShareText() {
        val text = "【音乐《某首歌》—某歌手】点击链接免费听👉https://m.novelfm.com/s/AbC123xYz/ " +
            "€IBKZu€ 复制此条消息，打开「番茄畅听APP」后免费听~"
        assertEquals(listOf("https://m.novelfm.com/s/AbC123xYz/"), ShareLinkExtractor.extract(text))
    }

    @Test fun multipleLinksInOrderDeduped() {
        val text = "第一首 https://m.novelfm.com/s/AAA111 第二首 https://m.novelfm.com/s/BBB222/ " +
            "重复 https://m.novelfm.com/s/AAA111/"
        assertEquals(
            listOf("https://m.novelfm.com/s/AAA111/", "https://m.novelfm.com/s/BBB222/"),
            ShareLinkExtractor.extract(text),
        )
    }

    @Test fun landingPageLink() {
        val text = "看看这个 https://m.changdunovel.com/ug-lite-ssr/pages/music-share?book_id=123&share_id=456 好听"
        val links = ShareLinkExtractor.extract(text)
        assertEquals(1, links.size)
        assertTrue(links[0].contains("book_id=123"))
    }

    @Test fun noLink() {
        assertTrue(ShareLinkExtractor.extract("今天天气不错").isEmpty())
        assertTrue(ShareLinkExtractor.extract(null).isEmpty())
        assertTrue(ShareLinkExtractor.extract("").isEmpty())
    }
}

class RouterDataParserTest {
    // 脱敏夹具：结构与真实落地页一致，直链为占位地址
    private val html = """
        <html><head><script>window._ROUTER_DATA = {"loaderData":{"music-share_page":{"pageData":{
        "video_info":{"main_url":"https://example.invalid/main.m4a?sig=AAA","back_url":"https://example.invalid/back.m4a?sig=BBB"},
        "api_book_info":{"name":"测试歌曲}带括号","author":"测试歌手",
          "common_book_info":{"album_title":"测试专辑"},
          "audio_thumb_uri":"https://example.invalid/cover.jpg"},
        "lyric_info":"[00:01.00]第一句\n[00:05.00]第二句"
        }}}};</script><script>var x = {"a":1};</script></head></html>
    """.trimIndent()

    @Test fun parsesSong() {
        val song = RouterDataParser.parseSong(html)
        assertEquals("测试歌曲}带括号", song.title)
        assertEquals("测试歌手", song.artist)
        assertEquals("测试专辑", song.album)
        assertEquals("https://example.invalid/cover.jpg", song.coverUrl)
        assertTrue(song.mainUrl.startsWith("https://example.invalid/main.m4a"))
        assertTrue(song.backUrl!!.startsWith("https://example.invalid/back.m4a"))
        assertTrue(song.lyric!!.contains("第一句"))
    }

    @Test fun missingRouterDataThrows() {
        try {
            RouterDataParser.parseSong("<html>没有数据</html>")
            throw AssertionError("should throw")
        } catch (e: Exception) {
            assertTrue(e.message!!.isNotBlank())
        }
    }

    @Test fun extractJsonHandlesStringsAndEscapes() {
        val text = """{"a":"} \" {","b":{"c":1}} trailing"""
        assertEquals("""{"a":"} \" {","b":{"c":1}}""", RouterDataParser.extractJsonValue(text, 0))
    }
}

class NamesTest {
    @Test fun sanitize() {
        assertEquals("歌_名 - 歌_手", Names.songBaseName("歌/名", "歌:手"))
        assertEquals("未命名歌曲", Names.sanitize("///"))
        assertEquals("a b", Names.sanitize("  a   b  "))
        assertTrue(Names.sanitize("x".repeat(200)).length <= 120)
    }

    @Test fun sameNamePolicies() {
        val existing = setOf("歌 - 手.m4a", "歌 - 手 (2).m4a")
        assertNull(Names.resolveFileName("歌 - 手.m4a", existing, SameNamePolicy.SKIP))
        assertEquals("歌 - 手.m4a",
            Names.resolveFileName("歌 - 手.m4a", existing, SameNamePolicy.OVERWRITE))
        assertEquals("歌 - 手 (3).m4a",
            Names.resolveFileName("歌 - 手.m4a", existing, SameNamePolicy.RENAME))
        assertEquals("新歌.m4a",
            Names.resolveFileName("新歌.m4a", existing, SameNamePolicy.SKIP))
        // 大小写不敏感
        assertNull(Names.resolveFileName("SONG.m4a", setOf("song.m4a"), SameNamePolicy.SKIP))
    }
}

class SmbUrlParserTest {
    @Test fun basic() {
        val cfg = SmbUrlParser.parse("smb://192.168.1.10/歌单/歌单1")
        assertNotNull(cfg)
        assertEquals("192.168.1.10", cfg!!.host)
        assertEquals(445, cfg.port)
        assertEquals("歌单", cfg.share)
        assertEquals("歌单1", cfg.dirPath)
    }

    @Test fun withUserPasswordPortDomain() {
        val cfg = SmbUrlParser.parse("smb://WORKGROUP;zhangsan:p%40ss@nas.local:1445/music/a/b")
        assertNotNull(cfg)
        assertEquals("WORKGROUP", cfg!!.domain)
        assertEquals("zhangsan", cfg.username)
        assertEquals("p@ss", cfg.password)
        assertEquals("nas.local", cfg.host)
        assertEquals(1445, cfg.port)
        assertEquals("music", cfg.share)
        assertEquals("a/b", cfg.dirPath)
    }

    @Test fun invalid() {
        assertNull(SmbUrlParser.parse("http://example.com/share"))
        assertNull(SmbUrlParser.parse("smb://"))
        assertNull(SmbUrlParser.parse("随便一段话"))
    }

    @Test fun pathJoining() {
        assertEquals("歌单1\\歌.m4a", SmbClient.toSmbPath("歌单1/歌.m4a"))
        assertEquals("", SmbClient.toSmbPath("/"))
        assertEquals("a/b.m4a", SmbClient.join("a", "b.m4a"))
        assertEquals("b.m4a", SmbClient.join("", "b.m4a"))
    }
}

class SmbErrorsTest {
    @Test fun humanMessages() {
        assertTrue(SmbErrors.map(UnknownHostException("x")).message.contains("地址"))
        assertTrue(SmbErrors.map(SocketTimeoutException("x")).message.contains("Wi-Fi"))
        assertTrue(SmbErrors.map(ConnectException("refused")).message.contains("连不上"))
        assertTrue(
            SmbErrors.map(RuntimeException("STATUS_LOGON_FAILURE (0xc000006d)"))
                .message.contains("密码")
        )
        assertTrue(
            SmbErrors.map(RuntimeException("STATUS_BAD_NETWORK_NAME")).message.contains("共享")
        )
        assertTrue(
            SmbErrors.map(RuntimeException("STATUS_ACCESS_DENIED")).message.contains("权限")
        )
        assertTrue(
            SmbErrors.map(RuntimeException("STATUS_OBJECT_PATH_NOT_FOUND"))
                .message.contains("文件夹")
        )
    }
}
