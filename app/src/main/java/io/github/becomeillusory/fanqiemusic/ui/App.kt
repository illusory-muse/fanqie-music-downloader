package io.github.becomeillusory.fanqiemusic.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import io.github.becomeillusory.fanqiemusic.core.FanqieResolver
import io.github.becomeillusory.fanqiemusic.core.SaveTargetKind
import io.github.becomeillusory.fanqiemusic.core.ShareLinkExtractor
import io.github.becomeillusory.fanqiemusic.core.SongInfo
import io.github.becomeillusory.fanqiemusic.data.SettingsStore
import io.github.becomeillusory.fanqiemusic.download.DownloadManager
import io.github.becomeillusory.fanqiemusic.download.ItemStatus
import io.github.becomeillusory.fanqiemusic.download.QueueItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class Screen { HOME, WIZARD_CONNECT, WIZARD_FOLDER, SETTINGS, CHANGE_FOLDER }

@Composable
fun AppRoot(
    settings: SettingsStore,
    sharedText: String?,
    onSharedTextConsumed: () -> Unit,
) {
    var screen by remember { mutableStateOf(Screen.HOME) }
    var settingsVersion by remember { mutableIntStateOf(0) }
    var notice by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            notice = "没有通知权限也没关系，下载会在这个页面里显示进度"
        }
    }
    fun maybeAskNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // 从其他应用分享进来：直接入队下载
    LaunchedEffect(sharedText) {
        val text = sharedText ?: return@LaunchedEffect
        val links = ShareLinkExtractor.extract(text)
        if (links.isNotEmpty()) {
            maybeAskNotificationPermission()
            DownloadManager.enqueue(links)
            notice = "收到分享的歌曲，正在下载"
        } else {
            notice = "分享过来的文字里没有找到歌曲链接"
        }
        onSharedTextConsumed()
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        when (screen) {
            Screen.HOME -> HomeScreen(
                settings = settings,
                settingsVersion = settingsVersion,
                notice = notice,
                onNoticeShown = { notice = null },
                onStartDownload = { links ->
                    maybeAskNotificationPermission()
                    DownloadManager.enqueue(links)
                },
                onOpenSetup = { screen = Screen.WIZARD_CONNECT },
                onChangeFolder = {
                    screen = if (settings.smb.isConfigured) Screen.CHANGE_FOLDER
                    else Screen.WIZARD_CONNECT
                },
                onOpenSettings = { screen = Screen.SETTINGS },
            )
            Screen.WIZARD_CONNECT -> WizardConnectScreen(
                settings = settings,
                onBack = { screen = Screen.HOME },
                onConnected = {
                    settingsVersion++
                    screen = Screen.WIZARD_FOLDER
                },
                onUseLocalFolder = {
                    settingsVersion++
                    screen = Screen.HOME
                    notice = "好的，歌曲会保存到手机文件夹里"
                },
            )
            Screen.WIZARD_FOLDER -> FolderBrowserScreen(
                settings = settings,
                title = "第 2 步：选保存文件夹",
                chooseButtonText = "就保存在这里",
                onBack = { screen = Screen.WIZARD_CONNECT },
                onChosen = { dir ->
                    val cfg = settings.smb
                    settings.smb = cfg.copy(dirPath = dir)
                    settings.targetKind = SaveTargetKind.SMB
                    settings.setupDone = true
                    settingsVersion++
                    screen = Screen.HOME
                    notice = "设置好了，以后歌曲会保存到「${settings.smb.displayDir}」"
                },
            )
            Screen.CHANGE_FOLDER -> FolderBrowserScreen(
                settings = settings,
                title = "换一个保存文件夹",
                chooseButtonText = "就保存在这里",
                onBack = { screen = Screen.HOME },
                onChosen = { dir ->
                    settings.smb = settings.smb.copy(dirPath = dir)
                    settings.targetKind = SaveTargetKind.SMB
                    settings.setupDone = true
                    settingsVersion++
                    screen = Screen.HOME
                    notice = "好的，以后歌曲会保存到「${settings.smb.displayDir}」"
                },
            )
            Screen.SETTINGS -> SettingsScreen(
                settings = settings,
                onBack = { screen = Screen.HOME },
                onEditConnection = { screen = Screen.WIZARD_CONNECT },
                onChangeFolder = {
                    screen = if (settings.smb.isConfigured) Screen.CHANGE_FOLDER
                    else Screen.WIZARD_CONNECT
                },
                onSettingsChanged = { settingsVersion++ },
            )
        }
    }
}

