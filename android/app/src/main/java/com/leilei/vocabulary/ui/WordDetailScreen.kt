package com.leilei.vocabulary.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.leilei.vocabulary.data.ApiClient
import com.leilei.vocabulary.model.Familiarity
import com.leilei.vocabulary.model.Word
import com.leilei.vocabulary.model.WordCategory
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun WordDetailScreen(
    word: Word,
    categories: List<WordCategory>,
    apiClient: ApiClient,
    onSpeak: (String) -> Unit,
    onWordUpdated: (Word) -> Unit,
    onWordDeleted: (String) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var explaining by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("词条详情") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    IconButton(onClick = { onSpeak(word.text) }) {
                        Icon(Icons.Default.VolumeUp, contentDescription = "朗读")
                    }
                    IconButton(onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("word", word.text))
                        Toast.makeText(context, "已复制", Toast.LENGTH_SHORT).show()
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
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            val len = word.text.length
            val titleSize = when {
                len <= 18 -> 34.sp
                len <= 45 -> 23.sp
                len <= 100 -> 18.5.sp
                else -> 16.sp
            }
            val titleLineHeight = when {
                len <= 18 -> 40.sp
                len <= 45 -> 31.sp
                len <= 100 -> 26.sp
                else -> 24.sp
            }
            val pron = word.explanation?.pronunciation.orEmpty().trim()
            val showPron = pron.isNotBlank() && !(len > 36 && pron.length > 36)

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = word.text,
                    fontSize = titleSize,
                    lineHeight = titleLineHeight,
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.Medium
                )
                if (showPron) {
                    Text(pron, fontSize = 15.sp, color = MaterialTheme.colorScheme.primary)
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("熟悉度", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Familiarity.entries.forEach { item ->
                        FilterChip(
                            selected = word.familiarity == item,
                            onClick = {
                                scope.launch {
                                    try {
                                        onWordUpdated(apiClient.updateFamiliarity(word.id, item))
                                    } catch (e: Exception) {
                                        errorMessage = e.message
                                    }
                                }
                            },
                            label = { Text(item.title) }
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("分类", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = word.categoryId == null,
                        onClick = {
                            scope.launch {
                                try {
                                    onWordUpdated(apiClient.updateCategory(word.id, null))
                                } catch (e: Exception) {
                                    errorMessage = e.message
                                }
                            }
                        },
                        label = { Text("未分类") }
                    )
                    categories.forEach { cat ->
                        FilterChip(
                            selected = word.categoryId == cat.id,
                            onClick = {
                                scope.launch {
                                    try {
                                        onWordUpdated(apiClient.updateCategory(word.id, cat.id))
                                    } catch (e: Exception) {
                                        errorMessage = e.message
                                    }
                                }
                            },
                            label = { Text(cat.name) }
                        )
                    }
                }
            }

            if (!errorMessage.isNullOrBlank()) {
                Text(errorMessage!!, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
            }

            HorizontalDivider()

            val exp = word.explanation
            if (exp != null) {
                if (exp.meanings.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("中文释义", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        exp.meanings.forEach { Text(it, fontSize = 15.sp) }
                    }
                }
                if (exp.examples.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("例句", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                exp.examples.forEach { ex ->
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(ex.sentence, fontFamily = FontFamily.Serif, fontSize = 15.sp)
                                        Text(ex.translation, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
                if (exp.usage.isNotBlank()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("用法", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(exp.usage, fontSize = 14.sp)
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("暂无中文释义，可通过服务端 AI 接口自动解析。", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (explaining) {
                            Box(modifier = Modifier.padding(vertical = 4.dp)) {
                                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                            }
                        } else {
                            Button(onClick = {
                                explaining = true
                                errorMessage = null
                                scope.launch {
                                    try {
                                        onWordUpdated(apiClient.explainWord(word.id))
                                    } catch (e: Exception) {
                                        errorMessage = e.message
                                    } finally {
                                        explaining = false
                                    }
                                }
                            }) {
                                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("AI 解析")
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        val preview = if (word.text.length > 34) word.text.take(34) + "…" else word.text
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除「$preview」？", maxLines = 2, overflow = TextOverflow.Ellipsis) },
            text = { Text("删除后将从云端单词本移除。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    scope.launch {
                        try {
                            apiClient.deleteWord(word.id)
                            onWordDeleted(word.id)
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
