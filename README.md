# MTGジャッジ（Android）

マジック：ザ・ギャザリングのルール質問に答える、シンプルなAndroidアプリです。
Claude API（`claude-opus-5-5`）が MTG Wiki・公式総合ルール・カードのOracle文を web検索で確認してから回答します。

## できること
- 文字でも音声でも質問できる（マイクボタン → 話し終わると自動で送信）
- 回答は画面に表示し、音声でも読み上げる（右上のスピーカーでオン/オフ、出典URLは読み上げない）
- 追加の質問（「じゃあ○○だったら？」）は会話の流れを踏まえて回答。「＋」で新しい質問に切り替え
- 回答の速さ：速い / 標準 / じっくり（設定から変更）

## 使い方
1. Android Studio でこのフォルダを開き、実機をつないで ▶ Run（または `./gradlew assembleDebug`）
2. 初回起動時に Claude の APIキー（console.anthropic.com で発行）を入力
3. 質問する

## 仕組み
| ファイル | 役割 |
|---|---|
| `ClaudeJudge.kt` | Claude API 呼び出し（公式 Java SDK）。web_search / web_fetch の参照先を以下に限定：mtgwiki.com, magic.wizards.com, media.wizards.com, scryfall.com |
| `ApiKeyStore.kt` | APIキーを Android Keystore の鍵で暗号化して端末内に保存（バックアップ対象外） |
| `SpeechInput.kt` | 音声入力（Android SpeechRecognizer、日本語） |
| `Speaker.kt` | 読み上げ（Android TextToSpeech、日本語） |
| `JudgeViewModel.kt` / `MainActivity.kt` | 画面（Jetpack Compose） |

- 回答は「【結論】【解説】【出典】」の形式。総合ルール番号（CR 〇〇〇.〇）を添えます。
- Claude が安全上の理由で回答を断った場合は、サーバー側フォールバック（`fallbacks: "default"`）で別モデルが答え直します。
- 料金は Claude API の従量課金です（web検索は別途1,000回あたり$10）。「じっくり」ほど多くかかります。

## 動作環境
- Android 8.0（API 26）以上
- 音声入力には Google の音声認識、読み上げには日本語の音声データが必要です（多くの端末で標準搭載）。

## 注意
これは公式ジャッジの裁定ではありません。大会では会場のジャッジに確認してください。
