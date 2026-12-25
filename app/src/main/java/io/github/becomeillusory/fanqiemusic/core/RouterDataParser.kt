package io.github.becomeillusory.fanqiemusic.core

import org.json.JSONObject

class ResolveException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * 从分享落地页 HTML 中提取 window._ROUTER_DATA 的 SSR JSON，
 * 解析出歌曲信息。JSON 后面跟着 </script>，所以用括号配平扫描
 * 读出单个完整的 JSON 值（正确处理字符串内的括号与转义）。
 */
object RouterDataParser {

    fun parseSong(html: String): SongInfo {
        val marker = Regex("""_ROUTER_DATA\s*=\s*""").find(html)
            ?: throw ResolveException("这个链接打开后没有歌曲信息，可能已经失效了")
        val jsonText = extractJsonValue(html, marker.range.last + 1)
            ?: throw ResolveException("歌曲信息读取失败，请换一个分享链接再试")
        val root = try {
            JSONObject(jsonText)
        } catch (e: Exception) {
            throw ResolveException("歌曲信息读取失败，请换一个分享链接再试", e)
        }
        val loaderData = root.optJSONObject("loaderData")
            ?: throw ResolveException("这个链接里没有歌曲，可能已经失效了")
        var page = loaderData.optJSONObject("music-share_page")
        if (page == null) {
            val keys = loaderData.keys()
            while (keys.hasNext()) {
                val v = loaderData.optJSONObject(keys.next())
                if (v != null && v.has("pageData")) { page = v; break }
            }
        }
        val pageData = page?.optJSONObject("pageData")
            ?: throw ResolveException("这个链接里没有歌曲，可能已经失效了")

        val video = pageData.optJSONObject("video_info")
        val mainUrl = video?.optString("main_url").orEmpty()
        val backUrl = video?.optString("back_url").orEmpty()
        if (mainUrl.isBlank() && backUrl.isBlank()) {
            throw ResolveException("这首歌暂时下载不了，可能已经下架了")
        }
        val book = pageData.optJSONObject("api_book_info")
        val title = book?.optString("name").orEmpty().ifBlank { "未命名歌曲" }
        val artist = book?.optString("author").orEmpty()
        val album = book?.optJSONObject("common_book_info")
            ?.optString("album_title").orEmpty()
        val cover = book?.optString("audio_thumb_uri").orEmpty().ifBlank { null }
        val lyric = pageData.optString("lyric_info").ifBlank { null }
        return SongInfo(
            title = title,
            artist = artist,
            album = album,
            coverUrl = cover,
            mainUrl = mainUrl.ifBlank { backUrl },
            backUrl = backUrl.ifBlank { null },
            lyric = lyric,
        )
    }

    /** 从 start 处扫描出一个完整的 JSON 对象文本；找不到返回 null。 */
    fun extractJsonValue(text: String, start: Int): String? {
        var i = start
        while (i < text.length && text[i].isWhitespace()) i++
        if (i >= text.length || text[i] != '{') return null
        var depth = 0
        var inString = false
        var escaped = false
        var j = i
        while (j < text.length) {
            val c = text[j]
            if (inString) {
                when {
                    escaped -> escaped = false
                    c == '\\' -> escaped = true
                    c == '"' -> inString = false
                }
            } else {
                when (c) {
                    '"' -> inString = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) return text.substring(i, j + 1)
                    }
                }
            }
            j++
        }
        return null
    }
}
