package com.leilei.vocabulary

import android.os.Bundle
import android.speech.tts.TextToSpeech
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
            tts?.language = Locale.US
            ttsReady = true
        }
    }

    private fun speak(text: String) {
        if (!ttsReady) return
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, text)
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }
}
