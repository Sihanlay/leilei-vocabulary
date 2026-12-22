package com.leilei.vocabulary.shortcut

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.os.IBinder
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.leilei.vocabulary.data.AppPreferences
import com.leilei.vocabulary.ui.theme.LeileiVocabularyTheme
import kotlin.math.roundToInt

class ScreenWordActivity : ComponentActivity() {
    private var bound = false
    private var consent: Intent? = null
    private var activeCapture: ScreenCaptureResult? = null
    private val serviceIntent by lazy { Intent(this, ScreenWordService::class.java) }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            val data = consent ?: return
            consent = null
            (binder as ScreenWordService.CaptureBinder).capture(data) { captureResult, error ->
                disconnect()
                if (isFinishing || isDestroyed) {
                    captureResult?.bitmap?.recycle()
                    return@capture
                }
                if (error != null || captureResult == null) {
                    fail(error ?: "截图失败")
                } else {
                    activeCapture = captureResult
                    showLiveTextOverlay(captureResult)
                }
            }
        }

        override fun onServiceDisconnected(name: ComponentName) {
            fail("截图服务已停止，请重试")
        }
    }

    private val requestCapture = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        consent = result.data
        if (result.resultCode != Activity.RESULT_OK || consent == null) {
            finish()
        } else {
            try {
                startForegroundService(serviceIntent)
                bound = bindService(serviceIntent, connection, BIND_AUTO_CREATE)
                if (!bound) {
                    stopService(serviceIntent)
                    fail("无法连接截图服务")
                }
            } catch (_: RuntimeException) {
                fail("无法启动截图服务，请检查系统权限")
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (savedInstanceState != null) {
            finish()
        } else if (AppPreferences(this).authToken.isNullOrBlank()) {
            fail("请先打开累累单词本并登录")
        } else {
            val manager = getSystemService(MediaProjectionManager::class.java)
            requestCapture.launch(manager.createScreenCaptureIntent())
        }
    }

    private fun showLiveTextOverlay(capture: ScreenCaptureResult) {
        setContent {
            LeileiVocabularyTheme {
                LiveTextOverlayScreen(
                    capture = capture,
                    onCopy = { text ->
                        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("word", text))
                        Toast.makeText(this, "已复制：$text", Toast.LENGTH_SHORT).show()
                    },
                    onSave = { text ->
                        QuickAddHelper.saveWord(this, text)
                    },
                    onClose = { finish() }
                )
            }
        }
    }

    private fun fail(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun disconnect() {
        if (bound) {
            bound = false
            unbindService(connection)
            stopService(serviceIntent)
        }
    }

    override fun onDestroy() {
        disconnect()
        activeCapture?.bitmap?.recycle()
        activeCapture = null
        super.onDestroy()
    }
}

