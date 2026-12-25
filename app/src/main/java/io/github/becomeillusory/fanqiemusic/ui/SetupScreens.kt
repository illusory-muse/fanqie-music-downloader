package io.github.becomeillusory.fanqiemusic.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import io.github.becomeillusory.fanqiemusic.core.SameNamePolicy
import io.github.becomeillusory.fanqiemusic.core.SaveTargetKind
import io.github.becomeillusory.fanqiemusic.core.SmbConfig
import io.github.becomeillusory.fanqiemusic.core.SmbUrlParser
import io.github.becomeillusory.fanqiemusic.data.SettingsStore
import io.github.becomeillusory.fanqiemusic.smb.SmbClient
import io.github.becomeillusory.fanqiemusic.smb.SmbEntry
import io.github.becomeillusory.fanqiemusic.smb.SmbErrors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
private fun ScreenScaffold(
    title: String,
    onBack: () -> Unit,
    content: @Composable () -> Unit,
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack, modifier = Modifier.heightIn(min = 56.dp)) {
                Text("‹ 返回", style = MaterialTheme.typography.labelLarge)
            }
        }
        Text(title, style = MaterialTheme.typography.headlineMedium)
        content()
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun LabeledField(
    label: String,
    hint: String?,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String = "",
    isPassword: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.titleMedium)
        if (hint != null) {
            Text(hint, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = {
                Text(placeholder, style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            },
            textStyle = MaterialTheme.typography.bodyLarge,
            singleLine = true,
            visualTransformation = if (isPassword) PasswordVisualTransformation()
            else androidx.compose.ui.text.input.VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
            modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
            shape = RoundedCornerShape(12.dp),
        )
    }
}

/** 首次向导第 1 步：连接家里的飞牛。 */
@Composable
fun WizardConnectScreen(
    settings: SettingsStore,
    onBack: () -> Unit,
    onConnected: () -> Unit,
    onUseLocalFolder: () -> Unit,
) {
    val existing = remember { settings.smb }
    var host by remember { mutableStateOf(existing.host) }
    var share by remember { mutableStateOf(existing.share) }
    var username by remember { mutableStateOf(existing.username) }
    var password by remember { mutableStateOf(existing.password) }
    var showAdvanced by remember { mutableStateOf(false) }
    var portText by remember { mutableStateOf(existing.port.toString()) }
    var domain by remember { mutableStateOf(existing.domain) }
    var smbUrl by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var errorDetail by remember { mutableStateOf<String?>(null) }
    var connecting by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    val localFolderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            settings.localTreeUri = uri.toString()
            settings.localTreeName =
                DocumentFile.fromTreeUri(context, uri)?.name ?: "手机文件夹"
            settings.targetKind = SaveTargetKind.LOCAL
            settings.setupDone = true
            onUseLocalFolder()
        }
    }

    ScreenScaffold(title = "第 1 步：连接家里的飞牛", onBack = onBack) {
        Text(
            "填好下面四项，点最下面的按钮。只需要设置这一次，以后下载歌曲会自动保存到飞牛里。",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        LabeledField(
            label = "飞牛的地址",
            hint = "在飞牛的设置里能看到，一般是一串数字，如 192.168.1.10。手机要和飞牛连同一个 Wi-Fi。",
            value = host, onValueChange = { host = it; error = null },
            placeholder = "如 192.168.1.10",
            keyboardType = KeyboardType.Uri,
        )
        LabeledField(
            label = "共享文件夹的名字",
            hint = "在飞牛的「文件共享」设置里能看到的名字，比如「歌单」。注意不是文件夹的完整路径，只填名字。",
            value = share, onValueChange = { share = it; error = null },
            placeholder = "如 歌单",
        )
        LabeledField(
            label = "飞牛账号",
            hint = "登录飞牛用的账号",
            value = username, onValueChange = { username = it; error = null },
            placeholder = "账号",
        )
        LabeledField(
            label = "飞牛密码",
            hint = "密码只保存在这部手机里，不会发给别人",
            value = password, onValueChange = { password = it; error = null },
            placeholder = "密码",
            isPassword = true,
            keyboardType = KeyboardType.Password,
        )

        TextButton(
            onClick = { showAdvanced = !showAdvanced },
            modifier = Modifier.heightIn(min = 56.dp),
        ) {
            Text(
                if (showAdvanced) "收起高级设置" else "高级设置（一般不用打开）",
                style = MaterialTheme.typography.labelMedium,
            )
        }
        if (showAdvanced) {
            LabeledField(
                label = "粘贴完整地址",
                hint = "如果有人给了你 smb:// 开头的地址，粘贴到这里会自动填好上面的内容",
                value = smbUrl,
                onValueChange = { text ->
                    smbUrl = text
                    SmbUrlParser.parse(text)?.let { parsed ->
                        host = parsed.host
                        if (parsed.share.isNotBlank()) share = parsed.share
                        if (parsed.username.isNotBlank()) username = parsed.username
                        if (parsed.password.isNotBlank()) password = parsed.password
                        domain = parsed.domain
                        portText = parsed.port.toString()
                    }
                },
                placeholder = "smb://…",
                keyboardType = KeyboardType.Uri,
            )
            LabeledField(
                label = "端口", hint = "一般是 445，不用改",
                value = portText, onValueChange = { portText = it },
                keyboardType = KeyboardType.Number,
            )
            LabeledField(
                label = "域", hint = "一般不用填",
                value = domain, onValueChange = { domain = it },
            )
        }

        if (error != null) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(error!!, style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.error)
                    if (!errorDetail.isNullOrBlank()) {
                        Text(errorDetail!!, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        if (connecting) {
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                CircularProgressIndicator()
                Text("正在连接飞牛，请稍等…", style = MaterialTheme.typography.bodyLarge)
            }
        }

        BigPrimaryButton(
            text = if (connecting) "正在连接…" else "下一步：选保存文件夹",
            enabled = !connecting,
            onClick = {
                when {
                    host.isBlank() -> error = "请先填写飞牛的地址"
                    share.isBlank() -> error = "请先填写共享文件夹的名字"
                    else -> {
                        connecting = true
                        error = null
                        errorDetail = null
                        val config = SmbConfig(
                            host = host.trim(),
                            port = portText.toIntOrNull() ?: 445,
                            share = share.trim().trim('/'),
                            username = username.trim(),
                            password = password,
                            domain = domain.trim(),
                            dirPath = existing.dirPath,
                        )
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    SmbClient(config).testConnection()
                                }
                                settings.smb = config
                                connecting = false
                                onConnected()
                            } catch (e: Exception) {
                                val human = SmbErrors.map(e)
                                error = human.message
                                errorDetail = human.detail
                                connecting = false
                            }
                        }
                    }
                }
            },
        )
        BigSecondaryButton("先保存到手机文件夹", onClick = { localFolderPicker.launch(null) })
    }
}

