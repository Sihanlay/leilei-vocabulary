package com.leilei.vocabulary.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.leilei.vocabulary.data.ApiClient
import com.leilei.vocabulary.data.ApiException
import com.leilei.vocabulary.model.Passage
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PassageDetailScreen(
    passage: Passage,
    isVip: Boolean,
    autoTriggerAnalyze: Boolean = false,
    onAutoAnalyzeConsumed: () -> Unit = {},
    apiClient: ApiClient,
    onSpeak: (String) -> Unit,
    onPassageUpdated: (Passage) -> Unit,
    onPassageDeleted: (String) -> Unit,
    onPhraseSavedToWords: () -> Unit,
    onRequireVip: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var analyzing by remember { mutableStateOf(false) }
    var savingNote by remember { mutableStateOf(false) }
    var noteDraft by remember(passage.id, passage.note) { mutableStateOf(passage.note) }
    var confirmDelete by remember { mutableStateOf(false) }
    var editingContent by remember { mutableStateOf(false) }
    var editTitle by remember { mutableStateOf(passage.title) }
    var editBody by remember { mutableStateOf(passage.content) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    fun runAnalysis(force: Boolean) {
        if (!isVip) {
            onRequireVip()
            return
        }
        if (analyzing) return
        analyzing = true
        errorMessage = null
        scope.launch {
            try {
                val updated = apiClient.analyzePassage(passage.id, force = force)
                onPassageUpdated(updated)
                Toast.makeText(context, "AI 精读解析完成并已自动保存", Toast.LENGTH_SHORT).show()
            } catch (e: ApiException) {
                if (e.code == "VIP_REQUIRED" || e.statusCode == 403) {
                    onRequireVip()
                } else {
                    errorMessage = e.message
                }
            } catch (e: Exception) {
                errorMessage = e.message ?: "AI 解析失败"
            } finally {
                analyzing = false
            }
        }
    }

    LaunchedEffect(passage.id, autoTriggerAnalyze) {
        if (autoTriggerAnalyze && passage.analysis == null && isVip) {
            onAutoAnalyzeConsumed()
            runAnalysis(force = false)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("短文精读", maxLines = 1)
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = Color(0x26D49B2A)
                        ) {
                            Text(
                                "👑 VIP",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFB37B12),
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = { onSpeak(passage.content.take(600)) }) {
                        Icon(Icons.Default.VolumeUp, contentDescription = "朗读")
                    }
                    IconButton(onClick = {
                        if (!isVip) {
                            onRequireVip()
                        } else {
                            editTitle = passage.title
                            editBody = passage.content
                            editingContent = true
                        }
                    }) {
                        Icon(Icons.Default.Edit, contentDescription = "编辑原文")
                    }
                    IconButton(onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("passage", passage.content))
                        Toast.makeText(context, "已复制原文", Toast.LENGTH_SHORT).show()
                    }) {
                        Icon(Icons.Default.ContentCopy, contentDescription = "复制")
                    }
                    IconButton(onClick = { confirmDelete = true }) {
                        Icon(Icons.Default.Delete, contentDescription = "删除")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = passage.title,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 28.sp
                )
                val wordCount = remember(passage.content) {
                    passage.content.split(Regex("\\s+")).count { it.isNotEmpty() }
                }
                Text(
                    text = buildString {
                        append("共 $wordCount 词")
                        if (passage.source.isNotBlank()) append(" · 来源：${passage.source}")
                        if (passage.analysis != null) append(" · 已云端保存 AI 解析")
                    },
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Original Article Card (Selectable!)
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier.fillMaxWidth()
            ) {
                SelectionContainer {
                    Text(
                        text = passage.content,
                        fontSize = 16.sp,
                        lineHeight = 26.sp,
                        fontFamily = FontFamily.Serif,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }

            if (!errorMessage.isNullOrBlank()) {
                Text(errorMessage!!, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
            }

            HorizontalDivider()

            // AI Deep Analysis Section
            val analysis = passage.analysis
            if (analysis == null) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            "👑 VIP AI 深度精读解析",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp
                        )
                        Text(
                            "自动生成全文主旨、地道分段中文精译、核心短语提炼（支持一键转存单词本）与长难句语法拆解，解析结果永久保存在云端。",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (analyzing) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.padding(vertical = 4.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                Text("AI 正在精读全文并提炼短语与语法点…", fontSize = 13.sp)
                            }
                        } else {
                            Button(onClick = { runAnalysis(force = false) }) {
                                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("AI 深度解析并保存")
                            }
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("✨ AI 精读解析（已保存）", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    OutlinedButton(
                        enabled = !analyzing,
                        onClick = { runAnalysis(force = true) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        if (analyzing) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(6.dp))
                            Text("重新解析中…", fontSize = 12.sp)
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("重新解析", fontSize = 12.sp)
                        }
                    }
                }

                if (analysis.summary.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.09f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("核心主旨", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                            Text(analysis.summary, fontSize = 14.sp, lineHeight = 21.sp)
                        }
                    }
                }

                if (analysis.translation.isNotBlank()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("全文中文精译", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            SelectionContainer {
                                Text(
                                    text = analysis.translation,
                                    fontSize = 14.5.sp,
                                    lineHeight = 23.sp,
                                    modifier = Modifier.padding(14.dp)
                                )
                            }
                        }
                    }
                }

                if (analysis.keyPhrases.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "核心短语与高频表达（点 + 可直接加入单词本复习）",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        analysis.keyPhrases.forEach { item ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(
                                            text = item.phrase,
                                            fontSize = 15.5.sp,
                                            fontFamily = FontFamily.Serif,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(text = item.meaning, fontSize = 13.5.sp)
                                        if (item.note.isNotBlank()) {
                                            Text(
                                                text = item.note,
                                                fontSize = 12.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    IconButton(onClick = {
                                        scope.launch {
                                            try {
                                                val res = apiClient.addWord(item.phrase)
                                                onPhraseSavedToWords()
                                                val tip = if (res.status == "added") "已加入单词本：${item.phrase}" else "已在单词本中：${item.phrase}"
                                                Toast.makeText(context, tip, Toast.LENGTH_SHORT).show()
                                            } catch (e: Exception) {
                                                Toast.makeText(context, e.message ?: "添加失败", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    }) {
                                        Icon(Icons.Default.Add, contentDescription = "加入单词本", tint = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                        }
                    }
                }

                if (analysis.grammarPoints.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "长难句与语法结构拆解",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        analysis.grammarPoints.forEach { gp ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (gp.sentence.isNotBlank()) {
                                        Text(
                                            text = gp.sentence,
                                            fontFamily = FontFamily.Serif,
                                            fontSize = 14.5.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                    Text(
                                        text = gp.explanation,
                                        fontSize = 13.sp,
                                        lineHeight = 20.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            HorizontalDivider()

            // Personal Reading Notes (saved to server alongside AI analysis!)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("我的精读笔记", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (noteDraft.trim() != passage.note.trim()) {
                        Button(
                            enabled = !savingNote,
                            onClick = {
                                if (!isVip) {
                                    onRequireVip()
                                    return@Button
                                }
                                savingNote = true
                                scope.launch {
                                    try {
                                        val updated = apiClient.updatePassage(passage.id, note = noteDraft.trim())
                                        onPassageUpdated(updated)
                                        Toast.makeText(context, "笔记已保存", Toast.LENGTH_SHORT).show()
                                    } catch (e: Exception) {
                                        Toast.makeText(context, e.message ?: "保存失败", Toast.LENGTH_SHORT).show()
                                    } finally {
                                        savingNote = false
                                    }
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (savingNote) "保存中…" else "保存笔记", fontSize = 12.sp)
                        }
                    }
                }
                OutlinedTextField(
                    value = noteDraft,
                    onValueChange = { noteDraft = it },
                    placeholder = { Text("记录你对这篇短文的批注、造句或复习心得…") },
                    minLines = 2,
                    maxLines = 6,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(Modifier.height(16.dp))
        }
    }

    if (editingContent) {
        AlertDialog(
            onDismissRequest = { editingContent = false },
            title = { Text("编辑短文") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = editTitle,
                        onValueChange = { editTitle = it },
                        label = { Text("标题") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = editBody,
                        onValueChange = { editBody = it },
                        label = { Text("短文内容") },
                        minLines = 5,
                        maxLines = 10,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = editBody.isNotBlank(),
                    onClick = {
                        editingContent = false
                        scope.launch {
                            try {
                                val updated = apiClient.updatePassage(
                                    id = passage.id,
                                    title = editTitle.trim(),
                                    content = editBody.trim()
                                )
                                onPassageUpdated(updated)
                                Toast.makeText(context, "已更新短文", Toast.LENGTH_SHORT).show()
                            } catch (e: Exception) {
                                Toast.makeText(context, e.message ?: "更新失败", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { editingContent = false }) { Text("取消") }
            }
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除《${passage.title}》？", maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = { Text("删除后该短文及已保存的 AI 精读解析都会移除。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch {
                        try {
                            apiClient.deletePassage(passage.id)
                            onPassageDeleted(passage.id)
                        } catch (e: Exception) {
                            errorMessage = e.message
                        }
                    }
                }) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("取消") }
            }
        )
    }
}