@Composable
private fun LiveTextOverlayScreen(
    capture: ScreenCaptureResult,
    onCopy: (String) -> Unit,
    onSave: (String) -> Unit,
    onClose: () -> Unit
) {
    val imageBitmap = remember(capture.bitmap) { capture.bitmap.asImageBitmap() }
    var selectedIds by remember { mutableStateOf<List<Int>>(emptyList()) }
    var showFullTextSheet by remember { mutableStateOf(false) }

    val selectedText = remember(selectedIds, capture.tokens) {
        capture.tokens
            .filter { it.id in selectedIds }
            .joinToString(" ") { it.text }
            .trim()
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val density = LocalDensity.current
            val containerW = with(density) { maxWidth.toPx() }
            val containerH = with(density) { maxHeight.toPx() }
            val scaleX = containerW / capture.bitmap.width.toFloat()
            val scaleY = containerH / capture.bitmap.height.toFloat()

            // Full-screen frozen screenshot
            Image(
                bitmap = imageBitmap,
                contentDescription = null,
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize()
            )

            // Subtle dark tint so highlighted words pop clearly
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.34f))
                    .clickable {
                        if (selectedIds.isNotEmpty()) selectedIds = emptyList()
                    }
            )

            // Every OCR token overlaid in its exact screen position as tappable text
            capture.tokens.forEach { token ->
                val isSelected = token.id in selectedIds
                val leftPx = (token.box.left * scaleX).roundToInt()
                val topPx = (token.box.top * scaleY).roundToInt()
                val widthDp = with(density) { (token.box.width() * scaleX).coerceAtLeast(18f).toDp() }
                val heightDp = with(density) { (token.box.height() * scaleY).coerceAtLeast(18f).toDp() }

                Box(
                    modifier = Modifier
                        .offset { IntOffset(leftPx, topPx) }
                        .size(width = widthDp + 4.dp, height = heightDp + 2.dp)
                        .background(
                            color = if (isSelected) Color(0xCC61457B) else Color(0x45FFFFFF),
                            shape = RoundedCornerShape(4.dp)
                        )
                        .border(
                            width = if (isSelected) 1.5.dp else 0.8.dp,
                            color = if (isSelected) Color(0xFFDDC3F5) else Color(0x88FFFFFF),
                            shape = RoundedCornerShape(4.dp)
                        )
                        .clickable {
                            selectedIds = if (isSelected) {
                                selectedIds - token.id
                            } else {
                                selectedIds + token.id
                            }
                        }
                )
            }
        }

        // Top floating toolbar
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = Color(0xD91E1926),
                border = BorderStroke(1.dp, Color(0x44DDC3F5))
            ) {
                Text(
                    text = if (selectedIds.isEmpty()) "点选画面中任意单词或连点成短语" else "已选 ${selectedIds.size} 个词",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color(0xD91E1926),
                    border = BorderStroke(1.dp, Color(0x44DDC3F5)),
                    modifier = Modifier.clickable { showFullTextSheet = !showFullTextSheet }
                ) {
                    Text(
                        text = if (showFullTextSheet) "返回画面" else "自由复制",
                        color = Color(0xFFDDC3F5),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                }

                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color(0xD91E1926),
                    border = BorderStroke(1.dp, Color(0x44FFFFFF))
                ) {
                    IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "关闭", tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }

        // Optional full-text SelectionContainer view for drag-selecting arbitrary spans
        if (showFullTextSheet) {
            Surface(
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 96.dp),
                shape = RoundedCornerShape(18.dp),
                color = Color(0xF51E1926),
                border = BorderStroke(1.dp, Color(0x55DDC3F5))
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text(
                        "长按可自由拖选复制任意文字",
                        color = Color(0xFFDDC3F5),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.size(10.dp))
                    SelectionContainer {
                        Text(
                            text = capture.fullText,
                            color = Color.White,
                            fontSize = 15.sp,
                            lineHeight = 24.sp,
                            modifier = Modifier.verticalScroll(rememberScrollState())
                        )
                    }
                }
            }
        }

        // Bottom floating action bar when one or more words are tapped
        if (selectedText.isNotEmpty() && !showFullTextSheet) {
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 14.dp),
                shape = RoundedCornerShape(18.dp),
                color = Color(0xF51E1926),
                border = BorderStroke(1.dp, Color(0x66DDC3F5))
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = selectedText,
                            color = Color.White,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { selectedIds = emptyList() }, modifier = Modifier.size(30.dp)) {
                            Icon(Icons.Default.DeleteSweep, contentDescription = "清空", tint = Color(0xFFC2B6CD), modifier = Modifier.size(18.dp))
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onCopy(selectedText) },
                            border = BorderStroke(1.dp, Color(0x88DDC3F5)),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, tint = Color(0xFFDDC3F5), modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("复制", color = Color.White, fontWeight = FontWeight.SemiBold)
                        }

                        Button(
                            onClick = {
                                onSave(selectedText)
                                selectedIds = emptyList()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF61457B)),
                            modifier = Modifier.weight(1.3f)
                        ) {
                            Icon(Icons.Default.BookmarkAdd, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("收藏到单词本", color = Color.White, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}
