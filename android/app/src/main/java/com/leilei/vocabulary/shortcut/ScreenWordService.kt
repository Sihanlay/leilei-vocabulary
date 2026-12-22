package com.leilei.vocabulary.shortcut

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Binder
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.WindowManager
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions

class ScreenWordService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var result: ((ScreenCaptureResult?, String?) -> Unit)? = null
    private val callback = object : MediaProjection.Callback() {
        override fun onStop() {
            if (projection != null) complete(error = "截图已取消")
        }
    }

    override fun onCreate() {
        super.onCreate()
        val channel = "screen_word"
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(channel, "截图取词", NotificationManager.IMPORTANCE_LOW)
        )
        startForeground(
            1002,
            Notification.Builder(this, channel)
                .setSmallIcon(android.R.drawable.ic_menu_camera)
                .setContentTitle("正在截图取词")
                .build()
        )
        handler.postDelayed({ complete(error = "截图取词超时，请重试") }, 15000)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_NOT_STICKY
    override fun onBind(intent: Intent) = CaptureBinder()

    inner class CaptureBinder : Binder() {
        @Suppress("DEPRECATION")
        fun capture(data: Intent, deliver: (ScreenCaptureResult?, String?) -> Unit) {
            result = deliver
            try {
                val manager = getSystemService(MediaProjectionManager::class.java)
                val session = checkNotNull(manager.getMediaProjection(Activity.RESULT_OK, data))
                projection = session
                session.registerCallback(callback, handler)
                val metrics = DisplayMetrics()
                getSystemService(WindowManager::class.java).defaultDisplay.getRealMetrics(metrics)
                val frames = ImageReader.newInstance(
                    metrics.widthPixels, metrics.heightPixels, PixelFormat.RGBA_8888, 2
                )
                reader = frames
                frames.setOnImageAvailableListener(::readFrame, handler)
                display = checkNotNull(session.createVirtualDisplay(
                    "ScreenWord", frames.width, frames.height, metrics.densityDpi,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, frames.surface, null, handler
                ))
            } catch (_: RuntimeException) {
                complete(error = "无法截图，请重新授权")
            }
        }
    }

    private fun readFrame(frames: ImageReader) {
        if (frames !== reader) return
        try {
            val bitmap = frames.acquireLatestImage()?.use { it.toBitmap() } ?: return
            stopCapture()
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            recognizer.process(InputImage.fromBitmap(bitmap, 0)).addOnCompleteListener { task ->
                recognizer.close()
                if (result == null) {
                    bitmap.recycle()
                    return@addOnCompleteListener
                }
                if (!task.isSuccessful) {
                    bitmap.recycle()
                    complete(error = "文字识别失败，请重试")
                } else {
                    val tokens = mutableListOf<ScreenToken>()
                    var nextId = 0
                    for (block in task.result.textBlocks) {
                        for (line in block.lines) {
                            for (element in line.elements) {
                                val box = element.boundingBox ?: continue
                                val text = cleanTokenText(element.text)
                                if (text.isNotEmpty()) {
                                    tokens.add(ScreenToken(id = nextId++, text = text, box = box))
                                }
                            }
                        }
                    }
                    if (tokens.isEmpty()) {
                        bitmap.recycle()
                        complete(error = "未识别到可点选文字，部分应用禁止截图")
                    } else {
                        complete(
                            captureResult = ScreenCaptureResult(
                                bitmap = bitmap,
                                tokens = tokens,
                                fullText = task.result.text
                            )
                        )
                    }
                }
            }
        } catch (_: RuntimeException) {
            complete(error = "无法读取截图，请重试")
        }
    }

    private fun Image.toBitmap(): Bitmap {
        val plane = planes[0]
        val padded = Bitmap.createBitmap(plane.rowStride / plane.pixelStride, height, Bitmap.Config.ARGB_8888)
        padded.copyPixelsFromBuffer(plane.buffer)
        if (padded.width == width) return padded
        return Bitmap.createBitmap(padded, 0, 0, width, height).also { padded.recycle() }
    }

    private fun stopCapture() {
        display?.release()
        display = null
        reader?.close()
        reader = null
        projection?.unregisterCallback(callback)
        projection?.stop()
        projection = null
    }

    private fun complete(captureResult: ScreenCaptureResult? = null, error: String? = null) {
        stopCapture()
        val deliver = result
        result = null
        deliver?.invoke(captureResult, error)
        stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        result = null
        stopCapture()
        super.onDestroy()
    }
}
