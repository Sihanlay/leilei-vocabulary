package com.leilei.vocabulary.shortcut

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.leilei.vocabulary.data.AppPreferences
import com.leilei.vocabulary.ui.theme.LeileiVocabularyTheme
import kotlin.math.hypot
import kotlin.math.roundToInt

class ScreenWordActivity : ComponentActivity() {
    private var bound = false
    private var awaitingPermission = false
    private var consent: Intent? = null
    private var activeCapture by mutableStateOf<ScreenCaptureResult?>(null)
    private val serviceIntent by lazy { Intent(this, ScreenWordService::class.java) }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            val data = consent ?: return
            consent = null
            (binder as ScreenWordService.CaptureBinder).startAndCapture(data) { captureResult, error ->
                unbindOnly()
                if (isFinishing || isDestroyed) {
                    captureResult?.bitmap?.recycle()
                    return@startAndCapture
                }
                if (error != null || captureResult == null) {
                    fail(error ?: "截图失败")
                } else {
                    replaceActiveCapture(captureResult)
                }
            }
        }

        override fun onServiceDisconnected(name: ComponentName) {
            bound = false
        }
    }

    private val requestCapture = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        awaitingPermission = false
        consent = result.data
        if (result.resultCode != Activity.RESULT_OK || consent == null) {
            FloatingShortcutService.instance?.setBubbleVisible(true)
            finishNoAnim()
        } else {
            FloatingShortcutService.instance?.setBubbleVisible(false)
            try {
                startForegroundService(serviceIntent)
                bound = bindService(serviceIntent, connection, BIND_AUTO_CREATE)
                if (!bound) {
                    ScreenWordService.stopActive(this)
                    fail("无法连接屏幕取词服务")
                }
            } catch (_: RuntimeException) {
                fail("无法启动屏幕取词服务，请检查系统权限")
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureEdgeToEdgeWindow()

        if (savedInstanceState != null) {
            val held = ScreenCaptureHolder.consume()
            if (held != null) {
                replaceActiveCapture(held)
            } else {
                FloatingShortcutService.instance?.setBubbleVisible(true)
                finishNoAnim()
                return
            }
        } else if (AppPreferences(this).authToken.isNullOrBlank()) {
            fail("请先打开累累单词本并登录")
            return
        } else {
            handleIncomingIntent(intent)
        }

        setContent {
            val capture = activeCapture
            if (capture != null) {
                BackHandler { finishNoAnim() }
                val a11yEnabled = remember { ScreenWordAccessibilityService.isEnabledInSettings(this) }
                LeileiVocabularyTheme {
                    LiveTextOverlayScreen(
                        capture = capture,
                        showA11yTip = !a11yEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R,
                        onOpenA11ySettings = {
                            Toast.makeText(
                                this,
                                "请在无障碍列表中开启「累累单词本 · 免弹窗屏幕取词」",
                                Toast.LENGTH_LONG
                            ).show()
                            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            })
                            finishNoAnim()
                        },
                        onCopy = { text ->
                            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("word", text))
                            Toast.makeText(this, "已复制", Toast.LENGTH_SHORT).show()
                        },
                        onSave = { text ->
                            QuickAddHelper.saveWord(this, text)
                        },
                        onSaveWholePassage = { fullText ->
                            QuickAddHelper.savePassage(this, fullText, source = "页面取词") {
                                finishNoAnim()
                            }
                        },
                        onClose = { finishNoAnim() }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(incoming: Intent?) {
        val preCaptured = ScreenCaptureHolder.consume()
        if (preCaptured != null) {
            replaceActiveCapture(preCaptured)
            return
        }
        if (incoming?.getBooleanExtra(EXTRA_PRE_CAPTURED, false) == true) {
            fail("未获取到画面，请再长按一次")
            return
        }
        launchProjectionRequest()
    }

    private fun launchProjectionRequest() {
        awaitingPermission = true
        val manager = getSystemService(MediaProjectionManager::class.java)
        val captureIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // Default directly to Entire Screen on Android 14+ instead of forcing 2-step "Single app" picker
            manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
        } else {
            manager.createScreenCaptureIntent()
        }
        requestCapture.launch(captureIntent)
    }

    private fun configureEdgeToEdgeWindow() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
        }
    }

    private fun replaceActiveCapture(next: ScreenCaptureResult) {
        val prev = activeCapture
        activeCapture = next
        if (prev != null && prev.bitmap !== next.bitmap && !prev.bitmap.isRecycled) {
            prev.bitmap.recycle()
        }
    }

    private fun fail(message: String) {
        FloatingShortcutService.instance?.setBubbleVisible(true)
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        finishNoAnim()
    }

    private fun finishNoAnim() {
        FloatingShortcutService.instance?.setBubbleVisible(true)
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    private fun unbindOnly() {
        if (bound) {
            bound = false
            runCatching { unbindService(connection) }
        }
    }

    override fun onStop() {
        super.onStop()
        if (!awaitingPermission && !bound && !isChangingConfigurations) {
            FloatingShortcutService.instance?.setBubbleVisible(true)
        }
    }

    override fun onDestroy() {
        unbindOnly()
        FloatingShortcutService.instance?.setBubbleVisible(true)
        val old = activeCapture
        activeCapture = null
        if (old != null && !old.bitmap.isRecycled) {
            old.bitmap.recycle()
        }
        super.onDestroy()
    }

    companion object {
        const val EXTRA_PRE_CAPTURED = "pre_captured"
    }
}

