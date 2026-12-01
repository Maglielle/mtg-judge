package com.example.mtgjudge

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.OverloadedException
import com.anthropic.errors.PermissionDeniedException
import com.anthropic.errors.RateLimitException
import com.anthropic.errors.UnauthorizedException
import com.anthropic.models.messages.OutputConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ChatEntry(val fromUser: Boolean, val text: String, val isError: Boolean = false)

/** 回答の速さ／じっくり度（Claude の effort）。 */
enum class Depth(val label: String, val effort: OutputConfig.Effort) {
    FAST("速い", OutputConfig.Effort.LOW),
    NORMAL("標準", OutputConfig.Effort.MEDIUM),
    DEEP("じっくり", OutputConfig.Effort.HIGH),
}

class JudgeViewModel(app: Application) : AndroidViewModel(app) {

    private val keyStore = ApiKeyStore(app)
    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private var judge: ClaudeJudge? = keyStore.load()?.let { ClaudeJudge(it) }

    val messages = mutableStateListOf<ChatEntry>()
    var input by mutableStateOf("")
    var loading by mutableStateOf(false)
        private set
    var listening by mutableStateOf(false)
        private set
    var notice by mutableStateOf<String?>(null)
    var speakEnabled by mutableStateOf(prefs.getBoolean("speak", true))
        private set
    var depth by mutableStateOf(
        runCatching { Depth.valueOf(prefs.getString("depth", Depth.NORMAL.name)!!) }.getOrDefault(Depth.NORMAL)
    )
        private set
    var showSettings by mutableStateOf(judge == null)

    val hasApiKey: Boolean get() = judge != null

    val speaker = Speaker(app)

    private val speechInput = SpeechInput(
        context = app,
        onPartial = { input = it },
        onFinal = { text ->
            input = text
            send() // 音声で質問したらそのまま送信（手がふさがっていても使えるように）
        },
        onError = { notice = it },
        onListeningChanged = { listening = it },
    )

    fun saveSettings(newKey: String?, newDepth: Depth) {
        if (!newKey.isNullOrBlank()) {
            keyStore.save(newKey.trim())
            judge = ClaudeJudge(newKey.trim())
            messages.clear()
        }
        depth = newDepth
        prefs.edit().putString("depth", newDepth.name).apply()
        showSettings = false
    }

    fun deleteApiKey() {
        keyStore.clear()
        judge = null
        messages.clear()
    }

    fun toggleSpeak() {
        speakEnabled = !speakEnabled
        prefs.edit().putBoolean("speak", speakEnabled).apply()
        if (!speakEnabled) speaker.stop()
    }

    fun newConversation() {
        speaker.stop()
        judge?.reset()
        messages.clear()
        input = ""
    }

    fun startListening() {
        if (loading) return
        speaker.stop()
        input = ""
        speechInput.start()
    }

    fun stopListening() = speechInput.stop()

    fun send() {
        val question = input.trim()
        val j = judge
        if (question.isEmpty() || loading) return
        if (j == null) {
            showSettings = true
            return
        }
        input = ""
        messages.add(ChatEntry(fromUser = true, text = question))
        loading = true
        speaker.stop()
        viewModelScope.launch {
            try {
                val answer = withContext(Dispatchers.IO) { j.ask(question, depth.effort) }
                messages.add(ChatEntry(fromUser = false, text = answer.text, isError = answer.refused))
                if (speakEnabled) {
                    speaker.speak(answer.text)
                    speaker.unavailableReason?.let { notice = it }
                }
            } catch (e: Exception) {
                messages.add(ChatEntry(fromUser = false, text = errorMessage(e), isError = true))
            } finally {
                loading = false
            }
        }
    }

    private fun errorMessage(e: Exception): String = when (e) {
        is UnauthorizedException -> "APIキーが正しくないようです。設定から入力し直してください。"
        is PermissionDeniedException -> "このAPIキーではモデルを利用できません（権限エラー）。"
        is RateLimitException -> "利用上限に達しました。少し待ってからもう一度お試しください。"
        is OverloadedException -> "Claude が混み合っています。少し待ってからもう一度お試しください。"
        is AnthropicServiceException -> "APIエラーが起きました（${e.statusCode()}）。${e.message ?: ""}"
        is AnthropicIoException -> "通信できませんでした。ネットワーク接続を確認してください。"
        else -> "エラーが起きました：${e.message ?: e.javaClass.simpleName}"
    }

    override fun onCleared() {
        speechInput.release()
        speaker.shutdown()
    }
}
