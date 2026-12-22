package com.leilei.vocabulary.shortcut

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.leilei.vocabulary.data.ApiClient
import com.leilei.vocabulary.data.AppPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch

object QuickAddHelper {
    private val _wordSavedEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val wordSavedEvents: SharedFlow<Unit> = _wordSavedEvents.asSharedFlow()

    fun saveWord(context: Context, rawText: String?, onComplete: (() -> Unit)? = null) {
        val appContext = context.applicationContext
        val text = rawText?.trim().orEmpty()
        if (text.isEmpty()) {
            showToast(appContext, "剪贴板里没有文字，请先复制单词")
            onComplete?.invoke()
            return
        }

        val prefs = AppPreferences(appContext)
        if (prefs.authToken.isNullOrBlank()) {
            showToast(appContext, "请先打开累累单词本并登录")
            onComplete?.invoke()
            return
        }

        val apiClient = ApiClient(prefs)
        CoroutineScope(Dispatchers.IO).launch {
            val message = try {
                val res = apiClient.addWord(text)
                _wordSavedEvents.tryEmit(Unit)
                if (res.status == "added") {
                    "已添加到累累单词本：${res.word.text}"
                } else {
                    "已在单词本中：${res.word.text}"
                }
            } catch (e: Exception) {
                "保存失败：${e.message ?: "请检查网络"}"
            }
            showToast(appContext, message)
            onComplete?.let { Handler(Looper.getMainLooper()).post(it) }
        }
    }

    private fun showToast(context: Context, text: String) {
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
        }
    }
}
