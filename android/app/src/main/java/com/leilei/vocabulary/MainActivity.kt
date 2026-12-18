package com.leilei.vocabulary

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.leilei.vocabulary.data.ApiClient
import com.leilei.vocabulary.data.AppPreferences
import com.leilei.vocabulary.ui.AuthScreen
import com.leilei.vocabulary.ui.WordbookScreen
import com.leilei.vocabulary.ui.theme.LeileiVocabularyTheme
import java.util.Locale

class MainActivity : ComponentActivity(), TextToSpeech.OnInitListener {
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var mediaPlayer: MediaPlayer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)

        val prefs = AppPreferences(applicationContext)
        val apiClient = ApiClient(prefs)

        setContent {
            LeileiVocabularyTheme {
                var isAuthenticated by remember { mutableStateOf(!prefs.authToken.isNullOrBlank()) }
                if (isAuthenticated) {
                    WordbookScreen(
                        prefs = prefs,
                        apiClient = apiClient,
                        onSpeak = { word -> speak(word) },
                        onLoggedOut = { isAuthenticated = false }
                    )
                } else {
                    AuthScreen(
                        prefs = prefs,
                        apiClient = apiClient,
                        onAuthenticated = { isAuthenticated = true }
                    )
                }
            }
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val candidates = listOf(Locale.US, Locale.UK, Locale.ENGLISH)
            for (locale in candidates) {
                val res = tts?.setLanguage(locale) ?: TextToSpeech.LANG_NOT_SUPPORTED
                if (res != TextToSpeech.LANG_MISSING_DATA && res != TextToSpeech.LANG_NOT_SUPPORTED) {
                    ttsReady = true
                    break
                }
            }
        }
    }

    private fun speak(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return

        if (ttsReady && tts != null) {
            val result = tts?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, clean)
            if (result == TextToSpeech.SUCCESS) return
        }

        // Fallback to online pronunciation audio when system TTS is unavailable or lacks English voice
        playOnlinePronunciation(clean)
    }

    private fun playOnlinePronunciation(text: String) {
        runCatching {
            mediaPlayer?.release()
            val url = "https://dict.youdao.com/dictvoice?audio=${Uri.encode(text)}&type=2"
            mediaPlayer = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .build()
                )
                setDataSource(url)
                setOnPreparedListener { it.start() }
                setOnCompletionListener {
                    it.release()
                    if (mediaPlayer === it) mediaPlayer = null
                }
                setOnErrorListener { mp, _, _ ->
                    mp.release()
                    if (mediaPlayer === mp) mediaPlayer = null
                    Toast.makeText(this@MainActivity, "无法播放发音，请检查系统 TTS 或网络", Toast.LENGTH_SHORT).show()
                    true
                }
                prepareAsync()
            }
        }.onFailure {
            Toast.makeText(this, "无法播放发音，请检查系统 TTS 或网络", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        mediaPlayer?.release()
        mediaPlayer = null
        super.onDestroy()
    }
}
