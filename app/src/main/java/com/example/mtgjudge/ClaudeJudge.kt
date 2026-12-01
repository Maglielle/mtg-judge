package com.example.mtgjudge

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.core.JsonValue
import com.anthropic.errors.BadRequestException
import com.anthropic.models.messages.Message
import com.anthropic.models.messages.MessageCreateParams
import com.anthropic.models.messages.MessageParam
import com.anthropic.models.messages.OutputConfig
import com.anthropic.models.messages.StopReason
import com.anthropic.models.messages.WebFetchTool20260209
import com.anthropic.models.messages.WebSearchTool20260209
import java.time.Duration

/**
 * Claude API でルール裁定を行うクラス。
 * 会話履歴を保持するので、追加の質問（「じゃあ○○だったら？」）にも答えられる。
 * ネットワーク処理なのでメインスレッド以外から呼ぶこと。
 */
class ClaudeJudge(apiKey: String) {

    companion object {
        const val MODEL = "claude-opus-5-5"

        /** 調べてよいサイト（MTG Wiki・公式総合ルール・カードのOracle文）。 */
        val ALLOWED_DOMAINS = listOf(
            "mtgwiki.com",          // MTG Wiki（日本語）
            "magic.wizards.com",    // 公式：総合ルール・裁定関連記事
            "media.wizards.com",    // 公式：総合ルール本文（txt/pdf）
            "scryfall.com",         // カードのOracle文と公式裁定（Rulings）
        )

        private const val MAX_CONTINUATIONS = 5

        private val SYSTEM_PROMPT = """
            あなたはマジック：ザ・ギャザリング（MTG）の認定ジャッジです。プレイヤーからのルールや裁定の質問に日本語で答えます。

            調べ方:
            - 回答の前に、必ずweb検索・web取得でルールを確認してください。参照先は MTG Wiki（mtgwiki.com）、公式の総合ルール（Comprehensive Rules、magic.wizards.com / media.wizards.com）、カードのOracle文と公式裁定（scryfall.com）です。
            - 総合ルールの原文は英語です。日本語の解説はMTG Wikiで確認し、食い違う場合は最新の総合ルール原文を優先してください。
            - カード名が日本語の場合は英語名を特定し、印刷された文章ではなく最新のOracle文で判断してください。
            - 質問の状況が曖昧で答えが変わる場合は、場合分けして答えるか、確認したい点を短く質問してください。
            - 確認できなかったことを断定しないでください。

            回答の形式（音声で読み上げるので、記号の装飾やMarkdown（**、#、表、箇条書き記号）は使わず、普通の文章で書いてください）:
            【結論】一〜二文で結論。
            【解説】理由を簡潔に。根拠となる総合ルールの番号（例：CR 702.19b）を添えてください。
            【出典】参照したページのURLを1行に1つ。
        """.trimIndent()
    }

    data class Answer(val text: String, val refused: Boolean = false)

    private val client: AnthropicClient = AnthropicOkHttpClient.builder()
        .apiKey(apiKey)
        .timeout(Duration.ofMinutes(5)) // web検索込みだと時間がかかることがある
        .maxRetries(2)
        .build()

    private val history = mutableListOf<MessageParam>()

    /** 拒否時に別モデルで答え直すサーバー側フォールバック。使えないアカウントでは自動でオフにする。 */
    private var useFallbacks = true

    fun reset() {
        history.clear()
    }

    fun ask(question: String, effort: OutputConfig.Effort): Answer {
        val rollbackSize = history.size
        history.add(MessageParam.ofUser(question))
        try {
            val text = StringBuilder()
            var continuations = 0
            while (true) {
                val response = send(effort)
                history.add(response.toParam())
                response.content().forEach { block ->
                    block.text().ifPresent { text.append(it.text()) }
                }

                val stop = response.stopReason().orElse(null)
                if (stop == StopReason.REFUSAL) {
                    val reason = response.stopDetails().flatMap { it.explanation() }.orElse("")
                    // 拒否されたやり取りは履歴から外して、次の質問に影響させない
                    while (history.size > rollbackSize) history.removeAt(history.size - 1)
                    return Answer(
                        "この質問には回答できませんでした。質問の言い方を変えてみてください。" +
                            if (reason.isNotBlank()) "\n（$reason）" else "",
                        refused = true,
                    )
                }
                // web検索が長引くとサーバーが一旦ターンを区切る（pause_turn）。続きを依頼する。
                if (stop == StopReason.PAUSE_TURN && continuations < MAX_CONTINUATIONS) {
                    continuations++
                    continue
                }
                if (stop == StopReason.MAX_TOKENS) {
                    text.append("\n\n（回答が長すぎたため途中で切れました）")
                }
                break
            }
            return Answer(text.toString().trim().ifEmpty { "回答を取得できませんでした。もう一度お試しください。" })
        } catch (e: Exception) {
            while (history.size > rollbackSize) history.removeAt(history.size - 1)
            throw e
        }
    }

    private fun send(effort: OutputConfig.Effort): Message {
        return try {
            client.messages().create(buildParams(effort, useFallbacks))
        } catch (e: BadRequestException) {
            if (useFallbacks && (e.message ?: "").contains("fallback", ignoreCase = true)) {
                useFallbacks = false
                client.messages().create(buildParams(effort, false))
            } else {
                throw e
            }
        }
    }

    private fun buildParams(effort: OutputConfig.Effort, withFallbacks: Boolean): MessageCreateParams {
        val builder = MessageCreateParams.builder()
            .model(MODEL)
            .maxTokens(16000L)
            .system(SYSTEM_PROMPT)
            .outputConfig(OutputConfig.builder().effort(effort).build())
            .addTool(
                WebSearchTool20260209.builder()
                    .allowedDomains(ALLOWED_DOMAINS)
                    .maxUses(6L)
                    .build()
            )
            .addTool(
                WebFetchTool20260209.builder()
                    .allowedDomains(ALLOWED_DOMAINS)
                    .maxUses(6L)
                    .maxContentTokens(30000L)
                    .build()
            )
            .messages(history.toList())
        if (withFallbacks) {
            builder
                .putAdditionalHeader("anthropic-beta", "server-side-fallback-2026-07-01")
                .putAdditionalBodyProperty("fallbacks", JsonValue.from("default"))
        }
        return builder.build()
    }
}
