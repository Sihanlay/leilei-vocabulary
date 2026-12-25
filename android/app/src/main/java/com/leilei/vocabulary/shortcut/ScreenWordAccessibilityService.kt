package com.leilei.vocabulary.shortcut

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.provider.Settings
import android.view.Display
import android.view.accessibility.AccessibilityEvent

class ScreenWordAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Intentionally empty: zero background monitoring, only captures on explicit user gesture.
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (instance === this) {
            instance = null
        }
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
        }
        super.onDestroy()
    }

    fun captureScreen(onDone: (ScreenCaptureResult?, String?) -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            onDone(null, "当前系统版本低于 Android 11，将使用录屏授权取词")
            return
        }
        try {
            takeScreenshot(
                Display.DEFAULT_DISPLAY,
                mainExecutor,
                object : TakeScreenshotCallback {
                    override fun onSuccess(screenshot: ScreenshotResult) {
                        val hwBuffer = screenshot.hardwareBuffer
                        val softwareBitmap = try {
                            Bitmap.wrapHardwareBuffer(hwBuffer, screenshot.colorSpace)
                                ?.copy(Bitmap.Config.ARGB_8888, false)
                        } catch (_: Throwable) {
                            null
                        } finally {
                            hwBuffer.close()
                        }

                        if (softwareBitmap == null) {
                            onDone(null, "读取画面像素失败，请重试")
                            return
                        }
                        OcrProcessor.recognize(softwareBitmap, onDone)
                    }

                    override fun onFailure(errorCode: Int) {
                        val msg = when (errorCode) {
                            ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT -> "截屏太快啦，请隔半秒再按"
                            ERROR_TAKE_SCREENSHOT_SECURE_WINDOW -> "当前页面开启了隐私防截屏保护"
                            else -> "无障碍取词失败 ($errorCode)，请重试"
                        }
                        onDone(null, msg)
                    }
                }
            )
        } catch (e: Throwable) {
            onDone(null, e.message ?: "无障碍截屏异常")
        }
    }

    companion object {
        @Volatile
        var instance: ScreenWordAccessibilityService? = null
            private set

        fun canCapture(): Boolean =
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && instance != null

        fun isEnabledInSettings(context: Context): Boolean {
            if (instance != null) return true
            val expected = ComponentName(context, ScreenWordAccessibilityService::class.java)
            val raw = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            return raw.split(':').any { ComponentName.unflattenFromString(it) == expected }
        }
    }
}
