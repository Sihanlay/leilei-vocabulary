package com.leilei.vocabulary.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.leilei.vocabulary.R
import com.leilei.vocabulary.data.ApiClient
import com.leilei.vocabulary.data.ApiException
import com.leilei.vocabulary.data.AppPreferences
import com.leilei.vocabulary.model.AppVersionInfo
import com.leilei.vocabulary.model.Familiarity
import com.leilei.vocabulary.model.Word
import com.leilei.vocabulary.model.WordCategory
import com.leilei.vocabulary.shortcut.FloatingShortcutService
import com.leilei.vocabulary.shortcut.QuickAddHelper
import com.leilei.vocabulary.ui.theme.LeileiColors
import com.leilei.vocabulary.update.AppUpdater
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WordbookScreen(
    prefs: AppPreferences,
    apiClient: ApiClient,
    onSpeak: (String) -> Unit,
    onLoggedOut: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val isDark = isSystemInDarkTheme()
    val familiarColor = if (isDark) LeileiColors.DarkFamiliar else LeileiColors.LightFamiliar
    val unfamiliarColor = if (isDark) LeileiColors.DarkUnfamiliar else LeileiColors.LightUnfamiliar

    var words by remember { mutableStateOf<List<Word>>(emptyList()) }
    var categories by remember { mutableStateOf<List<WordCategory>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    var searchQuery by remember { mutableStateOf("") }
    var selectedFamiliarity by remember { mutableStateOf<Familiarity?>(null) }
    var selectedCategoryId by remember { mutableStateOf<String?>(null) }

    var selectedWord by remember { mutableStateOf<Word?>(null) }
    var isStudying by remember { mutableStateOf(false) }
    var showingAddDialog by remember { mutableStateOf(false) }
    var showingShortcutDialog by remember { mutableStateOf(false) }
    var newWordText by remember { mutableStateOf("") }
    var floatingEnabled by remember { mutableStateOf(prefs.floatingButtonEnabled) }
    var availableUpdate by remember { mutableStateOf<AppVersionInfo?>(null) }
    var downloadingUpdate by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableStateOf(0f) }

    fun checkForUpdates(manual: Boolean) {
        scope.launch {
            try {
                val remote = apiClient.fetchLatestAppVersion()
                val localCode = AppUpdater.currentVersionCode(context)
                if (remote.versionCode > localCode && remote.downloadUrl.isNotBlank()) {
                    availableUpdate = remote
                } else if (manual) {
                    Toast.makeText(
                        context,
                        "已是最新版本 (${AppUpdater.currentVersionName(context)})",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            } catch (e: Exception) {
                if (manual) {
                    Toast.makeText(context, "检查更新失败：${e.message ?: "网络错误"}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun refresh(showLoading: Boolean = true) {
        scope.launch {
            if (showLoading) {
                loading = true
            }
            errorMessage = null
            try {
                val payload = apiClient.fetchWordbook()
                words = payload.words
                categories = payload.categories
                selectedWord = selectedWord?.let { cur -> payload.words.firstOrNull { it.id == cur.id } }
            } catch (e: ApiException) {
                if (e.statusCode == 401) {
                    onLoggedOut()
                } else {
                    errorMessage = e.message
                }
            } catch (e: Exception) {
                errorMessage = e.message ?: "加载失败"
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(Unit) {
        checkForUpdates(manual = false)
        if (prefs.floatingButtonEnabled && Settings.canDrawOverlays(context)) {
            FloatingShortcutService.start(context)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refresh(showLoading = words.isEmpty())
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(Unit) {
        QuickAddHelper.wordSavedEvents.collect {
            refresh(showLoading = false)
        }
    }

    val filteredWords = remember(words, searchQuery, selectedFamiliarity, selectedCategoryId) {
        val q = searchQuery.trim()
        words.filter { word ->
            (selectedFamiliarity == null || word.familiarity == selectedFamiliarity) &&
                (selectedCategoryId == null || word.categoryId == selectedCategoryId) &&
                (q.isEmpty() || word.text.contains(q, ignoreCase = true))
        }
    }

    if (isStudying) {
        StudyScreen(
            initialWords = filteredWords,
            title = selectedFamiliarity?.title ?: "全部单词",
            apiClient = apiClient,
            onSpeak = onSpeak,
            onWordUpdated = { updated ->
                words = words.map { if (it.id == updated.id) updated else it }
            },
            onClose = { isStudying = false }
        )
        return
    }

    selectedWord?.let { word ->
        WordDetailScreen(
            word = word,
            categories = categories,
            apiClient = apiClient,
            onSpeak = onSpeak,
            onWordUpdated = { updated ->
                words = words.map { if (it.id == updated.id) updated else it }
                selectedWord = updated
            },
            onWordDeleted = { deletedId ->
                words = words.filterNot { it.id == deletedId }
                selectedWord = null
            },
            onBack = { selectedWord = null }
        )
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Image(
                        painter = painterResource(id = R.drawable.app_logo),
                        contentDescription = "累累单词本",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                    )
                },
                actions = {
                    IconButton(onClick = { isStudying = true }, enabled = filteredWords.isNotEmpty()) {
                        Icon(Icons.Default.Style, contentDescription = "背单词")
                    }
                    IconButton(onClick = { showingShortcutDialog = true }) {
                        Icon(Icons.Default.Bolt, contentDescription = "快捷添加设置")
                    }
                    IconButton(onClick = { refresh() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "刷新")
                    }
                    IconButton(onClick = {
                        prefs.clearSession()
                        FloatingShortcutService.stop(context)
                        onLoggedOut()
                    }) {
                        Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = "退出登录")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = {
                newWordText = ""
                showingAddDialog = true
            }) {
                Icon(Icons.Default.Add, contentDescription = "添加单词")
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("搜索单词或短语") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Default.Close, contentDescription = "清除")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedFamiliarity == null && selectedCategoryId == null,
                    onClick = {
                        selectedFamiliarity = null
                        selectedCategoryId = null
                    },
                    label = { Text("全部 (${words.size})") }
                )
                Familiarity.entries.forEach { fam ->
                    FilterChip(
                        selected = selectedFamiliarity == fam,
                        onClick = { selectedFamiliarity = if (selectedFamiliarity == fam) null else fam },
                        label = { Text(fam.title) }
                    )
                }
                categories.forEach { cat ->
                    FilterChip(
                        selected = selectedCategoryId == cat.id,
                        onClick = { selectedCategoryId = if (selectedCategoryId == cat.id) null else cat.id },
                        label = { Text(cat.name) }
                    )
                }
            }

            if (!errorMessage.isNullOrBlank()) {
                Text(
                    text = errorMessage!!,
                    color = MaterialTheme.colorScheme.error,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
            }

            if (loading) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else if (filteredWords.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Text("还没有符合条件的单词", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "点击右下角 + 添加，或在浏览器/其他 App 划词选择「添加到累累单词本」，或开启悬浮快捷按钮复制后一键收藏。",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(filteredWords, key = { it.id }) { word ->
                        val statusColor = when (word.familiarity) {
                            Familiarity.FAMILIAR -> familiarColor
                            Familiarity.UNFAMILIAR -> unfamiliarColor
                            Familiarity.UNMARKED -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedWord = word },
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(
                                            text = word.text,
                                            fontSize = 19.sp,
                                            fontFamily = FontFamily.Serif,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val pron = word.explanation?.pronunciation.orEmpty()
                                        if (pron.isNotBlank()) {
                                            Text(pron, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                                        }
                                    }
                                    val meaning = word.explanation?.meanings?.firstOrNull()
                                    if (!meaning.isNullOrBlank()) {
                                        Text(
                                            text = meaning,
                                            fontSize = 13.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                Spacer(Modifier.width(8.dp))
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant
                                ) {
                                    Text(
                                        text = word.familiarity.title,
                                        fontSize = 11.sp,
                                        color = statusColor,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                                IconButton(onClick = { onSpeak(word.text) }) {
                                    Icon(Icons.Default.VolumeUp, contentDescription = "朗读", modifier = Modifier.size(20.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showingAddDialog) {
        AlertDialog(
            onDismissRequest = { showingAddDialog = false },
            title = { Text("添加单词") },
            text = {
                OutlinedTextField(
                    value = newWordText,
                    onValueChange = { newWordText = it },
                    label = { Text("单词或短语") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    enabled = newWordText.isNotBlank(),
                    onClick = {
                        val text = newWordText.trim()
                        showingAddDialog = false
                        scope.launch {
                            try {
                                val res = apiClient.addWord(text)
                                if (res.status == "added") {
                                    words = listOf(res.word) + words
                                    Toast.makeText(context, "已添加 ${res.word.text}", Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(context, "${res.word.text} 已在单词本中", Toast.LENGTH_SHORT).show()
                                }
                            } catch (e: Exception) {
                                Toast.makeText(context, e.message ?: "添加失败", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                ) { Text("添加") }
            },
            dismissButton = {
                TextButton(onClick = { showingAddDialog = false }) { Text("取消") }
            }
        )
    }

    if (showingShortcutDialog) {
        val versionName = AppUpdater.currentVersionName(context)
        val versionCode = AppUpdater.currentVersionCode(context)
        AlertDialog(
            onDismissRequest = { showingShortcutDialog = false },
            title = { Text("快捷添加与版本信息") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "1. 划词菜单：在浏览器或任意 App 长按选中单词，点击「添加到累累单词本」。\n" +
                            "2. 下拉快捷磁贴：在系统下拉控制中心添加「收藏剪贴板单词」，复制后下拉点一下即可收藏。\n" +
                            "3. 悬浮快捷按钮：开启后屏幕上显示可拖动图标，复制单词后点一下即刻收藏。",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("开启悬浮快捷按钮", fontWeight = FontWeight.Medium)
                        Switch(
                            checked = floatingEnabled,
                            onCheckedChange = { enable ->
                                if (enable && !Settings.canDrawOverlays(context)) {
                                    Toast.makeText(context, "请先授予「显示在其他应用上层」权限", Toast.LENGTH_LONG).show()
                                    val intent = Intent(
                                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                        Uri.parse("package:${context.packageName}")
                                    )
                                    context.startActivity(intent)
                                } else {
                                    floatingEnabled = enable
                                    prefs.floatingButtonEnabled = enable
                                    if (enable) {
                                        FloatingShortcutService.start(context)
                                    } else {
                                        FloatingShortcutService.stop(context)
                                    }
                                }
                            }
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text("版本信息", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Text("当前版本：v$versionName (Build $versionCode)", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            prefs.userEmail?.let {
                                Text("当前账号：$it", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            showingShortcutDialog = false
                            checkForUpdates(manual = true)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("检查新版本")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showingShortcutDialog = false }) { Text("完成") }
            }
        )
    }

    availableUpdate?.let { updateInfo ->
        AlertDialog(
            onDismissRequest = { if (!downloadingUpdate) availableUpdate = null },
            title = { Text("发现新版本 v${updateInfo.versionName}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        updateInfo.releaseNotes.ifBlank { "包含功能优化与问题修复。" },
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (downloadingUpdate) {
                        LinearProgressIndicator(
                            progress = { downloadProgress },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text("正在下载更新 ${(downloadProgress * 100).toInt()}%…", fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !downloadingUpdate,
                    onClick = {
                        downloadingUpdate = true
                        downloadProgress = 0f
                        scope.launch {
                            try {
                                val file = AppUpdater.downloadApk(
                                    context = context,
                                    serverBaseUrl = prefs.serverUrl,
                                    downloadUrl = updateInfo.downloadUrl,
                                    onProgress = { downloadProgress = it }
                                )
                                val started = AppUpdater.installApk(context, file)
                                if (!started) {
                                    Toast.makeText(context, "请先授予「安装未知应用」权限后重试", Toast.LENGTH_LONG).show()
                                } else {
                                    availableUpdate = null
                                }
                            } catch (e: Exception) {
                                Toast.makeText(context, e.message ?: "更新失败", Toast.LENGTH_LONG).show()
                            } finally {
                                downloadingUpdate = false
                            }
                        }
                    }
                ) {
                    Text(if (downloadingUpdate) "下载中…" else "立即更新")
                }
            },
            dismissButton = {
                if (!downloadingUpdate) {
                    TextButton(onClick = { availableUpdate = null }) { Text("稍后再说") }
                }
            }
        )
    }
}
