package com.leilei.vocabulary.shortcut

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.WindowManager

class ScreenWordService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var pendingCallback: ((ScreenCaptureResult?, String?) -> Unit)? = null
    private var captureTimeoutRunnable: Runnable? = null

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            handler.post {
                val cb = pendingCallback
                pendingCallback = null
                cb?.invoke(null, "屏幕共享已结束")
                teardownSession()
                stopSelf()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        val channel = "screen_word"
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(channel, "屏幕取词", NotificationManager.IMPORTANCE_LOW)
        )
        val notification = Notification.Builder(this, channel)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("累累单词本屏幕取词已就绪")
            .setContentText("长按悬浮球即可免弹窗识别当前页面文字")
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(1002, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(1002, notification)
        }
        activeInstance = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_NOT_STICKY
    override fun onBind(intent: Intent) = CaptureBinder()

    inner class CaptureBinder : Binder() {
        fun startAndCapture(data: Intent, deliver: (ScreenCaptureResult?, String?) -> Unit) {
            setupProjectionAndCapture(data, deliver)
        }
    }

    @Suppress("DEPRECATION")
    private fun setupProjectionAndCapture(
        data: Intent,
        deliver: (ScreenCaptureResult?, String?) -> Unit
    ) {
        teardownSession()
        pendingCallback = deliver
        try {
            val manager = getSystemService(MediaProjectionManager::class.java)
            val session = checkNotNull(manager.getMediaProjection(Activity.RESULT_OK, data))
            projection = session
            session.registerCallback(projectionCallback, handler)

            val metrics = DisplayMetrics()
            getSystemService(WindowManager::class.java).defaultDisplay.getRealMetrics(metrics)
            val frames = ImageReader.newInstance(
                metrics.widthPixels, metrics.heightPixels, PixelFormat.RGBA_8888, 2
            )
            reader = frames
            display = checkNotNull(
                session.createVirtualDisplay(
                    "ScreenWord",
                    frames.width,
                    frames.height,
                    metrics.densityDpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    frames.surface,
                    null,
                    handler
                )
            )

            // Wait 220ms so the system MediaProjection permission dialog fade-out animation finishes completely
            handler.postDelayed({ grabNextCleanFrame(preferFresh = true) }, 220L)
        } catch (_: RuntimeException) {
            pendingCallback = null
            teardownSession()
            deliver(null, "无法建立屏幕取词会话，请重新授权")
            stopSelf()
        }
    }

    fun captureFromActiveSession(deliver: (ScreenCaptureResult?, String?) -> Unit) {
        handler.post {
            val frames = reader
            if (projection == null || display == null || frames == null) {
                deliver(null, "取词会话已失效，请重试")
                return@post
            }
            if (pendingCallback != null) {
                deliver(null, "正在识别中，请稍候")
                return@post
            }
            pendingCallback = deliver
            grabNextCleanFrame(preferFresh = false)
        }
    }

    private fun grabNextCleanFrame(preferFresh: Boolean) {
        val frames = reader
        if (frames == null) {
            finishCurrentRequest(null, "无法读取画面")
            return
        }

        cancelTimeout()

        // Drain queued frames; keep the newest one as fallback in case the screen is completely static
        var latestFallback: Bitmap? = null
        try {
            while (true) {
                val img = frames.acquireLatestImage() ?: break
                val bmp = img.use { it.toBitmap() }
                latestFallback?.recycle()
                latestFallback = bmp
            }
        } catch (_: Throwable) {
            // Ignore transient acquire errors
        }

        if (!preferFresh && latestFallback != null) {
            // Give SurfaceFlinger 70ms to push a brand-new frame (after floating ball was hidden);
            // if no new frame arrives because screen is static, use latestFallback if recent, or wait briefly.
            var settled = false
            frames.setOnImageAvailableListener({ r ->
                if (settled || r !== reader) return@setOnImageAvailableListener
                val fresh = runCatching { r.acquireLatestImage()?.use { it.toBitmap() } }.getOrNull()
                if (fresh != null) {
                    settled = true
                    r.setOnImageAvailableListener(null, null)
                    cancelTimeout()
                    latestFallback?.recycle()
                    latestFallback = null
                    OcrProcessor.recognize(fresh) { res, err -> finishCurrentRequest(res, err) }
                }
            }, handler)

            val fallbackRunnable = Runnable {
                if (settled) return@Runnable
                settled = true
                frames.setOnImageAvailableListener(null, null)
                val bmp = latestFallback
                latestFallback = null
                if (bmp != null) {
                    OcrProcessor.recognize(bmp) { res, err -> finishCurrentRequest(res, err) }
                } else {
                    finishCurrentRequest(null, "取词超时，请重试")
                }
            }
            captureTimeoutRunnable = fallbackRunnable
            handler.postDelayed(fallbackRunnable, 140L)
            return
        }

        // Initial capture right after dialog dismissed: if we already got a post-220ms frame and nothing newer arrives in 160ms, use it
        var done = false
        frames.setOnImageAvailableListener({ r ->
            if (done || r !== reader) return@setOnImageAvailableListener
            val fresh = runCatching { r.acquireLatestImage()?.use { it.toBitmap() } }.getOrNull()
            if (fresh != null) {
                done = true
                r.setOnImageAvailableListener(null, null)
                cancelTimeout()
                latestFallback?.recycle()
                latestFallback = null
                OcrProcessor.recognize(fresh) { res, err -> finishCurrentRequest(res, err) }
            }
        }, handler)

        val timeoutRunnable = Runnable {
            if (done) return@Runnable
            done = true
            frames.setOnImageAvailableListener(null, null)
            val bmp = latestFallback
            latestFallback = null
            if (bmp != null) {
                OcrProcessor.recognize(bmp) { res, err -> finishCurrentRequest(res, err) }
            } else {
                finishCurrentRequest(null, "截图取词超时，请重试")
            }
        }
        captureTimeoutRunnable = timeoutRunnable
        handler.postDelayed(timeoutRunnable, if (latestFallback != null) 160L else 3500L)
    }

    private fun cancelTimeout() {
        captureTimeoutRunnable?.let { handler.removeCallbacks(it) }
        captureTimeoutRunnable = null
    }

    private fun finishCurrentRequest(captureResult: ScreenCaptureResult?, error: String?) {
        cancelTimeout()
        reader?.setOnImageAvailableListener(null, null)
        val deliver = pendingCallback
        pendingCallback = null
        deliver?.invoke(captureResult, error)
    }

    private fun Image.toBitmap(): Bitmap {
        val plane = planes[0]
        val rowPaddingBytes = plane.rowStride - plane.pixelStride * width
        val bufferWidth = width + maxOf(0, rowPaddingBytes / plane.pixelStride)
        val padded = Bitmap.createBitmap(bufferWidth, height, Bitmap.Config.ARGB_8888)
        plane.buffer.rewind()
        padded.copyPixelsFromBuffer(plane.buffer)
        if (padded.width == width) return padded
        return Bitmap.createBitmap(padded, 0, 0, width, height).also { padded.recycle() }
    }

    private fun teardownSession() {
        cancelTimeout()
        reader?.setOnImageAvailableListener(null, null)
        display?.release()
        display = null
        reader?.close()
        reader = null
        projection?.unregisterCallback(projectionCallback)
        projection?.stop()
        projection = null
        if (activeInstance === this) {
            activeInstance = null
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        pendingCallback = null
        teardownSession()
        super.onDestroy()
    }

    companion object {
        @Volatile
        var activeInstance: ScreenWordService? = null
            private set

        fun hasActiveSession(): Boolean {
            val svc = activeInstance ?: return false
            return svc.projection != null && svc.display != null && svc.reader != null
        }

        fun stopActive(context: Context) {
            context.stopService(Intent(context, ScreenWordService::class.java))
        }
    }
}
