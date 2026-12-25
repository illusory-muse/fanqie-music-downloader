package io.github.becomeillusory.fanqiemusic.core

import java.net.URLDecoder

/**
 * 解析 smb://[域;]用户[:密码]@主机[:端口]/共享名/子目录 形式的地址，
 * 供「高级」设置里粘贴使用。解析失败返回 null。
 */
object SmbUrlParser {
    fun parse(raw: String): SmbConfig? {
        val text = raw.trim()
        if (!text.lowercase().startsWith("smb://")) return null
        var rest = text.substring(6)
        if (rest.isBlank()) return null

        var username = ""
        var password = ""
        var domain = ""
        val at = rest.lastIndexOf('@')
        if (at >= 0) {
            val userInfo = rest.substring(0, at)
            rest = rest.substring(at + 1)
            val semi = userInfo.indexOf(';')
            val userPart = if (semi >= 0) {
                domain = decode(userInfo.substring(0, semi))
                userInfo.substring(semi + 1)
            } else userInfo
            val colon = userPart.indexOf(':')
            if (colon >= 0) {
                username = decode(userPart.substring(0, colon))
                password = decode(userPart.substring(colon + 1))
            } else {
                username = decode(userPart)
            }
        }

        val slash = rest.indexOf('/')
        val authority = if (slash >= 0) rest.substring(0, slash) else rest
        val path = if (slash >= 0) rest.substring(slash + 1) else ""
        if (authority.isBlank()) return null

        var host = authority
        var port = 445
        // IPv6 字面量 [::1]:445
        if (authority.startsWith("[")) {
            val close = authority.indexOf(']')
            if (close < 0) return null
            host = authority.substring(1, close)
            val tail = authority.substring(close + 1)
            if (tail.startsWith(":")) port = tail.substring(1).toIntOrNull() ?: return null
        } else {
            val colon = authority.lastIndexOf(':')
            if (colon > 0) {
                port = authority.substring(colon + 1).toIntOrNull() ?: return null
                host = authority.substring(0, colon)
            }
        }
        if (host.isBlank() || port !in 1..65535) return null

        val segments = path.split('/').filter { it.isNotBlank() }.map { decode(it) }
        val share = segments.firstOrNull() ?: ""
        val dir = segments.drop(1).joinToString("/")
        return SmbConfig(
            host = host, port = port, share = share,
            username = username, password = password, domain = domain, dirPath = dir,
        )
    }

    private fun decode(s: String): String =
        try { URLDecoder.decode(s, "UTF-8") } catch (_: Exception) { s }
}
