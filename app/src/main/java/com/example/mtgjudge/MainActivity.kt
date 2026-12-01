package com.example.mtgjudge

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

class MainActivity : ComponentActivity() {
    private val vm: JudgeViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val dark = isSystemInDarkTheme()
            MaterialTheme(
                colorScheme = if (dark) {
                    darkColorScheme(primary = Color(0xFFC9B8FF), secondary = Color(0xFFE8D9A8))
                } else {
                    lightColorScheme(primary = Color(0xFF3B2F63), secondary = Color(0xFF7A5C1E))
                }
            ) {
                JudgeScreen(vm)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JudgeScreen(vm: JudgeViewModel) {
    val context = LocalContext.current
    val speaking by vm.speaker.speaking.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val listState = rememberLazyListState()

    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) vm.startListening() else vm.notice = "音声入力にはマイクの許可が必要です。"
    }

    LaunchedEffect(vm.notice) {
        vm.notice?.let {
            snackbar.showSnackbar(it)
            vm.notice = null
        }
    }
    LaunchedEffect(vm.messages.size, vm.loading) {
        val count = vm.messages.size + if (vm.loading) 1 else 0
        if (count > 0) listState.animateScrollToItem(count - 1)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("MTGジャッジ") },
                actions = {
                    if (speaking) {
                        IconButton(onClick = { vm.speaker.stop() }) {
                            Icon(Icons.Filled.Stop, contentDescription = "読み上げを止める")
                        }
                    }
                    IconButton(onClick = { vm.toggleSpeak() }) {
                        Icon(
                            if (vm.speakEnabled) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                            contentDescription = if (vm.speakEnabled) "読み上げ：オン" else "読み上げ：オフ",
                        )
                    }
                    IconButton(onClick = { vm.newConversation() }) {
                        Icon(Icons.Filled.Add, contentDescription = "新しい質問")
                    }
                    IconButton(onClick = { vm.showSettings = true }) {
                        Icon(Icons.Filled.Settings, contentDescription = "設定")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
        ) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (vm.messages.isEmpty() && !vm.loading) {
                    EmptyHint(Modifier.align(Alignment.Center))
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    itemsIndexed(vm.messages) { _, entry -> Bubble(entry) }
                    if (vm.loading) {
                        item {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.size(10.dp))
                                Text("ルールを調べています…", style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }
            InputBar(
                text = vm.input,
                onTextChange = { vm.input = it },
                listening = vm.listening,
                loading = vm.loading,
                onMic = {
                    if (vm.listening) {
                        vm.stopListening()
                    } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
                        == PackageManager.PERMISSION_GRANTED
                    ) {
                        vm.startListening()
                    } else {
                        micPermission.launch(Manifest.permission.RECORD_AUDIO)
                    }
                },
                onSend = { vm.send() },
            )
        }
    }

    if (vm.showSettings) {
        SettingsDialog(vm)
    }
}

@Composable
private fun EmptyHint(modifier: Modifier) {
    Column(modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("ルールの質問をどうぞ", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.size(8.dp))
        Text(
            "例：「接死とトランプルを持つクリーチャーがブロックされたら、ダメージはどう割り振る？」",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.size(4.dp))
        Text(
            "マイクボタンで話しかけることもできます。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Bubble(entry: ChatEntry) {
    val colors = MaterialTheme.colorScheme
    val bg = when {
        entry.isError -> colors.errorContainer
        entry.fromUser -> colors.primaryContainer
        else -> colors.surfaceVariant
    }
    val fg = when {
        entry.isError -> colors.onErrorContainer
        entry.fromUser -> colors.onPrimaryContainer
        else -> colors.onSurfaceVariant
    }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (entry.fromUser) Arrangement.End else Arrangement.Start,
    ) {
        SelectionContainer {
            Text(
                entry.text,
                color = fg,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .background(bg, RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            )
        }
    }
}

@Composable
private fun InputBar(
    text: String,
    onTextChange: (String) -> Unit,
    listening: Boolean,
    loading: Boolean,
    onMic: () -> Unit,
    onSend: () -> Unit,
) {
    Surface(tonalElevation = 3.dp) {
        Row(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = text,
                onValueChange = onTextChange,
                modifier = Modifier.weight(1f),
                placeholder = { Text(if (listening) "聞いています…" else "質問を入力") },
                maxLines = 5,
                enabled = !loading,
            )
            Spacer(Modifier.size(6.dp))
            FilledIconButton(
                onClick = onMic,
                enabled = !loading,
                modifier = Modifier.size(52.dp),
                colors = if (listening) {
                    IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.error)
                } else {
                    IconButtonDefaults.filledIconButtonColors()
                },
            ) {
                Icon(
                    if (listening) Icons.Filled.Stop else Icons.Filled.Mic,
                    contentDescription = if (listening) "音声入力を止める" else "音声で質問",
                )
            }
            IconButton(onClick = onSend, enabled = text.isNotBlank() && !loading) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "送信")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsDialog(vm: JudgeViewModel) {
    var key by remember { mutableStateOf("") }
    var depth by remember { mutableStateOf(vm.depth) }
    val canClose = vm.hasApiKey || key.isNotBlank()

    AlertDialog(
        onDismissRequest = { if (vm.hasApiKey) vm.showSettings = false },
        title = { Text("設定") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    if (vm.hasApiKey) "APIキーは保存済みです。変更する場合のみ入力してください。"
                    else "Claude の APIキーを入力してください（console.anthropic.com で発行できます）。キーはこの端末内に暗号化して保存されます。",
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it },
                    label = { Text("APIキー") },
                    placeholder = { Text("sk-ant-…") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("回答の速さ", style = MaterialTheme.typography.labelLarge)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    Depth.entries.forEachIndexed { i, d ->
                        SegmentedButton(
                            selected = depth == d,
                            onClick = { depth = d },
                            shape = SegmentedButtonDefaults.itemShape(i, Depth.entries.size),
                        ) { Text(d.label) }
                    }
                }
                Text(
                    "「じっくり」は複雑な裁定向けで、時間と料金が多めにかかります。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (vm.hasApiKey) {
                    TextButton(onClick = { vm.deleteApiKey() }) { Text("保存したAPIキーを削除") }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { vm.saveSettings(key, depth) }, enabled = canClose) { Text("保存") }
        },
        dismissButton = {
            if (vm.hasApiKey) {
                TextButton(onClick = { vm.showSettings = false }) { Text("キャンセル") }
            }
        },
    )
}
