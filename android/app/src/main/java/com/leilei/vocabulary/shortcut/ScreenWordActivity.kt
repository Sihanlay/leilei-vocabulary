package com.leilei.vocabulary.shortcut

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.os.IBinder
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.leilei.vocabulary.data.AppPreferences

class ScreenWordActivity : ComponentActivity() {
    private var bound = false
    private var consent: Intent? = null
    private var picker: AlertDialog? = null
    private val serviceIntent by lazy { Intent(this, ScreenWordService::class.java) }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            val data = consent ?: return
            consent = null
            (binder as ScreenWordService.CaptureBinder).capture(data) { words, error ->
                disconnect()
                if (isFinishing || isDestroyed) return@capture
                if (error != null) {
                    fail(error)
                } else {
                    picker = AlertDialog.Builder(this@ScreenWordActivity)
                        .setTitle("点选一个单词收藏")
                        .setItems(words.toTypedArray()) { _, index ->
                            QuickAddHelper.saveWord(this@ScreenWordActivity, words[index])
                        }
                        .setNegativeButton("取消", null)
                        .setOnDismissListener { finish() }
                        .show()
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
        if (savedInstanceState != null) {
            finish()
        } else if (AppPreferences(this).authToken.isNullOrBlank()) {
            fail("请先打开累累单词本并登录")
        } else {
            val manager = getSystemService(MediaProjectionManager::class.java)
            requestCapture.launch(manager.createScreenCaptureIntent())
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
        picker?.dismiss()
        super.onDestroy()
    }
}
