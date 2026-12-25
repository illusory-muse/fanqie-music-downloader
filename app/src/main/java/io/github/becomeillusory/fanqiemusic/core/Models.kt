package io.github.becomeillusory.fanqiemusic.core

/** 一首已解析出的歌曲信息（直链仅在内存中使用，不落盘、不打日志）。 */
data class SongInfo(
    val title: String,
    val artist: String,
    val album: String,
    val coverUrl: String?,
    val mainUrl: String,
    val backUrl: String?,
    val lyric: String?,
)

enum class SameNamePolicy { SKIP, OVERWRITE, RENAME }

enum class SaveTargetKind { SMB, LOCAL }

data class SmbConfig(
    val host: String = "",
    val port: Int = 445,
    val share: String = "",
    val username: String = "",
    val password: String = "",
    val domain: String = "",
    /** 共享内的相对目录，用 / 分隔，空表示共享根目录。 */
    val dirPath: String = "",
) {
    val isConfigured: Boolean get() = host.isNotBlank() && share.isNotBlank()
    /** 给用户看的保存位置，如「歌单1」或「音乐/歌单1」。 */
    val displayDir: String
        get() = dirPath.trim('/').ifBlank { share }
}
