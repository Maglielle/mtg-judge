package com.example.mtgjudge

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

/** 回答の音声読み上げ（端末の TextToSpeech、日本語）。 */
class Speaker(context: Context) : TextToSpeech.OnInitListener {

    private val tts = TextToSpeech(context.applicationContext, this)
    private var ready = false
    private var pending: String? = null
    private var lastUtteranceId: String? = null

    private val _speaking = MutableStateFlow(false)
    val speaking: StateFlow<Boolean> = _speaking

    /** 初期化に失敗した（日本語の音声データが無い等）ときの説明。 */
    var unavailableReason: String? = null
        private set

    override fun onInit(status: Int) {
        if (status != TextToSpeech.SUCCESS) {
            unavailableReason = "音声読み上げエンジンを初期化できませんでした。"
            return
        }
        val result = tts.setLanguage(Locale.JAPAN)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            unavailableReason = "日本語の読み上げ音声がありません。端末の設定でダウンロードしてください。"
            return
        }
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                _speaking.value = true
            }

            override fun onDone(utteranceId: String?) {
                if (utteranceId == lastUtteranceId) _speaking.value = false
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                _speaking.value = false
            }

            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                _speaking.value = false
            }
        })
        ready = true
        pending?.let { speak(it) }
        pending = null
    }

    fun speak(answer: String) {
        if (!ready) {
            pending = answer
            return
        }
        val chunks = splitForTts(toSpeechText(answer), TextToSpeech.getMaxSpeechInputLength() - 1)
        if (chunks.isEmpty()) return
        tts.stop()
        chunks.forEachIndexed { i, chunk ->
            val id = "answer-$i-${System.nanoTime()}"
            if (i == chunks.lastIndex) lastUtteranceId = id
            tts.speak(chunk, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, id)
        }
    }

    fun stop() {
        pending = null
        tts.stop()
        _speaking.value = false
    }

    fun shutdown() {
        tts.stop()
        tts.shutdown()
    }

    companion object {
        /** 出典のURLなど、読み上げに向かない部分を取り除く。 */
        fun toSpeechText(answer: String): String {
            val withoutSources = answer.substringBefore("【出典】")
            return withoutSources
                .replace(Regex("https?://\\S+"), "")
                .replace(Regex("[*#`>|]"), "")
                .replace("【結論】", "結論。")
                .replace("【解説】", "解説。")
                .replace(Regex("\\bCR\\s*"), "総合ルール ")
                .trim()
        }

        fun splitForTts(text: String, maxLen: Int): List<String> {
            if (text.isBlank()) return emptyList()
            val sentences = text.split(Regex("(?<=[。！？\\n])"))
            val chunks = mutableListOf<String>()
            val current = StringBuilder()
            for (s in sentences) {
                if (current.length + s.length > maxLen && current.isNotEmpty()) {
                    chunks.add(current.toString())
                    current.clear()
                }
                if (s.length > maxLen) {
                    s.chunked(maxLen).forEach { chunks.add(it) }
                } else {
                    current.append(s)
                }
            }
            if (current.isNotBlank()) chunks.add(current.toString())
            return chunks.filter { it.isNotBlank() }
        }
    }
}
