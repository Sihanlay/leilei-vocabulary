package com.leilei.vocabulary.shortcut

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Outline
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.widget.ImageView
import android.widget.Toast
import com.leilei.vocabulary.MainActivity
import com.leilei.vocabulary.R
import com.leilei.vocabulary.data.AppPreferences
import kotlin.math.abs

class FloatingShortcutService : Service() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var floatingView: View? = null
    private var capturing = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        startForeground(NOTIFICATION_ID, buildNotification())
        showFloatingButton()
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
        }
        mainHandler.removeCallbacksAndMessages(null)
        floatingView?.let { windowManager?.removeView(it) }
        floatingView = null
        ScreenWordService.stopActive(this)
        super.onDestroy()
    }

    fun setBubbleVisible(visible: Boolean) {
        mainHandler.post {
            floatingView?.visibility = if (visible) View.VISIBLE else View.INVISIBLE
        }
    }

    private fun showFloatingButton() {
        if (!Settings.canDrawOverlays(this) || floatingView != null) return

        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        windowManager = wm

        val sizePx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 48f, resources.displayMetrics).toInt()
        val button = ImageView(this).apply {
            setImageResource(R.drawable.app_logo)
            scaleType = ImageView.ScaleType.CENTER_CROP
            elevation = 10f
            isHapticFeedbackEnabled = true
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setOval(0, 0, view.width, view.height)
                }
            }
            foreground = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setStroke(3, Color.parseColor("#DDC3F5"))
            }
        }

        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            layoutType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 24
            y = 360
        }

        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false
        var longPressTriggered = false
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        val longPressRunnable = Runnable {
            if (!moved && !longPressTriggered) {
                longPressTriggered = true
                button.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                triggerScreenWordCapture()
            }
        }

        button.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    longPressTriggered = false
                    button.animate().scaleX(0.92f).scaleY(0.92f).setDuration(90L).start()
                    mainHandler.postDelayed(longPressRunnable, 360L)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (longPressTriggered) return@setOnTouchListener true
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (!moved && abs(dx) <= touchSlop && abs(dy) <= touchSlop) return@setOnTouchListener true
                    moved = true
                    mainHandler.removeCallbacks(longPressRunnable)
                    button.animate().scaleX(1f).scaleY(1f).setDuration(90L).start()
                    params.x = initialX + dx
                    params.y = initialY + dy
                    wm.updateViewLayout(button, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    mainHandler.removeCallbacks(longPressRunnable)
                    button.animate().scaleX(1f).scaleY(1f).setDuration(90L).start()
                    if (!moved && !longPressTriggered) {
                        val intent = Intent(this, ClipboardCaptureActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                        }
                        startActivity(intent)
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    mainHandler.removeCallbacks(longPressRunnable)
                    button.animate().scaleX(1f).scaleY(1f).setDuration(90L).start()
                    true
                }
                else -> false
            }
        }

        floatingView = button
        wm.addView(button, params)
    }

    private fun triggerScreenWordCapture() {
        if (capturing) return
        if (AppPreferences(this).authToken.isNullOrBlank()) {
            Toast.makeText(this, "请先打开累累单词本并登录", Toast.LENGTH_SHORT).show()
            return
        }

        val a11y = ScreenWordAccessibilityService.instance
        if (a11y != null && ScreenWordAccessibilityService.canCapture()) {
            capturing = true
            floatingView?.visibility = View.INVISIBLE
            // Wait 2 frames (~45ms) so the floating bubble disappears completely from the screenshot
            mainHandler.postDelayed({
                a11y.captureScreen { result, error ->
                    capturing = false
                    if (result != null) {
                        ScreenCaptureHolder.store(result)
                        openOverlayActivity(preCaptured = true)
                    } else {
                        floatingView?.visibility = View.VISIBLE
                        Toast.makeText(this, error ?: "页面取词失败", Toast.LENGTH_SHORT).show()
                    }
                }
            }, 45L)
            return
        }

        val activeProjection = ScreenWordService.activeInstance
        if (activeProjection != null && ScreenWordService.hasActiveSession()) {
            capturing = true
            floatingView?.visibility = View.INVISIBLE
            mainHandler.postDelayed({
                activeProjection.captureFromActiveSession { result, error ->
                    capturing = false
                    if (result != null) {
                        ScreenCaptureHolder.store(result)
                        openOverlayActivity(preCaptured = true)
                    } else {
                        floatingView?.visibility = View.VISIBLE
                        Toast.makeText(this, error ?: "页面取词失败", Toast.LENGTH_SHORT).show()
                    }
                }
            }, 45L)
            return
        }

        // First-time fallback when Accessibility isn't enabled yet: request full-screen MediaProjection once
        floatingView?.visibility = View.INVISIBLE
        openOverlayActivity(preCaptured = false)
    }

    private fun openOverlayActivity(preCaptured: Boolean) {
        val intent = Intent(this, ScreenWordActivity::class.java).apply {
            putExtra(ScreenWordActivity.EXTRA_PRE_CAPTURED, preCaptured)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        startActivity(intent)
    }

    private fun buildNotification(): Notification {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "悬浮快捷收藏",
                NotificationManager.IMPORTANCE_LOW
            )
            manager.createNotificationChannel(channel)
        }

        val captureIntent = Intent(this, ClipboardCaptureActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        }
        val capturePending = PendingIntent.getActivity(
            this,
            1,
            captureIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val openPending = PendingIntent.getActivity(
            this,
            2,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

        return builder
            .setSmallIcon(android.R.drawable.ic_menu_edit)
            .setContentTitle("累累单词本快捷按钮运行中")
            .setContentText("轻点收藏剪贴板，长按即刻读取当前页面文字")
            .setContentIntent(openPending)
            .addAction(
                Notification.Action.Builder(null, "立即收藏剪贴板", capturePending).build()
            )
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "leilei_floating_shortcut"
        private const val NOTIFICATION_ID = 1001

        @Volatile
        var instance: FloatingShortcutService? = null
            private set

        fun start(context: Context) {
            val intent = Intent(context, FloatingShortcutService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, FloatingShortcutService::class.java))
            ScreenWordService.stopActive(context)
        }
    }
}
