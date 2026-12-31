package com.translatevideo.app.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.translatevideo.app.domain.model.AudioMode
import com.translatevideo.app.domain.model.SourceLanguage
import com.translatevideo.app.domain.model.SpeechEngine
import com.translatevideo.app.domain.model.SubtitleMode
import com.translatevideo.app.domain.model.SubtitleSize
import com.translatevideo.app.domain.model.TranslationEngine
import com.translatevideo.app.domain.model.TtsEngineType
import com.translatevideo.app.ui.appViewModel
import java.util.Locale

@Composable
fun SettingsScreen() {
    val viewModel: SettingsViewModel = appViewModel { SettingsViewModel(it) }
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val voices by viewModel.voices.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var baseUrl by remember(settings.aiBaseUrl) { mutableStateOf(settings.aiBaseUrl) }
    var chatModel by remember(settings.aiChatModel) { mutableStateOf(settings.aiChatModel) }
    var whisperModel by remember(settings.aiWhisperModel) { mutableStateOf(settings.aiWhisperModel) }
    var ttsModel by remember(settings.aiTtsModel) { mutableStateOf(settings.aiTtsModel) }
    var ttsVoice by remember(settings.aiTtsVoice) { mutableStateOf(settings.aiTtsVoice) }
    var apiKeyInput by remember { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }
    var showAdvanced by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.messages.collect { snackbarHostState.showSnackbar(it) }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .statusBarsPadding()
                .imePadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Text(
                    text = "Cài đặt",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Tùy chỉnh ngôn ngữ, giọng đọc, phụ đề và AI trực tuyến.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            item {
                SettingsCard(title = "Ngôn ngữ & giọng đọc", icon = Icons.Rounded.Language) {
                    DropdownField(
                        label = "Ngôn ngữ nguồn",
                        value = settings.sourceLanguage.label,
                        options = SourceLanguage.entries.map { it to it.label },
                        onSelect = { language -> viewModel.update { it.copy(sourceLanguage = language) } },
                    )
                    HelperText("Tự động phát hiện từ phụ đề hoặc giọng nói. Với nhận dạng ngoại tuyến (Vosk), chế độ Tự động dùng mô hình tiếng Anh — hãy chọn ngôn ngữ nguồn nếu video không phải tiếng Anh.")
                    SegmentedToggle(
                        label = "Giọng đọc",
                        options = listOf(
                            TtsEngineType.ON_DEVICE to "Giọng thiết bị",
                            TtsEngineType.AI to "Giọng AI",
                        ),
                        selected = settings.ttsEngine,
                        onSelect = { engine -> viewModel.update { it.copy(ttsEngine = engine) } },
                    )
                    if (settings.ttsEngine == TtsEngineType.ON_DEVICE) {
                        val voiceOptions = listOf<Pair<String?, String>>(null to "Tự động (giọng tốt nhất)") +
                            voices.map { it.name to it.label }
                        DropdownField(
                            label = "Giọng tiếng Việt",
                            value = voiceOptions.firstOrNull { it.first == settings.voiceName }?.second ?: "Tự động (giọng tốt nhất)",
                            options = voiceOptions,
                            onSelect = { name -> viewModel.update { it.copy(voiceName = name) } },
                        )
                        if (voices.isEmpty()) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                HelperText(
                                    text = "Chưa tìm thấy giọng tiếng Việt trên thiết bị. Hãy cài Google Speech Services hoặc dùng giọng AI.",
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = viewModel::loadVoices) {
                                    Text("Tải lại")
                                }
                            }
                        }
                        SettingSlider(
                            label = "Tốc độ đọc",
                            value = settings.speechRate,
                            range = 0.7f..1.4f,
                            steps = 6,
                            format = { String.format(Locale.US, "x%.2f", it) },
                            onCommit = { value -> viewModel.update { it.copy(speechRate = value) } },
                        )
                        SettingSlider(
                            label = "Cao độ giọng",
                            value = settings.pitch,
                            range = 0.8f..1.2f,
                            steps = 3,
                            format = { String.format(Locale.US, "%.2f", it) },
                            onCommit = { value -> viewModel.update { it.copy(pitch = value) } },
                        )
                        OutlinedButton(
                            onClick = viewModel::previewVoice,
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Nghe thử giọng đọc")
                        }
                    } else {
                        DropdownField(
                            label = "Giọng AI",
                            value = settings.aiTtsVoice.replaceFirstChar { it.uppercase() },
                            options = CLOUD_VOICES.map { it to it.replaceFirstChar { char -> char.uppercase() } },
                            onSelect = { voice -> viewModel.update { it.copy(aiTtsVoice = voice) } },
                        )
                        SettingSlider(
                            label = "Tốc độ đọc",
                            value = settings.speechRate,
                            range = 0.7f..1.4f,
                            steps = 6,
                            format = { String.format(Locale.US, "x%.2f", it) },
                            onCommit = { value -> viewModel.update { it.copy(speechRate = value) } },
                        )
                        HelperText("Giọng AI dùng mô hình TTS và API key trong mục AI trực tuyến bên dưới.")
                    }
                }
            }

            item {
                SettingsCard(title = "Âm thanh & phụ đề", icon = Icons.AutoMirrored.Rounded.VolumeUp) {
                    SegmentedToggle(
                        label = "Chế độ âm thanh",
                        options = listOf(
                            AudioMode.MIX to "Giữ âm gốc",
                            AudioMode.REPLACE to "Thay thế",
                        ),
                        selected = settings.audioMode,
                        onSelect = { mode -> viewModel.update { it.copy(audioMode = mode) } },
                    )
                    if (settings.audioMode == AudioMode.MIX) {
                        SettingSlider(
                            label = "Âm lượng âm gốc",
                            value = settings.originalVolumePercent.toFloat(),
                            range = 0f..60f,
                            steps = 5,
                            format = { "${it.toInt()}%" },
                            onCommit = { value -> viewModel.update { it.copy(originalVolumePercent = value.toInt()) } },
                        )
                        HelperText("Giọng lồng tiếng luôn ở mức đầy đủ; âm gốc được giữ nhỏ để tạo nhạc nền và hiệu ứng.")
                    } else {
                        HelperText("Âm thanh gốc sẽ được thay hoàn toàn bằng giọng lồng tiếng tiếng Việt.")
                    }
                    DropdownField(
                        label = "Phụ đề",
                        value = settings.subtitleMode.label,
                        options = SubtitleMode.entries.map { it to it.label },
                        onSelect = { mode -> viewModel.update { it.copy(subtitleMode = mode) } },
                    )
                    if (settings.subtitleMode == SubtitleMode.BURN_IN || settings.subtitleMode == SubtitleMode.BOTH) {
                        SegmentedToggle(
                            label = "Cỡ chữ phụ đề",
                            options = SubtitleSize.entries.map { it to it.label },
                            selected = settings.subtitleSize,
                            onSelect = { size -> viewModel.update { it.copy(subtitleSize = size) } },
                        )
                        HelperText("Ghi cứng sẽ mã hóa lại video (H.264) để phụ đề luôn hiển thị trên mọi trình phát. Chọn phụ đề mềm nếu muốn xuất nhanh và giữ nguyên chất lượng gốc.")
                    }
                }
            }

            item {
                SettingsCard(title = "AI trực tuyến (tùy chọn)", icon = Icons.Rounded.Cloud) {
                    HelperText("Kết nối API tương thích OpenAI để dịch, nhận dạng giọng nói và tạo giọng đọc chất lượng cao. Không bắt buộc — ứng dụng vẫn hoạt động hoàn toàn trên thiết bị.")
                    SegmentedToggle(
                        label = "Dịch bằng",
                        options = listOf(
                            TranslationEngine.ON_DEVICE to "Trên thiết bị",
                            TranslationEngine.AI to "AI trực tuyến",
                        ),
                        selected = settings.translationEngine,
                        onSelect = { engine -> viewModel.update { it.copy(translationEngine = engine) } },
                    )
                    SegmentedToggle(
                        label = "Nhận dạng giọng nói",
                        options = listOf(
                            SpeechEngine.ON_DEVICE to "Trên thiết bị",
                            SpeechEngine.AI to "AI trực tuyến",
                        ),
                        selected = settings.speechEngine,
                        onSelect = { engine -> viewModel.update { it.copy(speechEngine = engine) } },
                    )
                    HelperText("Phụ đề có sẵn trong video luôn được ưu tiên; nhận dạng giọng nói chỉ dùng khi video không có phụ đề văn bản.")
                    OutlinedTextField(
                        value = baseUrl,
                        onValueChange = { baseUrl = it },
                        label = { Text("Địa chỉ API (Base URL)") },
                        placeholder = { Text("https://api.openai.com/v1") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = apiKeyInput,
                        onValueChange = { apiKeyInput = it },
                        label = { Text("API key") },
                        placeholder = {
                            Text(if (settings.hasApiKey) "Đã lưu khóa — nhập khóa mới để thay đổi" else "sk-...")
                        },
                        singleLine = true,
                        visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showKey = !showKey }) {
                                Icon(
                                    imageVector = if (showKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = if (showKey) "Ẩn khóa" else "Hiện khóa",
                                )
                            }
                        },
                        supportingText = {
                            Text(
                                if (settings.hasApiKey) {
                                    "Đã lưu khóa an toàn bằng Android Keystore"
                                } else {
                                    "Khóa được mã hóa bằng Android Keystore và chỉ lưu trên thiết bị"
                                },
                            )
                        },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Button(
                            onClick = {
                                viewModel.saveAiConfig(baseUrl, chatModel, whisperModel, ttsModel, ttsVoice, apiKeyInput)
                                apiKeyInput = ""
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("Lưu cấu hình AI")
                        }
                        if (settings.hasApiKey) {
                            Spacer(Modifier.width(8.dp))
                            TextButton(
                                onClick = {
                                    viewModel.clearApiKey()
                                    apiKeyInput = ""
                                },
                            ) {
                                Text("Xóa khóa", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                    TextButton(onClick = { showAdvanced = !showAdvanced }) {
                        Text(if (showAdvanced) "Ẩn tùy chọn nâng cao" else "Tùy chọn nâng cao")
                    }
                    if (showAdvanced) {
                        OutlinedTextField(
                            value = chatModel,
                            onValueChange = { chatModel = it },
                            label = { Text("Mô hình dịch (chat)") },
                            placeholder = { Text("gpt-4o-mini") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = whisperModel,
                            onValueChange = { whisperModel = it },
                            label = { Text("Mô hình nhận dạng giọng nói") },
                            placeholder = { Text("whisper-1") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = ttsModel,
                            onValueChange = { ttsModel = it },
                            label = { Text("Mô hình giọng đọc") },
                            placeholder = { Text("gpt-4o-mini-tts") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = ttsVoice,
                            onValueChange = { ttsVoice = it },
                            label = { Text("Mã giọng đọc AI") },
                            placeholder = { Text("nova") },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    HelperText("Hỗ trợ các dịch vụ tương thích OpenAI như OpenAI, Groq, OpenRouter, Together hoặc Gemini (OpenAI-compatible). Địa chỉ API nên dùng HTTPS (localhost/10.0.2.2 được phép HTTP).")
                }
            }

            item {
                SettingsCard(title = "Về ứng dụng", icon = Icons.Rounded.Info) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Phiên bản",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        Text(text = "1.0.0", style = MaterialTheme.typography.bodyMedium)
                    }
                    HelperText("ViDub xử lý video ngay trên thiết bị với FFmpegKit (LGPL), Vosk (Apache 2.0), ML Kit, Media3 và phông chữ Be Vietnam Pro (OFL).")
                    OutlinedButton(
                        onClick = viewModel::cleanupTempFiles,
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text("Dọn tệp tạm")
                    }
                }
            }
        }
    }
}

private val CLOUD_VOICES = listOf("nova", "alloy", "shimmer", "onyx", "echo", "coral", "sage")

@Composable
private fun SettingsCard(
    title: String,
    icon: ImageVector,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surface),
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = colors.onPrimaryContainer,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(text = title, style = MaterialTheme.typography.titleMedium)
            }
            content()
        }
    }
}

@Composable
private fun HelperText(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

@Composable
private fun <T> DropdownField(
    label: String,
    value: String,
    options: List<Pair<T, String>>,
    onSelect: (T) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        Box(modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { expanded = true },
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = Icons.Rounded.ArrowDropDown,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                modifier = Modifier.fillMaxWidth(0.86f),
            ) {
                options.forEach { (optionValue, optionLabel) ->
                    DropdownMenuItem(
                        text = { Text(optionLabel) },
                        onClick = {
                            expanded = false
                            onSelect(optionValue)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun <T> SegmentedToggle(
    label: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = colors.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(colors.surfaceVariant)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            options.forEach { (value, optionLabel) ->
                val isSelected = value == selected
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (isSelected) colors.primary else Color.Transparent)
                        .clickable { onSelect(value) }
                        .padding(horizontal = 6.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = optionLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (isSelected) colors.onPrimary else colors.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    format: (Float) -> String,
    onCommit: (Float) -> Unit,
) {
    var local by remember(value) { mutableStateOf(value) }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = format(local),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Slider(
            value = local.coerceIn(range.start, range.endInclusive),
            onValueChange = { local = it },
            onValueChangeFinished = { onCommit(local) },
            valueRange = range,
            steps = steps,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
