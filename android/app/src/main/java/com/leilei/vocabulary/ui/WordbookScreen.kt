package com.leilei.vocabulary.ui

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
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
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import com.leilei.vocabulary.model.Passage
import com.leilei.vocabulary.model.Word
import com.leilei.vocabulary.model.WordCategory
import com.leilei.vocabulary.shortcut.FloatingShortcutService
import com.leilei.vocabulary.shortcut.QuickAddHelper
import com.leilei.vocabulary.shortcut.ScreenWordAccessibilityService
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
    var passages by remember { mutableStateOf<List<Passage>>(emptyList()) }
    var categories by remember { mutableStateOf<List<WordCategory>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    var activeSection by remember { mutableIntStateOf(0) } // 0 = 单词本, 1 = 短文精读 (VIP)
    var searchQuery by remember { mutableStateOf("") }
    var selectedFamiliarity by remember { mutableStateOf<Familiarity?>(null) }
    var selectedCategoryId by remember { mutableStateOf<String?>(null) }

    var selectedWord by remember { mutableStateOf<Word?>(null) }
    var selectedPassage by remember { mutableStateOf<Passage?>(null) }
    var autoAnalyzePassageId by remember { mutableStateOf<String?>(null) }
    var isStudying by remember { mutableStateOf(false) }
    var isAdmin by remember { mutableStateOf(false) }
    var isVip by remember { mutableStateOf(false) }
    var showingAdmin by remember { mutableStateOf(false) }
    var showingVipDialog by remember { mutableStateOf(false) }
    var vipCodeInput by remember { mutableStateOf("") }
    var redeemingVip by remember { mutableStateOf(false) }

    var showingAddDialog by remember { mutableStateOf(false) }
    var showingAddPassageDialog by remember { mutableStateOf(false) }
    var newPassageTitle by remember { mutableStateOf("") }
    var newPassageContent by remember { mutableStateOf("") }
    var savingPassage by remember { mutableStateOf(false) }
    var showingShortcutDialog by remember { mutableStateOf(false) }
    var newWordText by remember { mutableStateOf("") }
    var floatingEnabled by remember { mutableStateOf(prefs.floatingButtonEnabled) }
    var a11yEnabled by remember { mutableStateOf(ScreenWordAccessibilityService.isEnabledInSettings(context)) }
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

                runCatching {
                    val pPayload = apiClient.fetchPassages()
                    passages = pPayload.passages
                    isVip = pPayload.isVip || isAdmin
                    selectedPassage = selectedPassage?.let { cur -> pPayload.passages.firstOrNull { it.id == cur.id } }
                }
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
        runCatching {
            val me = apiClient.fetchMe()
            isAdmin = me.isAdmin
            isVip = me.isVip || me.isAdmin
        }
        if (prefs.floatingButtonEnabled && Settings.canDrawOverlays(context)) {
            FloatingShortcutService.start(context)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                a11yEnabled = ScreenWordAccessibilityService.isEnabledInSettings(context)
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

    val filteredPassages = remember(passages, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) passages
        else passages.filter { p ->
            p.title.contains(q, ignoreCase = true) ||
                p.content.contains(q, ignoreCase = true) ||
                p.note.contains(q, ignoreCase = true) ||
                (p.analysis?.translation?.contains(q, ignoreCase = true) == true)
        }
    }

    if (showingAdmin) {
        AdminScreen(
            prefs = prefs,
            apiClient = apiClient,
            onBack = {
                showingAdmin = false
                refresh(showLoading = false)
            }
        )
        return
    }

    selectedPassage?.let { passage ->
        PassageDetailScreen(
            passage = passage,
            isVip = isVip,
            autoTriggerAnalyze = autoAnalyzePassageId == passage.id,
            onAutoAnalyzeConsumed = { autoAnalyzePassageId = null },
            apiClient = apiClient,
            onSpeak = onSpeak,
            onPassageUpdated = { updated ->
                passages = passages.map { if (it.id == updated.id) updated else it }
                selectedPassage = updated
            },
            onPassageDeleted = { deletedId ->
                passages = passages.filterNot { it.id == deletedId }
                selectedPassage = null
            },
            onPhraseSavedToWords = { refresh(showLoading = false) },
            onRequireVip = { showingVipDialog = true },
            onBack = { selectedPassage = null }
        )
        return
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
                    if (isAdmin) {
                        IconButton(onClick = { showingAdmin = true }) {
                            Icon(Icons.Default.AdminPanelSettings, contentDescription = "管理控制台")
                        }
                    }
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
                if (activeSection == 0) {
                    newWordText = ""
                    showingAddDialog = true
                } else {
                    if (!isVip) {
                        showingVipDialog = true
                    } else {
                        newPassageTitle = ""
                        newPassageContent = ""
                        showingAddPassageDialog = true
                    }
                }
            }) {
                Icon(Icons.Default.Add, contentDescription = if (activeSection == 0) "添加单词" else "添加短文")
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // Top segmented switch: 单词本 vs 👑 短文精读 (VIP)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = activeSection == 0,
                    onClick = { activeSection = 0 },
                    label = { Text("单词本 (${words.size})", fontWeight = FontWeight.SemiBold) }
                )
                FilterChip(
                    selected = activeSection == 1,
                    onClick = { activeSection = 1 },
                    label = {
                        Text(
                            "👑 短文精读 (${passages.size})" + if (isVip) "" else " · VIP",
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                )
                Spacer(Modifier.weight(1f))
                if (isVip) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Color(0x24D49B2A)
                    ) {
                        Text(
                            "👑 VIP 已激活",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFB37B12),
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(if (activeSection == 0) "搜索单词或短句" else "搜索短文标题、原文或译文") },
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

            if (activeSection == 0) {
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
            } else if (!isVip) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0x1FD49B2A),
                    border = BorderStroke(1.dp, Color(0x66D49B2A)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .clickable { showingVipDialog = true }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("👑 开通 VIP 解锁整篇短文收集与 AI 精读", fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                            Text(
                                "支持浏览器/微信/公众号全选整篇文章一键收藏、AI 全文精译、重点短语提炼与语法拆解永久保存。",
                                fontSize = 11.5.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = { showingVipDialog = true },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text("激活 VIP", fontSize = 12.sp)
                        }
                    }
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
            } else if (activeSection == 1) {
                if (filteredPassages.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(24.dp)
                        ) {
                            Text("还没有收藏短文或长段落", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                "VIP 专属：在其他 App 选中一整篇文章点「分享 → 收藏短文到累累」、复制全文后轻点悬浮球、截屏取词点「👑 整页存短文」，或点右下角 + 直接粘贴文章，即可进行 AI 深度解析并永久保存。",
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
                        items(filteredPassages, key = { it.id }) { p ->
                            val wCount = p.content.split(Regex("\\s+")).count { it.isNotEmpty() }
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { selectedPassage = p },
                                shape = RoundedCornerShape(14.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 15.dp, vertical = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = p.title,
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = if (p.analysis != null) familiarColor.copy(alpha = 0.14f)
                                            else MaterialTheme.colorScheme.surfaceVariant
                                        ) {
                                            Text(
                                                text = if (p.analysis != null) "✨ 已保存解析" else "待 AI 解析",
                                                fontSize = 10.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (p.analysis != null) familiarColor
                                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = p.content.replace('\n', ' '),
                                        fontSize = 13.sp,
                                        fontFamily = FontFamily.Serif,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val summary = p.analysis?.summary.orEmpty()
                                    if (summary.isNotBlank()) {
                                        Text(
                                            text = summary,
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.primary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Text(
                                        text = "$wCount 词" +
                                            (if (p.analysis != null) " · ${p.analysis.keyPhrases.size} 个核心短语" else "") +
                                            (if (p.note.isNotBlank()) " · 含笔记" else ""),
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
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
                        val wordCount = word.text.split(Regex("\\s+")).count { it.isNotEmpty() }
                        val isLongEntry = word.text.length > 22 || wordCount >= 4
                        val pron = word.explanation?.pronunciation.orEmpty().trim()
                        val showInlinePron = !isLongEntry && pron.isNotBlank() && pron.length <= 26

                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedWord = word },
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        if (isLongEntry) {
                                            Surface(
                                                shape = RoundedCornerShape(4.dp),
                                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                                            ) {
                                                Text(
                                                    text = if (wordCount >= 6 || word.text.length > 34) "长句" else "短句",
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    maxLines = 1,
                                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                                )
                                            }
                                        }
                                        Text(
                                            text = word.text,
                                            fontSize = if (isLongEntry) 15.5.sp else 18.5.sp,
                                            fontFamily = FontFamily.Serif,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (showInlinePron) {
                                            Text(
                                                text = pron,
                                                fontSize = 12.sp,
                                                color = MaterialTheme.colorScheme.primary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    val meaning = word.explanation?.meanings?.firstOrNull()
                                    if (!meaning.isNullOrBlank()) {
                                        Text(
                                            text = meaning,
                                            fontSize = 12.5.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                Spacer(Modifier.width(6.dp))
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant
                                ) {
                                    Text(
                                        text = word.familiarity.title,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        color = statusColor,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                    )
                                }
                                IconButton(
                                    onClick = { onSpeak(word.text) },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(Icons.Default.VolumeUp, contentDescription = "朗读", modifier = Modifier.size(19.dp))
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
            title = { Text("添加单词或长短句") },
            text = {
                OutlinedTextField(
                    value = newWordText,
                    onValueChange = { newWordText = it },
                    label = { Text("单词、短语或句子") },
                    minLines = 1,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    enabled = newWordText.isNotBlank(),
                    onClick = {
                        val text = newWordText.trim().replace(Regex("\\s+"), " ")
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

    if (showingAddPassageDialog) {
        AlertDialog(
            onDismissRequest = { if (!savingPassage) showingAddPassageDialog = false },
            title = { Text("👑 收藏整篇短文 / 短语集") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            val clip = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty().trim()
                            if (clip.isEmpty()) {
                                Toast.makeText(context, "剪贴板为空", Toast.LENGTH_SHORT).show()
                            } else {
                                newPassageContent = clip
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("一键粘贴剪贴板全文")
                    }
                    OutlinedTextField(
                        value = newPassageTitle,
                        onValueChange = { newPassageTitle = it },
                        label = { Text("标题（可选，留空自动提取首句）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newPassageContent,
                        onValueChange = { newPassageContent = it },
                        label = { Text("粘贴或输入英文短文、段落或短语合集") },
                        minLines = 5,
                        maxLines = 9,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(
                        enabled = !savingPassage && newPassageContent.isNotBlank(),
                        onClick = {
                            val title = newPassageTitle.trim()
                            val body = newPassageContent.trim()
                            savingPassage = true
                            scope.launch {
                                try {
                                    val res = apiClient.addPassage(content = body, title = title, source = "手动添加")
                                    passages = listOf(res.passage) + passages.filterNot { it.id == res.passage.id }
                                    showingAddPassageDialog = false
                                    Toast.makeText(context, "已收藏《${res.passage.title}》", Toast.LENGTH_SHORT).show()
                                } catch (e: ApiException) {
                                    if (e.code == "VIP_REQUIRED" || e.statusCode == 403) {
                                        showingAddPassageDialog = false
                                        showingVipDialog = true
                                    } else {
                                        Toast.makeText(context, e.message ?: "保存失败", Toast.LENGTH_SHORT).show()
                                    }
                                } catch (e: Exception) {
                                    Toast.makeText(context, e.message ?: "保存失败", Toast.LENGTH_SHORT).show()
                                } finally {
                                    savingPassage = false
                                }
                            }
                        }
                    ) { Text("仅收藏") }

                    Button(
                        enabled = !savingPassage && newPassageContent.isNotBlank(),
                        onClick = {
                            val title = newPassageTitle.trim()
                            val body = newPassageContent.trim()
                            savingPassage = true
                            scope.launch {
                                try {
                                    val res = apiClient.addPassage(content = body, title = title, source = "手动添加")
                                    passages = listOf(res.passage) + passages.filterNot { it.id == res.passage.id }
                                    showingAddPassageDialog = false
                                    autoAnalyzePassageId = res.passage.id
                                    selectedPassage = res.passage
                                } catch (e: ApiException) {
                                    if (e.code == "VIP_REQUIRED" || e.statusCode == 403) {
                                        showingAddPassageDialog = false
                                        showingVipDialog = true
                                    } else {
                                        Toast.makeText(context, e.message ?: "保存失败", Toast.LENGTH_SHORT).show()
                                    }
                                } catch (e: Exception) {
                                    Toast.makeText(context, e.message ?: "保存失败", Toast.LENGTH_SHORT).show()
                                } finally {
                                    savingPassage = false
                                }
                            }
                        }
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("收藏并AI解析")
                    }
                }
            },
            dismissButton = {
                TextButton(enabled = !savingPassage, onClick = { showingAddPassageDialog = false }) { Text("取消") }
            }
        )
    }

    if (showingVipDialog) {
        AlertDialog(
            onDismissRequest = { if (!redeemingVip) showingVipDialog = false },
            title = { Text("👑 累累单词本 VIP 专属权益") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "• 跨应用整篇收集：在浏览器/微信/阅读器全选整篇文章，通过「分享 / 划词 / 复制点悬浮球 / 截屏整页收藏」一键存入短文库\n" +
                            "• AI 深度精读解析：一键生成全文大意、分段中文精译、核心短语提炼与长难句语法拆解\n" +
                            "• 云端永久保存：解析结果与你的精读笔记自动保存，提炼出的短语可一键加入单词本背诵",
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = vipCodeInput,
                        onValueChange = { vipCodeInput = it.uppercase() },
                        label = { Text("输入 VIP 兑换码（如 VIP-XXXX-XXXX）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = !redeemingVip && vipCodeInput.isNotBlank(),
                    onClick = {
                        redeemingVip = true
                        scope.launch {
                            try {
                                val updatedUser = apiClient.redeemVipCode(vipCodeInput)
                                isVip = updatedUser.isVip || updatedUser.isAdmin
                                vipCodeInput = ""
                                showingVipDialog = false
                                refresh(showLoading = false)
                                Toast.makeText(context, "👑 VIP 激活成功！已解锁短文精读功能", Toast.LENGTH_LONG).show()
                            } catch (e: Exception) {
                                Toast.makeText(context, e.message ?: "兑换失败", Toast.LENGTH_SHORT).show()
                            } finally {
                                redeemingVip = false
                            }
                        }
                    }
                ) {
                    Text(if (redeemingVip) "激活中…" else "立即兑换激活")
                }
            },
            dismissButton = {
                TextButton(enabled = !redeemingVip, onClick = { showingVipDialog = false }) { Text("关闭") }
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
                        "1. 划词菜单：在浏览器或任意 App 长按选中单词/句子，点击「添加到累累单词本」。\n" +
                            "2. 下拉快捷磁贴：在系统控制中心添加「收藏剪贴板单词」，复制后点一下即可收藏。\n" +
                            "3. 悬浮快捷按钮：轻点收藏剪贴板；长按（带震动提示）即刻读取当前页面文字，支持点选单词或滑动连选长短句。",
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
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("免弹窗页面取词（推荐）", fontWeight = FontWeight.Medium)
                                Text(
                                    if (a11yEnabled) "已开启：长按悬浮球一次即刻识别，无录屏弹窗"
                                    else "开启无障碍后无需每次弹出「选择应用/开始录制」",
                                    fontSize = 11.5.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            OutlinedButton(
                                onClick = {
                                    Toast.makeText(
                                        context,
                                        "请在列表中找到「累累单词本 · 免弹窗屏幕取词」并开启",
                                        Toast.LENGTH_LONG
                                    ).show()
                                    context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                                },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text(if (a11yEnabled) "已开启" else "去开启", fontSize = 12.sp)
                            }
                        }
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
