package io.github.becomeillusory.fanqiemusic.core

import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * 分享链接解析与音频下载。
 * 短链手动跟随 302 拿落地页，再抓落地页解析歌曲信息；
 * 直链只在内存里用，不写日志、不落盘。
 */
class FanqieResolver(
    private val client: OkHttpClient = defaultClient(),
) {
    companion object {
        const val UA =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8 Build/UQ1A.240105.004; wv) " +
                "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/120.0.0.0 Mobile Safari/537.36"

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()

        fun downloadClient(): OkHttpClient = OkHttpClient.Builder()
            .followRedirects(true)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    private fun request(url: String): Request = Request.Builder()
        .url(url)
        .header("User-Agent", UA)
        .header("Accept-Language", "zh-CN,zh;q=0.9")
        .build()

    /** 解析一个分享链接（短链或落地页链接）为歌曲信息，失败抛 ResolveException（人话）。 */
    suspend fun resolve(link: String): SongInfo {
        var lastError: Exception? = null
        repeat(3) { attempt ->
            try {
                val landing = if (link.contains("m.changdunovel.com")) link else resolveShortLink(link)
                val html = fetchText(landing)
                return RouterDataParser.parseSong(html)
            } catch (e: ResolveException) {
                throw e
            } catch (e: DirectHtmlException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                if (attempt < 2) delay(1200L * (attempt + 1))
            }
        }
        throw ResolveException("网络不太顺，歌曲信息没打开，请检查网络后再试一次", lastError)
    }

    private fun resolveShortLink(shortUrl: String): String {
        client.newCall(request(shortUrl)).execute().use { resp ->
            if (resp.code in 301..308) {
                val location = resp.header("Location")
                if (!location.isNullOrBlank()) return location
                throw ResolveException("这个分享链接已经失效了，请重新分享一次")
            }
            if (resp.isSuccessful) {
                // 少数情况下短链直接返回落地页内容
                val body = resp.body?.string().orEmpty()
                if (body.contains("_ROUTER_DATA")) {
                    // 用 data: 形式不方便，改为把 HTML 交给调用方处理不可行；
                    // 这里直接解析并通过异常通道不合适，故要求走落地页。
                    throw DirectHtmlException(body)
                }
            }
            throw ResolveException("这个分享链接已经失效了，请重新分享一次")
        }
    }

    private class DirectHtmlException(val html: String) : Exception()

    private fun fetchText(url: String): String {
        // 落地页可能再跳一次，手动跟随最多 3 次
        var current = url
        repeat(4) {
            client.newCall(request(current)).execute().use { resp ->
                when {
                    resp.code in 301..308 -> {
                        current = resp.header("Location")
                            ?: throw ResolveException("这个分享链接已经失效了，请重新分享一次")
                    }
                    resp.isSuccessful -> return resp.body?.string().orEmpty()
                    else -> throw IOException("HTTP ${resp.code}")
                }
            }
        }
        throw ResolveException("这个分享链接已经失效了，请重新分享一次")
    }

    /** resolve 的包装：处理短链直接返回 HTML 的情况。 */
    suspend fun resolveSong(link: String): SongInfo = try {
        resolve(link)
    } catch (e: DirectHtmlException) {
        RouterDataParser.parseSong(e.html)
    }

    /**
     * 下载音频到临时文件，回调进度（已下载字节, 总字节，-1 表示未知）。
     * main_url 失败自动回退 back_url。返回文件大小。
     */
    suspend fun downloadAudio(
        song: SongInfo,
        dest: File,
        isCancelled: () -> Boolean,
        onProgress: (downloaded: Long, total: Long) -> Unit,
    ): Long {
        val urls = listOfNotNull(song.mainUrl, song.backUrl).distinct()
        var lastError: Exception? = null
        for (url in urls) {
            repeat(2) { attempt ->
                try {
                    return downloadOnce(url, dest, isCancelled, onProgress)
                } catch (e: CancelledException) {
                    throw e
                } catch (e: Exception) {
                    lastError = e
                    dest.delete()
                    if (attempt == 0) delay(1500)
                }
            }
        }
        throw ResolveException("歌曲下载失败，请检查网络后再试一次", lastError)
    }

    class CancelledException : Exception("cancelled")

    /** 下载用客户端：跟随重定向、读超时更长，其余配置与解析客户端一致。 */
    private val dlClient: OkHttpClient = client.newBuilder()
        .followRedirects(true)
        .followSslRedirects(true)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private fun downloadOnce(
        url: String,
        dest: File,
        isCancelled: () -> Boolean,
        onProgress: (Long, Long) -> Unit,
    ): Long {
        val dl = dlClient
        val req = Request.Builder().url(url)
            .header("User-Agent", UA)
            .header("Accept", "*/*")
            .build()
        dl.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            val body = resp.body ?: throw IOException("empty body")
            val total = body.contentLength()
            var downloaded = 0L
            body.byteStream().use { input ->
                dest.outputStream().use { output ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        if (isCancelled()) throw CancelledException()
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        downloaded += n
                        onProgress(downloaded, total)
                    }
                }
            }
            if (downloaded == 0L) throw IOException("empty file")
            return downloaded
        }
    }

    /** 下载封面图字节；失败返回 null（封面不重要，不挡下载）。 */
    fun downloadCover(url: String?): ByteArray? {
        if (url.isNullOrBlank()) return null
        return try {
            dlClient.newCall(request(url)).execute().use { resp ->
                if (!resp.isSuccessful) null else resp.body?.bytes()?.takeIf { it.isNotEmpty() }
            }
        } catch (_: Exception) {
            null
        }
    }
}
