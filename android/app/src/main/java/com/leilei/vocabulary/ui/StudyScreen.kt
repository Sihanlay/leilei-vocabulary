package com.leilei.vocabulary.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.leilei.vocabulary.data.ApiClient
import com.leilei.vocabulary.model.Familiarity
import com.leilei.vocabulary.model.Word
import com.leilei.vocabulary.ui.theme.LeileiColors
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudyScreen(
    initialWords: List<Word>,
    title: String,
    apiClient: ApiClient,
    onSpeak: (String) -> Unit,
    onWordUpdated: (Word) -> Unit,
    onClose: () -> Unit
) {
    val isDark = isSystemInDarkTheme()
    val familiarColor = if (isDark) LeileiColors.DarkFamiliar else LeileiColors.LightFamiliar
    val unfamiliarColor = if (isDark) LeileiColors.DarkUnfamiliar else LeileiColors.LightUnfamiliar

    var deck by remember(initialWords) { mutableStateOf(initialWords) }
    var index by remember { mutableIntStateOf(0) }
    var isRevealed by remember { mutableStateOf(false) }
    var dragX by remember { mutableFloatStateOf(0f) }
    var familiarIds by remember { mutableStateOf(setOf<String>()) }
    var unfamiliarIds by remember { mutableStateOf(setOf<String>()) }
    var explainingId by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val currentWord = deck.getOrNull(index)
    val isFinished = deck.isNotEmpty() && index >= deck.size

    fun markAndAdvance(familiar: Boolean, word: Word) {
        scope.launch {
            try {
                val target = if (familiar) Familiarity.FAMILIAR else Familiarity.UNFAMILIAR
                val updated = apiClient.updateFamiliarity(word.id, target)
                onWordUpdated(updated)
                deck = deck.map { if (it.id == updated.id) updated else it }
                if (familiar) {
                    familiarIds = familiarIds + word.id
                    unfamiliarIds = unfamiliarIds - word.id
                } else {
                    unfamiliarIds = unfamiliarIds + word.id
                    familiarIds = familiarIds - word.id
                }
                dragX = 0f
                isRevealed = false
                index += 1
            } catch (e: Exception) {
                errorMessage = e.message ?: "更新失败"
                dragX = 0f
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        if (deck.isEmpty() || isFinished) "背单词 · $title"
                        else "背单词 (${index + 1}/${deck.size})"
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    if (!deck.isEmpty() && !isFinished) {
                        IconButton(onClick = {
                            val prefix = deck.take(index)
                            val remaining = deck.drop(index).shuffled()
                            deck = prefix + remaining
                            isRevealed = false
                        }) {
                            Icon(Icons.Default.Shuffle, contentDescription = "乱序")
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (deck.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("当前列表没有可背诵的单词", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Button(onClick = onClose) { Text("返回单词本") }
                    }
                }
            } else if (isFinished) {
                val unfamiliarWords = deck.filter { it.id in unfamiliarIds }
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Text("本轮背诵完成", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            StatCard("共复习", deck.size, MaterialTheme.colorScheme.onSurface)
                            StatCard("熟悉", familiarIds.size, familiarColor)
                            StatCard("不熟悉", unfamiliarIds.size, unfamiliarColor)
                        }
                        if (unfamiliarWords.isNotEmpty()) {
                            Button(
                                onClick = {
                                    deck = unfamiliarWords
                                    index = 0
                                    isRevealed = false
                                    familiarIds = emptySet()
                                    unfamiliarIds = emptySet()
                                }
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("只复习不熟悉 (${unfamiliarWords.size})")
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedButton(onClick = {
                                index = 0
                                isRevealed = false
                                familiarIds = emptySet()
                                unfamiliarIds = emptySet()
                            }) {
                                Text("再背一轮")
                            }
                            OutlinedButton(onClick = onClose) {
                                Text("返回单词本")
                            }
                        }
                    }
                }
            } else if (currentWord != null) {
                val animatedDragX by animateFloatAsState(targetValue = dragX, label = "cardDrag")
                LinearProgressIndicator(
                    progress = { index.toFloat() / deck.size.toFloat() },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "左滑不熟悉 · 右滑熟悉",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "熟悉 ${familiarIds.size}  ·  不熟悉 ${unfamiliarIds.size}",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (!errorMessage.isNullOrBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(errorMessage!!, color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
                }

                Spacer(Modifier.height(14.dp))

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .offset { IntOffset(animatedDragX.roundToInt(), 0) }
                        .rotate(animatedDragX / 42f)
                        .pointerInput(currentWord.id) {
                            detectHorizontalDragGestures(
                                onDragEnd = {
                                    when {
                                        dragX > 180f -> markAndAdvance(true, currentWord)
                                        dragX < -180f -> markAndAdvance(false, currentWord)
                                        else -> dragX = 0f
                                    }
                                },
                                onDragCancel = { dragX = 0f },
                                onHorizontalDrag = { _, dragAmount ->
                                    dragX += dragAmount
                                }
                            )
                        },
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(
                        width = if (abs(dragX) > 40f) 2.dp else 1.dp,
                        color = when {
                            dragX > 40f -> familiarColor
                            dragX < -40f -> unfamiliarColor
                            else -> MaterialTheme.colorScheme.outline
                        }
                    )
                ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Text(
                                    currentWord.familiarity.title,
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                            IconButton(onClick = { onSpeak(currentWord.text) }) {
                                Icon(Icons.Default.VolumeUp, contentDescription = "朗读")
                            }
                        }

                        val promptLen = currentWord.text.length
                        val promptFontSize = when {
                            promptLen <= 18 -> 34.sp
                            promptLen <= 45 -> 22.sp
                            promptLen <= 100 -> 17.5.sp
                            else -> 15.5.sp
                        }
                        val promptLineHeight = when {
                            promptLen <= 18 -> 40.sp
                            promptLen <= 45 -> 30.sp
                            promptLen <= 100 -> 25.sp
                            else -> 22.sp
                        }
                        val pron = currentWord.explanation?.pronunciation.orEmpty().trim()
                        val showPron = pron.isNotBlank() && !(promptLen > 36 && pron.length > 36)

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 180.dp)
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 20.dp, vertical = 14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = currentWord.text,
                                fontSize = promptFontSize,
                                lineHeight = promptLineHeight,
                                fontFamily = FontFamily.Serif,
                                fontWeight = FontWeight.Medium,
                                textAlign = if (promptLen > 36) TextAlign.Start else TextAlign.Center
                            )
                            if (showPron) {
                                Spacer(Modifier.height(6.dp))
                                Text(pron, fontSize = 14.sp, color = MaterialTheme.colorScheme.primary)
                            }
                        }

                        HorizontalDivider()

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .clickable { isRevealed = !isRevealed }
                                .padding(16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            AnimatedContent(targetState = isRevealed, label = "revealTranslation") { revealed ->
                                if (!revealed) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(
                                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                                RoundedCornerShape(12.dp)
                                            )
                                            .padding(20.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center
                                    ) {
                                        Icon(
                                            Icons.Default.VisibilityOff,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(28.dp)
                                        )
                                        Spacer(Modifier.height(8.dp))
                                        Text("中文释义已遮盖", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                        Spacer(Modifier.height(4.dp))
                                        Text("点击卡片显示中文翻译", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                } else {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .verticalScroll(rememberScrollState()),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        val exp = currentWord.explanation
                                        if (exp != null) {
                                            exp.meanings.forEach { meaning ->
                                                Text(meaning, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                                            }
                                            exp.examples.firstOrNull()?.let { ex ->
                                                Surface(
                                                    shape = RoundedCornerShape(10.dp),
                                                    color = MaterialTheme.colorScheme.background
                                                ) {
                                                    Column(modifier = Modifier.padding(12.dp)) {
                                                        Text(ex.sentence, fontFamily = FontFamily.Serif, fontSize = 14.sp)
                                                        Spacer(Modifier.height(4.dp))
                                                        Text(ex.translation, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                    }
                                                }
                                            }
                                            if (exp.usage.isNotBlank()) {
                                                Text(exp.usage, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        } else {
                                            Column(
                                                modifier = Modifier.fillMaxWidth().padding(vertical = 18.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                Text("暂无中文释义", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                if (explainingId == currentWord.id) {
                                                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                                                } else {
                                                    Button(onClick = {
                                                        explainingId = currentWord.id
                                                        scope.launch {
                                                            try {
                                                                val updated = apiClient.explainWord(currentWord.id)
                                                                onWordUpdated(updated)
                                                                deck = deck.map { if (it.id == updated.id) updated else it }
                                                            } catch (e: Exception) {
                                                                errorMessage = e.message
                                                            } finally {
                                                                explainingId = null
                                                            }
                                                        }
                                                    }) {
                                                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                                        Spacer(Modifier.width(6.dp))
                                                        Text("AI 解析释义")
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = {
                            if (index > 0) {
                                index -= 1
                                isRevealed = false
                                dragX = 0f
                            }
                        },
                        enabled = index > 0,
                        modifier = Modifier.height(46.dp)
                    ) {
                        Icon(Icons.Default.Undo, contentDescription = "上一张")
                    }

                    OutlinedButton(
                        onClick = { markAndAdvance(false, currentWord) },
                        border = BorderStroke(1.2.dp, unfamiliarColor.copy(alpha = 0.6f)),
                        modifier = Modifier.weight(1f).height(46.dp)
                    ) {
                        Icon(Icons.Default.Close, contentDescription = null, tint = unfamiliarColor, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("不熟悉", color = unfamiliarColor, fontWeight = FontWeight.SemiBold)
                    }

                    OutlinedButton(
                        onClick = { isRevealed = !isRevealed },
                        modifier = Modifier.height(46.dp)
                    ) {
                        Icon(
                            if (isRevealed) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = "显示或遮盖释义"
                        )
                    }

                    OutlinedButton(
                        onClick = { markAndAdvance(true, currentWord) },
                        border = BorderStroke(1.2.dp, familiarColor.copy(alpha = 0.6f)),
                        modifier = Modifier.weight(1f).height(46.dp)
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = familiarColor, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("熟悉", color = familiarColor, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
private fun StatCard(label: String, value: Int, color: androidx.compose.ui.graphics.Color) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(value.toString(), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = color)
            Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
