package io.github.becomeillusory.fanqiemusic.download

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import io.github.becomeillusory.fanqiemusic.core.FanqieResolver
import io.github.becomeillusory.fanqiemusic.core.M4aTagger
import io.github.becomeillusory.fanqiemusic.core.Names
import io.github.becomeillusory.fanqiemusic.core.ResolveException
import io.github.becomeillusory.fanqiemusic.core.SaveTargetKind
import io.github.becomeillusory.fanqiemusic.core.SongInfo
import io.github.becomeillusory.fanqiemusic.data.SettingsStore
import io.github.becomeillusory.fanqiemusic.smb.SmbClient
import io.github.becomeillusory.fanqiemusic.smb.SmbErrors
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ItemStatus { WAITING, WORKING, DONE, SKIPPED, FAILED, CANCELLED }

data class QueueItem(
    val id: String = UUID.randomUUID().toString(),
    val link: String,
    val song: SongInfo? = null,
    val status: ItemStatus = ItemStatus.WAITING,
    /** 阶段文案，如「正在下载」「正在保存到歌单1」。 */
    val phase: String = "排队等待",
    val progress: Float? = null,
    /** 结果文案，如「已保存到歌单1」。 */
    val resultMessage: String? = null,
    val errorDetail: String? = null,
    val targetDisplay: String = "",
) {
    val displayTitle: String get() = song?.title ?: "正在打开歌曲…"
    val displayArtist: String get() = song?.artist ?: ""
    val isActive: Boolean get() = status == ItemStatus.WAITING || status == ItemStatus.WORKING
}

/**
 * 下载队列：逐首解析→下载→写标签封面→保存到飞牛或本地文件夹。
 * 前台服务负责保活与通知，这里负责全部业务状态。
 */
object DownloadManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val resolver = FanqieResolver()

    private val _items = MutableStateFlow<List<QueueItem>>(emptyList())
    val items: StateFlow<List<QueueItem>> = _items

    private var appContext: Context? = null
    private var worker: Job? = null
    private val cancelFlags = mutableMapOf<String, AtomicBoolean>()

    /** 通知更新回调，由前台服务注册。 */
    @Volatile var onStateChanged: (() -> Unit)? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    fun enqueue(links: List<String>) {
        if (links.isEmpty()) return
        val fresh = links.map { QueueItem(link = it) }
        _items.update { it + fresh }
        ensureWorker()
    }

    fun cancel(id: String) {
        cancelFlags[id]?.set(true)
        updateItem(id) {
            if (it.status == ItemStatus.WAITING) {
                it.copy(status = ItemStatus.CANCELLED, phase = "已取消", progress = null)
            } else it
        }
    }

    fun retry(id: String) {
        cancelFlags[id]?.set(false)
        updateItem(id) {
            it.copy(
                status = ItemStatus.WAITING, phase = "排队等待",
                progress = null, resultMessage = null, errorDetail = null,
            )
        }
        ensureWorker()
    }

    fun clearFinished() {
        _items.update { list -> list.filter { it.isActive } }
        notifyChanged()
    }

    val hasActive: Boolean get() = _items.value.any { it.isActive }
    val activeItem: QueueItem? get() = _items.value.firstOrNull { it.status == ItemStatus.WORKING }
        ?: _items.value.firstOrNull { it.status == ItemStatus.WAITING }

    private fun ensureWorker() {
        if (worker?.isActive == true) return
        appContext?.let { ctx ->
            ContextCompat.startForegroundService(
                ctx, Intent(ctx, DownloadService::class.java)
            )
        }
        worker = scope.launch {
            while (true) {
                val next = _items.value.firstOrNull { it.status == ItemStatus.WAITING } ?: break
                process(next.id)
            }
            notifyChanged()
        }
    }

    private suspend fun process(id: String) {
        val ctx = appContext ?: return
        val settings = SettingsStore(ctx)
        val flag = cancelFlags.getOrPut(id) { AtomicBoolean(false) }
        flag.set(false)
        val item = _items.value.firstOrNull { it.id == id } ?: return
        val targetDisplay = when (settings.targetKind) {
            SaveTargetKind.SMB -> settings.smb.displayDir
            SaveTargetKind.LOCAL -> settings.localTreeName.ifBlank { "手机文件夹" }
        }
        updateItem(id) {
            it.copy(status = ItemStatus.WORKING, phase = "正在打开歌曲", targetDisplay = targetDisplay)
        }

        var tempFile: File? = null
        var taggedFile: File? = null
        try {
            // 1) 解析
            val song = item.song ?: resolver.resolveSong(item.link)
            if (flag.get()) throw FanqieResolver.CancelledException()
            updateItem(id) { it.copy(song = song, phase = "正在下载", progress = 0f) }

            // 2) 下载到缓存
            tempFile = File(ctx.cacheDir, "dl_${id}.m4a")
            var lastPercent = -1
            resolver.downloadAudio(song, tempFile, { flag.get() }) { done, total ->
                if (total > 0) {
                    val percent = (done * 100 / total).toInt()
                    if (percent != lastPercent) {
                        lastPercent = percent
                        updateItem(id) { it.copy(progress = done.toFloat() / total) }
                    }
                }
            }
            if (flag.get()) throw FanqieResolver.CancelledException()

            // 3) 写标签与封面（失败保留原文件，不丢歌）
            updateItem(id) { it.copy(phase = "正在整理歌曲信息", progress = null) }
            val cover = withContext(Dispatchers.IO) { resolver.downloadCover(song.coverUrl) }
            taggedFile = File(ctx.cacheDir, "tagged_${id}.m4a")
            var tagNote: String? = null
            val fileToSave: File = try {
                M4aTagger.embed(tempFile, taggedFile, song.title, song.artist, song.album, cover)
                taggedFile
            } catch (e: Exception) {
                tagNote = "歌曲已保存，只是封面和信息没能写进去"
                tempFile
            }
            if (flag.get()) throw FanqieResolver.CancelledException()

            // 4) 保存到目标
            val baseName = Names.songBaseName(song.title, song.artist)
            val desiredName = "$baseName.m4a"
            updateItem(id) { it.copy(phase = "正在保存到$targetDisplay", progress = 0f) }
            val savedName = saveToTarget(
                ctx, settings, fileToSave, desiredName, song.lyric, flag,
            ) { done, total ->
                if (total > 0) updateItem(id) { it.copy(progress = done.toFloat() / total) }
            }

            if (savedName == null) {
                updateItem(id) {
                    it.copy(
                        status = ItemStatus.SKIPPED, phase = "已跳过", progress = null,
                        resultMessage = "「$targetDisplay」里已经有这首歌了，没有重复保存",
                    )
                }
            } else {
                updateItem(id) {
                    it.copy(
                        status = ItemStatus.DONE, phase = "下载完成", progress = null,
                        resultMessage = tagNote ?: "已保存到「$targetDisplay」",
                    )
                }
            }
        } catch (e: FanqieResolver.CancelledException) {
            updateItem(id) {
                it.copy(status = ItemStatus.CANCELLED, phase = "已取消", progress = null)
            }
        } catch (e: InterruptedException) {
            updateItem(id) {
                it.copy(status = ItemStatus.CANCELLED, phase = "已取消", progress = null)
            }
        } catch (e: ResolveException) {
            updateItem(id) {
                it.copy(
                    status = ItemStatus.FAILED, phase = "没成功", progress = null,
                    resultMessage = e.message, errorDetail = e.cause?.message,
                )
            }
        } catch (e: Exception) {
            val human = SmbErrors.map(e)
            updateItem(id) {
                it.copy(
                    status = ItemStatus.FAILED, phase = "没成功", progress = null,
                    resultMessage = human.message, errorDetail = human.detail,
                )
            }
        } finally {
            tempFile?.delete()
            taggedFile?.delete()
            notifyChanged()
        }
    }

    /** 返回实际保存的文件名；同名跳过时返回 null。 */
    private fun saveToTarget(
        ctx: Context,
        settings: SettingsStore,
        file: File,
        desiredName: String,
        lyric: String?,
        flag: AtomicBoolean,
        onProgress: (Long, Long) -> Unit,
    ): String? {
        return when (settings.targetKind) {
            SaveTargetKind.SMB -> {
                val config = settings.smb
                if (!config.isConfigured) {
                    throw ResolveException("还没有设置保存位置，请先点「保存到」连接飞牛并选好文件夹")
                }
                val client = SmbClient(config)
                val existing = client.existingNames(config.dirPath)
                val finalName = Names.resolveFileName(desiredName, existing, settings.sameNamePolicy)
                    ?: return null
                client.upload(file, config.dirPath, finalName, { flag.get() }, onProgress)
                if (!lyric.isNullOrBlank()) {
                    runCatching {
                        client.uploadText(
                            config.dirPath,
                            finalName.removeSuffix(".m4a") + ".lrc",
                            lyric,
                        )
                    }
                }
                finalName
            }
            SaveTargetKind.LOCAL -> {
                val uriText = settings.localTreeUri
                    ?: throw ResolveException("还没有选择保存文件夹，请先点「保存到」选一个手机文件夹")
                val tree = DocumentFile.fromTreeUri(ctx, Uri.parse(uriText))
                    ?: throw ResolveException("保存文件夹打不开了，请重新选择一个")
                if (!tree.canWrite()) {
                    throw ResolveException("这个文件夹不能写入，请重新选择一个保存文件夹")
                }
                val existing = tree.listFiles().mapNotNull { it.name }.toSet()
                val finalName = Names.resolveFileName(desiredName, existing, settings.sameNamePolicy)
                    ?: return null
                // 覆盖时先删旧文件，避免系统自动改名
                tree.findFile(finalName)?.delete()
                val doc = tree.createFile("audio/mp4", finalName)
                    ?: throw ResolveException("保存失败，请换一个文件夹再试")
                ctx.contentResolver.openOutputStream(doc.uri)?.use { out ->
                    val total = file.length()
                    var sent = 0L
                    file.inputStream().use { input ->
                        val buf = ByteArray(128 * 1024)
                        while (true) {
                            if (flag.get()) throw InterruptedException("cancelled")
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            sent += n
                            onProgress(sent, total)
                        }
                    }
                } ?: throw ResolveException("保存失败，请换一个文件夹再试")
                if (!lyric.isNullOrBlank()) {
                    runCatching {
                        val lrcName = finalName.removeSuffix(".m4a") + ".lrc"
                        tree.findFile(lrcName)?.delete()
                        tree.createFile("text/plain", lrcName)?.let { lrc ->
                            ctx.contentResolver.openOutputStream(lrc.uri)?.use {
                                it.write(lyric.toByteArray(Charsets.UTF_8))
                            }
                        }
                    }
                }
                finalName
            }
        }
    }

    private fun updateItem(id: String, transform: (QueueItem) -> QueueItem) {
        _items.update { list -> list.map { if (it.id == id) transform(it) else it } }
        notifyChanged()
    }

    private fun notifyChanged() {
        onStateChanged?.invoke()
    }
}