private data class CanvasPlacement(
    val scale: Float,
    val offsetX: Float,
    val offsetY: Float,
    val drawnWidth: Float,
    val drawnHeight: Float
)

private fun computePlacement(canvasSize: IntSize, bmpWidth: Int, bmpHeight: Int): CanvasPlacement {
    if (canvasSize.width <= 0 || canvasSize.height <= 0 || bmpWidth <= 0 || bmpHeight <= 0) {
        return CanvasPlacement(1f, 0f, 0f, bmpWidth.toFloat(), bmpHeight.toFloat())
    }
    val cw = canvasSize.width.toFloat()
    val ch = canvasSize.height.toFloat()
    val bw = bmpWidth.toFloat()
    val bh = bmpHeight.toFloat()
    val scale = minOf(cw / bw, ch / bh)
    val dw = bw * scale
    val dh = bh * scale
    return CanvasPlacement(
        scale = scale,
        offsetX = (cw - dw) * 0.5f,
        offsetY = (ch - dh) * 0.5f,
        drawnWidth = dw,
        drawnHeight = dh
    )
}

private fun findTokenAt(
    touch: Offset,
    tokens: List<ScreenToken>,
    placement: CanvasPlacement,
    slopPx: Float
): ScreenToken? {
    if (placement.scale <= 0f) return null
    val bx = (touch.x - placement.offsetX) / placement.scale
    val by = (touch.y - placement.offsetY) / placement.scale
    val slopBmp = slopPx / placement.scale

    var best: ScreenToken? = null
    var bestDist = Float.MAX_VALUE
    for (token in tokens) {
        val r = token.box
        if (bx >= r.left - slopBmp && bx <= r.right + slopBmp &&
            by >= r.top - slopBmp && by <= r.bottom + slopBmp
        ) {
            val insideExact = bx >= r.left && bx <= r.right && by >= r.top && by <= r.bottom
            val dist = if (insideExact) {
                0f
            } else {
                val cx = bx.coerceIn(r.left.toFloat(), r.right.toFloat())
                val cy = by.coerceIn(r.top.toFloat(), r.bottom.toFloat())
                hypot(bx - cx, by - cy)
            }
            if (dist < bestDist) {
                bestDist = dist
                best = token
                if (dist == 0f) break
            }
        }
    }
    return best
}