/** 浏览飞牛共享里的文件夹，选中保存位置。 */
@Composable
fun FolderBrowserScreen(
    settings: SettingsStore,
    title: String,
    chooseButtonText: String,
    onBack: () -> Unit,
    onChosen: (String) -> Unit,
) {
    val config = remember { settings.smb }
    var currentDir by remember { mutableStateOf(config.dirPath) }
    var entries by remember { mutableStateOf<List<SmbEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var errorDetail by remember { mutableStateOf<String?>(null) }
    var showNewFolder by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }
    var reloadKey by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(currentDir, reloadKey) {
        loading = true
        error = null
        try {
            entries = withContext(Dispatchers.IO) {
                SmbClient(config).listDirectories(currentDir)
            }
        } catch (e: Exception) {
            val human = SmbErrors.map(e)
            error = human.message
            errorDetail = human.detail
            entries = emptyList()
        }
        loading = false
    }

    val currentName = currentDir.trim('/').substringAfterLast('/')
        .ifBlank { config.share }

    ScreenScaffold(title = title, onBack = onBack) {
        Text(
            "现在在「$currentName」里面。点一个文件夹可以进去，选好后点最下面的按钮。",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (currentDir.isNotBlank()) {
            BigSecondaryButton("‹ 回到上一层", onClick = {
                currentDir = currentDir.trim('/').substringBeforeLast('/', "")
            })
        }

        if (loading) {
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                CircularProgressIndicator()
                Text("正在打开文件夹…", style = MaterialTheme.typography.bodyLarge)
            }
        }
        if (error != null) {
            Text(error!!, style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.error)
            if (!errorDetail.isNullOrBlank()) {
                Text(errorDetail!!, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            BigSecondaryButton("再试一次", onClick = { reloadKey++ })
        }
        if (!loading && error == null && entries.isEmpty()) {
            Text("这个文件夹里面没有其他文件夹了，可以直接保存在这里。",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        entries.forEach { entry ->
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                ),
                modifier = Modifier.fillMaxWidth().clickable {
                    currentDir = if (currentDir.isBlank()) entry.name
                    else currentDir.trim('/') + "/" + entry.name
                },
            ) {
                Row(
                    Modifier.padding(horizontal = 18.dp, vertical = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("📁  ${entry.name}", style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f))
                    Text("›", style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        BigSecondaryButton("新建一个文件夹", onClick = {
            newFolderName = ""
            showNewFolder = true
        })
        BigPrimaryButton(chooseButtonText, onClick = { onChosen(currentDir) })
        Text(
            "歌曲会保存到「$currentName」",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    if (showNewFolder) {
        AlertDialog(
            onDismissRequest = { showNewFolder = false },
            title = { Text("新建文件夹", style = MaterialTheme.typography.titleLarge) },
            text = {
                OutlinedTextField(
                    value = newFolderName,
                    onValueChange = { newFolderName = it },
                    placeholder = {
                        Text("如 歌单1", style = MaterialTheme.typography.bodyLarge)
                    },
                    textStyle = MaterialTheme.typography.bodyLarge,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = newFolderName.isNotBlank(),
                    onClick = {
                        val name = newFolderName.trim()
                        val target = if (currentDir.isBlank()) name
                        else currentDir.trim('/') + "/" + name
                        showNewFolder = false
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    SmbClient(config).createDirectory(target)
                                }
                                currentDir = target
                            } catch (e: Exception) {
                                val human = SmbErrors.map(e)
                                error = human.message
                                errorDetail = human.detail
                            }
                        }
                    },
                    modifier = Modifier.heightIn(min = 56.dp),
                ) { Text("建好并进去", style = MaterialTheme.typography.labelLarge) }
            },
            dismissButton = {
                TextButton(
                    onClick = { showNewFolder = false },
                    modifier = Modifier.heightIn(min = 56.dp),
                ) { Text("取消", style = MaterialTheme.typography.labelLarge) }
            },
        )
    }
}

/** 设置页：只留保存位置、连接信息、同名歌曲怎么办。 */
@Composable
fun SettingsScreen(
    settings: SettingsStore,
    onBack: () -> Unit,
    onEditConnection: () -> Unit,
    onChangeFolder: () -> Unit,
    onSettingsChanged: () -> Unit,
) {
    val context = LocalContext.current
    var refresh by remember { mutableStateOf(0) }
    val localFolderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            settings.localTreeUri = uri.toString()
            settings.localTreeName =
                DocumentFile.fromTreeUri(context, uri)?.name ?: "手机文件夹"
            settings.targetKind = SaveTargetKind.LOCAL
            settings.setupDone = true
            refresh++
            onSettingsChanged()
        }
    }

    ScreenScaffold(title = "设置", onBack = onBack) {
        // 保存位置
        Text("歌曲保存到哪里", style = MaterialTheme.typography.titleLarge)
        val saveText = remember(refresh) {
            when (settings.targetKind) {
                SaveTargetKind.SMB ->
                    if (settings.smb.isConfigured) "飞牛的「${settings.smb.displayDir}」"
                    else "还没设置"
                SaveTargetKind.LOCAL -> "手机的「${settings.localTreeName}」"
            }
        }
        Text(saveText, style = MaterialTheme.typography.bodyLarge)
        BigSecondaryButton("换一个飞牛文件夹", onClick = onChangeFolder)
        BigSecondaryButton("改成保存到手机文件夹", onClick = { localFolderPicker.launch(null) })

        Spacer(Modifier.height(8.dp))
        Text("飞牛连接", style = MaterialTheme.typography.titleLarge)
        val cfg = settings.smb
        Text(
            if (cfg.isConfigured) "地址 ${cfg.host}，共享文件夹「${cfg.share}」"
            else "还没有连接飞牛",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        BigSecondaryButton(
            if (cfg.isConfigured) "修改连接信息" else "连接飞牛",
            onClick = onEditConnection,
        )

        Spacer(Modifier.height(8.dp))
        Text("已经有同一首歌时怎么办", style = MaterialTheme.typography.titleLarge)
        var policy by remember { mutableStateOf(settings.sameNamePolicy) }
        listOf(
            SameNamePolicy.SKIP to "跳过，不重复保存（推荐）",
            SameNamePolicy.OVERWRITE to "用新下载的覆盖旧的",
        ).forEach { (value, label) ->
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                ),
                modifier = Modifier.fillMaxWidth().clickable {
                    policy = value
                    settings.sameNamePolicy = value
                    onSettingsChanged()
                },
            ) {
                Row(
                    Modifier.padding(horizontal = 14.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = policy == value, onClick = {
                        policy = value
                        settings.sameNamePolicy = value
                        onSettingsChanged()
                    })
                    Text(label, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}
