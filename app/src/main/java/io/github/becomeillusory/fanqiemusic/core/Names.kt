package io.github.becomeillusory.fanqiemusic.core

object Names {
    private val illegal = Regex("""[\\/:*?"<>|\r\n\t\u0000-\u001F]+""")

    /** 清洗文件名：去掉路径分隔符等非法字符，压缩空白，限长。 */
    fun sanitize(raw: String): String {
        var s = illegal.replace(raw, "_").trim().trim('.')
        s = s.replace(Regex("""\s+"""), " ")
        if (s.length > 120) s = s.take(120).trim()
        if (s.all { it == '_' || it == '.' || it == ' ' }) return "未命名歌曲"
        return s.ifBlank { "未命名歌曲" }
    }

    fun songBaseName(title: String, artist: String): String =
        sanitize(if (artist.isBlank()) title else "$title - $artist")

    /**
     * 同名策略：根据已存在文件名集合决定最终文件名。
     * 返回 null 表示跳过。
     */
    fun resolveFileName(
        desired: String,
        existing: Set<String>,
        policy: SameNamePolicy,
    ): String? {
        val lowerExisting = existing.map { it.lowercase() }.toSet()
        if (desired.lowercase() !in lowerExisting) return desired
        return when (policy) {
            SameNamePolicy.SKIP -> null
            SameNamePolicy.OVERWRITE -> desired
            SameNamePolicy.RENAME -> {
                val dot = desired.lastIndexOf('.')
                val stem = if (dot > 0) desired.substring(0, dot) else desired
                val ext = if (dot > 0) desired.substring(dot) else ""
                var i = 2
                while (true) {
                    val candidate = "$stem ($i)$ext"
                    if (candidate.lowercase() !in lowerExisting) return candidate
                    i++
                }
                @Suppress("UNREACHABLE_CODE") desired
            }
        }
    }
}
