package com.leilei.vocabulary.shortcut

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.leilei.vocabulary.data.ApiClient
import com.leilei.vocabulary.data.ApiException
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

    fun isArticleOrPassage(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.contains('\n') && trimmed.length > 60) return true
        val words = trimmed.split(Regex("\\s+")).count { it.isNotEmpty() }
        return trimmed.length > 130 || words >= 22
    }

    fun saveWord(
        context: Context,
        rawText: String?,
        onComplete: (() -> Unit)? = null
    ) {
        val text = rawText?.trim().orEmpty()
        if (isArticleOrPassage(text)) {
            savePassage(context, text, title = "", source = "快捷采集", onComplete = onComplete)
            return
        }

        val appContext = context.applicationContext
        if (text.isEmpty()) {
            showToast(appContext, "剪贴板里没有文字，请先复制单词或文章")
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

    fun savePassage(
        context: Context,
        rawContent: String?,
        title: String = "",
        source: String = "",
        onComplete: (() -> Unit)? = null
    ) {
        val appContext = context.applicationContext
        val content = rawContent?.trim().orEmpty()
        if (content.isEmpty()) {
            showToast(appContext, "未获取到文章内容")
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
                val res = apiClient.addPassage(content = content, title = title, source = source)
                _wordSavedEvents.tryEmit(Unit)
                if (res.status == "added") {
                    "👑 已收藏到短文精读：《${res.passage.title}》"
                } else {
                    "👑 该文章已在短文精读库中：《${res.passage.title}》"
                }
            } catch (e: ApiException) {
                if (e.code == "VIP_REQUIRED" || e.statusCode == 403) {
                    "👑 整篇短文收集为 VIP 专属功能，请打开 App 激活 VIP"
                } else {
                    "保存短文失败：${e.message ?: "请检查网络"}"
                }
            } catch (e: Exception) {
                "保存短文失败：${e.message ?: "请检查网络"}"
            }
            showToast(appContext, message)
            onComplete?.let { Handler(Looper.getMainLooper()).post(it) }
        }
    }

    private fun showToast(context: Context, text: String) {
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(context, text, Toast.LENGTH_LONG).show()
        }
    }
}