@Composable
private fun HomeScreen(
    settings: SettingsStore,
    settingsVersion: Int,
    notice: String?,
    onNoticeShown: () -> Unit,
    onStartDownload: (List<String>) -> Unit,
    onOpenSetup: () -> Unit,
    onChangeFolder: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    val items by DownloadManager.items.collectAsState()
    var input by remember { mutableStateOf("") }
    var inputError by remember { mutableStateOf<String?>(null) }

    // 回到前台时检查剪贴板，发现分享链接就弹大卡片
    var resumeCount by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeCount++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var clipboardLinks by remember { mutableStateOf<List<String>>(emptyList()) }
    var dismissedClipboard by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(resumeCount) {
        val text = clipboard.getText()?.text
        val links = ShareLinkExtractor.extract(text)
        clipboardLinks = if (links.isNotEmpty() && links.first() != dismissedClipboard) links
        else emptyList()
    }

    val saveToText = remember(settingsVersion, items.size) {
        when (settings.targetKind) {
            SaveTargetKind.SMB ->
                if (settings.smb.isConfigured) settings.smb.displayDir else null
            SaveTargetKind.LOCAL ->
                settings.localTreeName.ifBlank { null }
        }
    }
    val needsSetup = saveToText == null

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "下载歌曲",
                    style = MaterialTheme.typography.headlineLarge,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onOpenSettings, modifier = Modifier.heightIn(min = 56.dp)) {
                    Text("设置", style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        if (notice != null) {
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().clickable { onNoticeShown() },
                ) {
                    Text(
                        notice,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(18.dp),
                    )
                }
            }
        }

        if (needsSetup) {
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("第一次用，先连接家里的飞牛",
                            style = MaterialTheme.typography.titleLarge)
                        Text(
                            "连接好以后，下载的歌曲会自动保存到飞牛里，只需要设置这一次。",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        BigPrimaryButton("开始连接飞牛", onClick = onOpenSetup)
                    }
                }
            }
        }

        if (clipboardLinks.isNotEmpty() && !needsSetup) {
            item {
                ClipboardSongCard(
                    link = clipboardLinks.first(),
                    count = clipboardLinks.size,
                    saveToText = saveToText ?: "",
                    onDownload = {
                        dismissedClipboard = clipboardLinks.first()
                        onStartDownload(clipboardLinks)
                        clipboardLinks = emptyList()
                    },
                    onDismiss = {
                        dismissedClipboard = clipboardLinks.first()
                        clipboardLinks = emptyList()
                    },
                )
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it; inputError = null },
                    placeholder = {
                        Text(
                            "把分享的文字粘贴到这里",
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    textStyle = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp),
                    shape = RoundedCornerShape(14.dp),
                )
                if (inputError != null) {
                    Text(
                        inputError!!,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                BigPrimaryButton("开始下载", onClick = {
                    val links = ShareLinkExtractor.extract(input)
                    if (links.isEmpty()) {
                        inputError = "这里面没有找到歌曲链接。" +
                            "请在番茄畅听或番茄音乐里点「分享」，把分享的文字复制过来粘贴。"
                    } else if (needsSetup) {
                        inputError = "请先连接飞牛，选好保存歌曲的文件夹"
                        onOpenSetup()
                    } else {
                        onStartDownload(links)
                        input = ""
                    }
                })
                BigSecondaryButton("从剪贴板粘贴", onClick = {
                    val text = clipboard.getText()?.text
                    if (text.isNullOrBlank()) {
                        inputError = "剪贴板里没有文字，请先复制分享的文字"
                    } else {
                        input = text
                        inputError = null
                    }
                })
            }
        }

        item {
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                ),
                modifier = Modifier.fillMaxWidth().clickable { onChangeFolder() },
            ) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        if (saveToText != null) "保存到：$saveToText" else "保存到：还没设置",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        "点这里可以换文件夹",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        if (items.isEmpty()) {
            item {
                Text(
                    "还没有下载过歌曲。\n在番茄畅听或番茄音乐里打开一首歌，点「分享」复制文字，回到这里粘贴，就能把歌保存到飞牛里。",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
        } else {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("下载记录", style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f))
                    if (items.any { !it.isActive }) {
                        TextButton(
                            onClick = { DownloadManager.clearFinished() },
                            modifier = Modifier.heightIn(min = 56.dp),
                        ) {
                            Text("清除记录", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
            items(items, key = { it.id }) { item ->
                QueueItemCard(item)
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun ClipboardSongCard(
    link: String,
    count: Int,
    saveToText: String,
    onDownload: () -> Unit,
    onDismiss: () -> Unit,
) {
    var song by remember(link) { mutableStateOf<SongInfo?>(null) }
    var loadFailed by remember(link) { mutableStateOf(false) }
    LaunchedEffect(link) {
        try {
            song = withContext(Dispatchers.IO) { FanqieResolver().resolveSong(link) }
        } catch (_: Exception) {
            loadFailed = true
        }
    }
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                if (count > 1) "发现 $count 首歌" else "发现一首歌",
                style = MaterialTheme.typography.titleLarge,
            )
            CoverImage(url = song?.coverUrl, size = 140.dp)
            when {
                song != null -> {
                    Text(song!!.title, style = MaterialTheme.typography.titleLarge)
                    if (song!!.artist.isNotBlank()) {
                        Text(song!!.artist, style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                loadFailed -> Text(
                    "歌曲信息没打开，点下面的按钮可以直接试着下载",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                else -> Text("正在打开歌曲…", style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (saveToText.isNotBlank()) {
                Text("下载好后会保存到「$saveToText」",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            BigPrimaryButton(
                if (count > 1) "下载这 $count 首歌" else "下载这首歌",
                onClick = onDownload,
            )
            BigSecondaryButton("不是这首，手动粘贴", onClick = onDismiss)
        }
    }
}

@Composable
private fun QueueItemCard(item: QueueItem) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CoverImage(url = item.song?.coverUrl, size = 76.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(item.displayTitle, style = MaterialTheme.typography.titleMedium)
                    if (item.displayArtist.isNotBlank()) {
                        Text(item.displayArtist, style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (item.song?.album?.isNotBlank() == true) {
                        Text("专辑《${item.song.album}》",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            when (item.status) {
                ItemStatus.WAITING -> Text("排队等待下载",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                ItemStatus.WORKING -> {
                    val percent = item.progress?.let { (it * 100).toInt() }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(item.phase, style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f))
                        if (percent != null) {
                            Text("$percent%", style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    if (item.progress != null) {
                        LinearProgressIndicator(
                            progress = { item.progress },
                            modifier = Modifier.fillMaxWidth().height(10.dp),
                            trackColor = MaterialTheme.colorScheme.outline,
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth().height(10.dp),
                            trackColor = MaterialTheme.colorScheme.outline,
                        )
                    }
                    if (item.targetDisplay.isNotBlank()) {
                        Text("下载好后会自动保存到「${item.targetDisplay}」",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                ItemStatus.DONE -> Text(
                    "✓ ${item.resultMessage ?: "下载完成"}",
                    style = MaterialTheme.typography.bodyLarge,
                    color = SuccessGreen,
                )
                ItemStatus.SKIPPED -> Text(
                    item.resultMessage ?: "已经有了，没有重复保存",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ItemStatus.FAILED -> {
                    Text(
                        item.resultMessage ?: "没成功，请再试一次",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.error,
                    )
                    if (!item.errorDetail.isNullOrBlank()) {
                        Text(item.errorDetail, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                ItemStatus.CANCELLED -> Text("已取消",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            when (item.status) {
                ItemStatus.WAITING, ItemStatus.WORKING -> {
                    BigSecondaryButton("取消下载", onClick = { DownloadManager.cancel(item.id) })
                }
                ItemStatus.FAILED, ItemStatus.CANCELLED -> {
                    BigPrimaryButton("再试一次", onClick = { DownloadManager.retry(item.id) })
                }
                else -> Unit
            }
        }
    }
}
