package io.github.becomeillusory.fanqiemusic.core

/**
 * 从整段分享文案里提取全部番茄分享链接。
 * 支持短链 m.novelfm.com/s/<code> 与直接的落地页链接 m.changdunovel.com/...，
 * 一次粘贴多首时按出现顺序去重返回。
 */
object ShareLinkExtractor {
    private val shortLink = Regex("""https?://m\.novelfm\.com/s/[A-Za-z0-9_-]+/?""")
    private val landingLink = Regex("""https?://m\.changdunovel\.com/[^\s"'<>，。；、）】]+""")

    fun extract(text: String?): List<String> {
        if (text.isNullOrBlank()) return emptyList()
        val found = mutableListOf<Pair<Int, String>>()
        shortLink.findAll(text).forEach { m ->
            var url = m.value
            if (!url.endsWith("/")) url += "/"
            found += m.range.first to url
        }
        landingLink.findAll(text).forEach { m ->
            // 去掉文案里可能粘连的尾部标点
            val url = m.value.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '}', '。')
            found += m.range.first to url
        }
        return found.sortedBy { it.first }.map { it.second }.distinct()
    }

    fun containsLink(text: String?): Boolean = extract(text).isNotEmpty()
}