@Composable
private fun LiveTextOverlayScreen(
    capture: ScreenCaptureResult,
    showA11yTip: Boolean,
    onOpenA11ySettings: () -> Unit,
    onCopy: (String) -> Unit,
    onSave: (String) -> Unit,
    onSaveWholePassage: (String) -> Unit,
    onClose: () -> Unit
) {
    val view = LocalView.current
    val density = LocalDensity.current
    val imageBitmap = remember(capture.bitmap) { capture.bitmap.asImageBitmap() }

    var selectedIds by remember(capture) { mutableStateOf<Set<Int>>(emptySet()) }
    var lastTouchedLine by remember(capture) { mutableStateOf<Int?>(null) }
    var showFullTextSheet by remember(capture) { mutableStateOf(false) }
    var isEditingText by remember(capture) { mutableStateOf(false) }
    var editedText by remember(capture) { mutableStateOf("") }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    val joinedSelection = remember(selectedIds, capture.tokens) {
        joinSelectedTokens(capture.tokens, selectedIds)
    }

    LaunchedEffect(joinedSelection) {
        if (!isEditingText) {
            editedText = joinedSelection
        }
    }

    val activeText = (if (isEditingText) editedText else joinedSelection).trim()

    val padXPx = with(density) { 2.5.dp.toPx() }
    val padYPx = with(density) { 1.5.dp.toPx() }
    val hitSlopPx = with(density) { 7.dp.toPx() }
    val cornerPx = with(density) { 4.dp.toPx() }
    val strokeSelectedPx = with(density) { 1.6.dp.toPx() }
    val strokeIdlePx = with(density) { 0.85.dp.toPx() }

    val currentCanvasSize by rememberUpdatedState(canvasSize)
    val currentSelectedIds by rememberUpdatedState(selectedIds)

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        // Unified Canvas: draws BOTH the screenshot AND every word box in the exact same coordinate transform
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { canvasSize = it }
                .pointerInput(capture) {
                    val touchSlop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val downPos = down.position
                        var prevPos = downPos
                        var dragging = false
                        var dragAddMode = true
                        val touchedDuringDrag = HashSet<Int>()

                        fun applyTokenHit(token: ScreenToken, addMode: Boolean) {
                            if (touchedDuringDrag.add(token.id)) {
                                isEditingText = false
                                lastTouchedLine = token.lineIndex
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                selectedIds = if (addMode) {
                                    currentSelectedIds + token.id
                                } else {
                                    currentSelectedIds - token.id
                                }
                            }
                        }

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull() ?: break
                            if (!change.pressed) {
                                if (!dragging) {
                                    val placement = computePlacement(
                                        currentCanvasSize,
                                        capture.bitmap.width,
                                        capture.bitmap.height
                                    )
                                    val hit = findTokenAt(downPos, capture.tokens, placement, hitSlopPx)
                                    if (hit != null) {
                                        isEditingText = false
                                        lastTouchedLine = hit.lineIndex
                                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                        selectedIds = if (hit.id in currentSelectedIds) {
                                            currentSelectedIds - hit.id
                                        } else {
                                            currentSelectedIds + hit.id
                                        }
                                    }
                                }
                                break
                            }

                            val pos = change.position
                            if (!dragging && (pos - downPos).getDistance() > touchSlop) {
                                dragging = true
                                val placement = computePlacement(
                                    currentCanvasSize,
                                    capture.bitmap.width,
                                    capture.bitmap.height
                                )
                                val firstHit = findTokenAt(downPos, capture.tokens, placement, hitSlopPx)
                                    ?: findTokenAt(pos, capture.tokens, placement, hitSlopPx)
                                dragAddMode = firstHit?.let { it.id !in currentSelectedIds } ?: true
                                if (firstHit != null) {
                                    applyTokenHit(firstHit, dragAddMode)
                                }
                                prevPos = downPos
                            }

                            if (dragging) {
                                change.consume()
                                val placement = computePlacement(
                                    currentCanvasSize,
                                    capture.bitmap.width,
                                    capture.bitmap.height
                                )
                                val dist = (pos - prevPos).getDistance()
                                val steps = maxOf(1, (dist / 18f).toInt())
                                for (s in 1..steps) {
                                    val t = s.toFloat() / steps.toFloat()
                                    val sample = Offset(
                                        prevPos.x + (pos.x - prevPos.x) * t,
                                        prevPos.y + (pos.y - prevPos.y) * t
                                    )
                                    val hit = findTokenAt(sample, capture.tokens, placement, hitSlopPx)
                                    if (hit != null) {
                                        applyTokenHit(hit, dragAddMode)
                                    }
                                }
                                prevPos = pos
                            }
                        }
                    }
                }
        ) {
            val placement = computePlacement(
                IntSize(size.width.roundToInt(), size.height.roundToInt()),
                capture.bitmap.width,
                capture.bitmap.height
            )
            val dstOffset = IntOffset(placement.offsetX.roundToInt(), placement.offsetY.roundToInt())
            val dstSize = IntSize(placement.drawnWidth.roundToInt(), placement.drawnHeight.roundToInt())

            drawImage(
                image = imageBitmap,
                dstOffset = dstOffset,
                dstSize = dstSize
            )

            drawRect(
                color = Color.Black.copy(alpha = 0.28f),
                topLeft = Offset(placement.offsetX, placement.offsetY),
                size = Size(placement.drawnWidth, placement.drawnHeight)
            )

            for (token in capture.tokens) {
                val isSelected = token.id in selectedIds
                val left = placement.offsetX + token.box.left * placement.scale - padXPx
                val top = placement.offsetY + token.box.top * placement.scale - padYPx
                val w = (token.box.width() * placement.scale + padXPx * 2f).coerceAtLeast(12f)
                val h = (token.box.height() * placement.scale + padYPx * 2f).coerceAtLeast(12f)

                drawRoundRect(
                    color = if (isSelected) Color(0xD861457B) else Color(0x36FFFFFF),
                    topLeft = Offset(left, top),
                    size = Size(w, h),
                    cornerRadius = CornerRadius(cornerPx, cornerPx),
                    style = Fill
                )
                drawRoundRect(
                    color = if (isSelected) Color(0xFFE5CCFF) else Color(0x80FFFFFF),
                    topLeft = Offset(left, top),
                    size = Size(w, h),
                    cornerRadius = CornerRadius(cornerPx, cornerPx),
                    style = Stroke(width = if (isSelected) strokeSelectedPx else strokeIdlePx)
                )
            }
        }

        // Top floating toolbar
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color(0xDE1E1926),
                    border = BorderStroke(1.dp, Color(0x44DDC3F5))
                ) {
                    Text(
                        text = when {
                            capture.tokens.isEmpty() -> "未识别到英文词块，可点右侧「自由复制」"
                            selectedIds.isEmpty() -> "点选单词，或手指滑动连选短语/句子"
                            else -> "已选 ${selectedIds.size} 个词"
                        },
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (capture.fullText.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color(0xE6302210),
                            border = BorderStroke(1.dp, Color(0x88E7B95A)),
                            modifier = Modifier.clickable { onSaveWholePassage(capture.fullText) }
                        ) {
                            Text(
                                text = "👑 整页存短文",
                                color = Color(0xFFF6D383),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color(0xDE1E1926),
                            border = BorderStroke(1.dp, Color(0x44DDC3F5)),
                            modifier = Modifier.clickable { showFullTextSheet = !showFullTextSheet }
                        ) {
                            Text(
                                text = if (showFullTextSheet) "返回画面" else "自由复制",
                                color = Color(0xFFDDC3F5),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Color(0xDE1E1926),
                        border = BorderStroke(1.dp, Color(0x44FFFFFF))
                    ) {
                        IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "关闭",
                                tint = Color.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            if (showA11yTip && selectedIds.isEmpty() && !showFullTextSheet) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color(0xE6281F36),
                    border = BorderStroke(1.dp, Color(0x66DDC3F5)),
                    modifier = Modifier.clickable { onOpenA11ySettings() }
                ) {
                    Text(
                        text = "提示：开启无障碍取词后可永久免录屏弹窗，点此去开启 →",
                        color = Color(0xFFE9D7FC),
                        fontSize = 11.sp,
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 6.dp)
                    )
                }
            }
        }

        // Optional full-text sheet for arbitrary CJK/mixed drag-copying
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
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "长按可自由拖选任意文字（选中后也可直接点下方收藏）",
                        color = Color(0xFFDDC3F5),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    SelectionContainer(modifier = Modifier.weight(1f, fill = false)) {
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

        // Bottom floating action bar when words/phrases/sentences are selected
        if (selectedIds.isNotEmpty() && !showFullTextSheet) {
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                shape = RoundedCornerShape(18.dp),
                color = Color(0xF71E1926),
                border = BorderStroke(1.dp, Color(0x66DDC3F5))
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (isEditingText) {
                        OutlinedTextField(
                            value = editedText,
                            onValueChange = { editedText = it },
                            minLines = 1,
                            maxLines = 3,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                focusedBorderColor = Color(0xFFDDC3F5),
                                unfocusedBorderColor = Color(0x66DDC3F5),
                                cursorColor = Color(0xFFDDC3F5)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = activeText,
                                color = Color.White,
                                fontSize = if (activeText.length > 36) 14.sp else 16.sp,
                                lineHeight = 20.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(max = 68.dp)
                                    .clickable {
                                        editedText = joinedSelection
                                        isEditingText = true
                                    }
                            )

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                val targetLine = lastTouchedLine
                                    ?: capture.tokens.firstOrNull { it.id in selectedIds }?.lineIndex
                                if (targetLine != null) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = Color(0x33DDC3F5),
                                        modifier = Modifier
                                            .padding(horizontal = 4.dp)
                                            .clickable {
                                                val lineIds = capture.tokens
                                                    .filter { it.lineIndex == targetLine }
                                                    .map { it.id }
                                                    .toSet()
                                                selectedIds = selectedIds + lineIds
                                                isEditingText = false
                                            }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                Icons.Default.SelectAll,
                                                contentDescription = "选整行",
                                                tint = Color(0xFFDDC3F5),
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Spacer(Modifier.width(3.dp))
                                            Text("整行", color = Color(0xFFDDC3F5), fontSize = 11.sp, fontWeight = FontWeight.Medium)
                                        }
                                    }
                                }

                                IconButton(
                                    onClick = {
                                        editedText = joinedSelection
                                        isEditingText = !isEditingText
                                    },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Edit,
                                        contentDescription = "微调文字",
                                        tint = Color(0xFFC2B6CD),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }

                                IconButton(
                                    onClick = {
                                        selectedIds = emptySet()
                                        isEditingText = false
                                    },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(
                                        Icons.Default.DeleteSweep,
                                        contentDescription = "清空",
                                        tint = Color(0xFFC2B6CD),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            enabled = activeText.isNotEmpty(),
                            onClick = { onCopy(activeText) },
                            border = BorderStroke(1.dp, Color(0x88DDC3F5)),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                Icons.Default.ContentCopy,
                                contentDescription = null,
                                tint = Color(0xFFDDC3F5),
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("复制", color = Color.White, fontWeight = FontWeight.SemiBold)
                        }

                        Button(
                            enabled = activeText.isNotEmpty(),
                            onClick = {
                                onSave(activeText)
                                selectedIds = emptySet()
                                isEditingText = false
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF61457B)),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            modifier = Modifier.weight(1.35f)
                        ) {
                            Icon(
                                Icons.Default.BookmarkAdd,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("收藏到单词本", color = Color.White, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}
