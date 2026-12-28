package com.translatevideo.app.ui.job

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.translatevideo.app.domain.model.CuePair
import com.translatevideo.app.domain.model.Job
import com.translatevideo.app.domain.model.JobStatus
import com.translatevideo.app.domain.model.PipelineStage
import com.translatevideo.app.domain.model.SourceLanguage
import com.translatevideo.app.ui.appViewModel
import com.translatevideo.app.ui.components.EmptyState
import com.translatevideo.app.ui.components.VideoPlayer
import com.translatevideo.app.ui.util.ShareUtils
import com.translatevideo.app.util.formatBytes
import com.translatevideo.app.util.formatDuration
import com.translatevideo.app.util.formatTimestampShort
import kotlinx.coroutines.delay
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JobScreen(
    jobId: String,
    onBack: () -> Unit,
    onDeleted: () -> Unit,
) {
    val viewModel: JobViewModel = appViewModel(key = "job-$jobId") { JobViewModel(it, jobId) }
    val job by viewModel.job.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showDeleteDialog by remember { mutableStateOf(false) }
    var showAllCues by remember { mutableStateOf(false) }
    var timedOut by remember(jobId) { mutableStateOf(false) }
    LaunchedEffect(jobId) {
        delay(2_500L)
        timedOut = true
    }

    val current = job
    if (current == null) {
        if (timedOut) {
            EmptyState(
                icon = Icons.Rounded.Movie,
                title = "Không tìm thấy video",
                message = "Video này có thể đã bị xóa hoặc không còn tồn tại.",
                actionLabel = "Quay lại",
                onAction = onBack,
                modifier = Modifier.fillMaxSize().statusBarsPadding(),
            )
        } else {
            Box(
                modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }
        }
        return
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = current.title,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = statusLabel(current.status),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Quay lại")
                    }
                },
                actions = {
                    IconButton(onClick = { showDeleteDialog = true }) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Xóa video")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                    scrolledContainerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item { VideoPlayerCard(current) }
            item {
                StatusCard(
                    job = current,
                    onCancel = viewModel::cancel,
                    onRetry = viewModel::retry,
                    onShare = {
                        val file = current.outputPath?.let { File(it) }
                        val shared = file != null && ShareUtils.shareVideo(context, file, current.title)
                        if (!shared) {
                            Toast.makeText(context, "Không tìm thấy video đầu ra để chia sẻ.", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onViewSubtitles = { showAllCues = true },
                )
            }
            item { PipelineStepsCard(current) }
            if (current.cues.isNotEmpty() || current.isActive) {
                item { SubtitlePreviewCard(current, onViewAll = { showAllCues = true }) }
            }
            if (current.isCompleted) {
                item { OutputInfoCard(current) }
            }
        }
    }

    if (showAllCues && current.cues.isNotEmpty()) {
        ModalBottomSheet(
            onDismissRequest = { showAllCues = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                Text("Phụ đề song ngữ", style = MaterialTheme.typography.titleLarge)
                Text(
                    text = "${current.cues.size} câu • tiếng Việt",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 540.dp),
                    contentPadding = PaddingValues(bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items(current.cues, key = { it.index }) { cue ->
                        CueItem(cue)
                    }
                }
            }
        }
    }

    if (showDeleteDialog) {
        AlertDialog(
            onDismissRequest = { showDeleteDialog = false },
            title = { Text("Xóa video này?") },
            text = {
                Text("Video \"${current.title}\" và bản lồng tiếng sẽ bị xóa khỏi ứng dụng và Thư viện.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteDialog = false
                        viewModel.delete(onDeleted)
                    },
                ) {
                    Text("Xóa", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteDialog = false }) {
                    Text("Hủy")
                }
            },
        )
    }
}

@Composable
private fun VideoPlayerCard(job: Job) {
    val outputFile = job.outputPath?.let { File(it) }
    val localInput = job.localInputPath
    val useOutput = job.isCompleted && outputFile != null && outputFile.exists()
    val source = when {
        useOutput -> outputFile!!.absolutePath
        !localInput.isNullOrBlank() && File(localInput).exists() -> localInput
        else -> job.sourceUri
    }
    VideoPlayer(
        source = source,
        badge = if (useOutput) "Bản lồng tiếng" else "Video gốc",
    )
}

@Composable
private fun StatusCard(
    job: Job,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onShare: () -> Unit,
    onViewSubtitles: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    when {
        job.isActive -> {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = colors.surface),
                border = BorderStroke(1.dp, colors.outlineVariant),
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(colors.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.5.dp,
                                color = colors.primary,
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(stageTitle(job.stage), style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = job.statusMessage ?: "Đang xử lý...",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = "${(job.progress * 100).toInt()}%",
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.primary,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    LinearProgressIndicator(
                        progress = { job.progress.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(50)),
                        color = colors.primary,
                        trackColor = colors.surfaceVariant,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Bạn có thể rời màn hình này — tiến trình vẫn tiếp tục chạy nền.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        OutlinedButton(
                            onClick = onCancel,
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Hủy")
                        }
                    }
                }
            }
        }
        job.status == JobStatus.COMPLETED -> {
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = colors.secondaryContainer.copy(alpha = 0.6f)),
                border = BorderStroke(1.dp, colors.secondary.copy(alpha = 0.25f)),
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(46.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(colors.secondary),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = colors.onSecondary)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Video đã sẵn sàng",
                                style = MaterialTheme.typography.titleMedium,
                                color = colors.onSecondaryContainer,
                            )
                            Text(
                                text = if (job.outputUri?.startsWith("content://") == true) {
                                    "Đã lưu vào Thư viện → Movies/TranslateVideo"
                                } else {
                                    "Đã lưu trong bộ nhớ ứng dụng"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSecondaryContainer.copy(alpha = 0.82f),
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = onShare,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Chia sẻ")
                        }
                        OutlinedButton(
                            onClick = onViewSubtitles,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Icon(Icons.Rounded.Subtitles, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Xem phụ đề")
                        }
                    }
                }
            }
        }
        else -> {
            val failed = job.status == JobStatus.FAILED
            Card(
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (failed) colors.errorContainer.copy(alpha = 0.65f) else colors.surfaceVariant,
                ),
                border = BorderStroke(1.dp, if (failed) colors.error.copy(alpha = 0.25f) else colors.outlineVariant),
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = if (failed) colors.error else colors.onSurfaceVariant,
                            modifier = Modifier.size(24.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (failed) "Không thể hoàn tất" else "Đã hủy xử lý",
                                style = MaterialTheme.typography.titleMedium,
                                color = if (failed) colors.onErrorContainer else colors.onSurface,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = job.errorMessage ?: "Tiến trình đã bị hủy. Nhấn Thử lại để bắt đầu lại.",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (failed) colors.onErrorContainer.copy(alpha = 0.85f) else colors.onSurfaceVariant,
                            )
                        }
                    }
                    Button(onClick = onRetry, shape = RoundedCornerShape(14.dp)) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Thử lại")
                    }
                }
            }
        }
    }
}

@Composable
private fun PipelineStepsCard(job: Job) {
    val colors = MaterialTheme.colorScheme
    val stages = listOf(
        PipelineStage.PREPARING,
        PipelineStage.TRANSCRIBING,
        PipelineStage.TRANSLATING,
        PipelineStage.SYNTHESIZING,
        PipelineStage.EXPORTING,
    )
    val currentIndex = if (job.status == JobStatus.COMPLETED) stages.size else job.stage.stepIndex
    val stopped = job.status == JobStatus.FAILED || job.status == JobStatus.CANCELLED
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surface),
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Tiến trình", style = MaterialTheme.typography.titleMedium)
            stages.forEach { stage ->
                val state = when {
                    job.status == JobStatus.COMPLETED -> StepState.DONE
                    stopped && stage.stepIndex < currentIndex -> StepState.DONE
                    stopped && stage.stepIndex == currentIndex -> StepState.ERROR
                    stopped -> StepState.PENDING
                    stage.stepIndex < currentIndex -> StepState.DONE
                    stage.stepIndex == currentIndex -> StepState.ACTIVE
                    else -> StepState.PENDING
                }
                val detail = when (state) {
                    StepState.DONE -> stageDoneDetail(stage, job)
                    StepState.ACTIVE -> job.statusMessage ?: "Đang xử lý..."
                    StepState.ERROR -> job.errorMessage?.take(140) ?: "Đã dừng"
                    StepState.PENDING -> "Đang chờ"
                }
                Row(verticalAlignment = Alignment.Top) {
                    when (state) {
                        StepState.DONE -> Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = colors.secondary,
                            modifier = Modifier.size(22.dp),
                        )
                        StepState.ACTIVE -> CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.5.dp,
                            color = colors.primary,
                        )
                        StepState.ERROR -> Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = colors.error,
                            modifier = Modifier.size(22.dp),
                        )
                        StepState.PENDING -> Icon(
                            imageVector = Icons.Rounded.RadioButtonUnchecked,
                            contentDescription = null,
                            tint = colors.outline,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stage.label,
                            style = MaterialTheme.typography.titleSmall,
                            color = if (state == StepState.PENDING) colors.onSurfaceVariant else colors.onSurface,
                        )
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = when (state) {
                                StepState.ERROR -> colors.error
                                StepState.ACTIVE -> colors.primary
                                else -> colors.onSurfaceVariant
                            },
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

private enum class StepState { DONE, ACTIVE, PENDING, ERROR }

private fun stageDoneDetail(stage: PipelineStage, job: Job): String {
    return when (stage) {
        PipelineStage.PREPARING -> "Đã chuẩn bị video • ${formatDuration(job.durationMs)}"
        PipelineStage.TRANSCRIBING -> "${job.cueCount} câu • ${job.subtitleSource?.label ?: "Phụ đề"}"
        PipelineStage.TRANSLATING -> if (job.sourceLanguage == "vi") {
            "Phụ đề đã là tiếng Việt"
        } else {
            "${job.translatedCueCount}/${job.cueCount} câu đã dịch"
        }
        PipelineStage.SYNTHESIZING -> "Đã tạo ${job.cueCount} đoạn giọng đọc"
        PipelineStage.EXPORTING -> "Đã xuất MP4 • ${formatBytes(job.fileSizeBytes)}"
        PipelineStage.DONE -> "Hoàn tất"
    }
}

@Composable
private fun SubtitlePreviewCard(job: Job, onViewAll: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surface),
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Phụ đề đã dịch", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = if (job.cues.isEmpty()) "Đang chờ phụ đề..." else "${job.cues.size} câu • song ngữ",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
                if (job.cues.isNotEmpty()) {
                    TextButton(onClick = onViewAll) {
                        Text("Xem tất cả")
                    }
                }
            }
            if (job.cues.isEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Phụ đề tiếng Việt sẽ xuất hiện ở đây sau khi dịch xong.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            } else {
                Spacer(Modifier.height(8.dp))
                job.cues.take(3).forEachIndexed { index, cue ->
                    if (index > 0) {
                        HorizontalDivider(
                            modifier = Modifier.padding(vertical = 10.dp),
                            color = colors.outlineVariant,
                        )
                    }
                    CueItem(cue)
                }
            }
        }
    }
}

@Composable
private fun CueItem(cue: CuePair) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(
            text = formatTimestampShort(cue.startMs),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.width(44.dp).padding(top = 2.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(text = cue.translated, style = MaterialTheme.typography.bodyMedium)
            if (cue.original.isNotBlank() && cue.original != cue.translated) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = cue.original,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun OutputInfoCard(job: Job) {
    val colors = MaterialTheme.colorScheme
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = colors.surface),
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Thông tin đầu ra", style = MaterialTheme.typography.titleMedium)
            InfoRow("Ngôn ngữ nguồn", SourceLanguage.fromCode(job.sourceLanguage)?.label ?: job.sourceLanguage ?: "—")
            InfoRow("Giọng đọc", job.voiceName ?: "—")
            InfoRow("Thời lượng", formatDuration(job.durationMs))
            InfoRow("Dung lượng", formatBytes(job.fileSizeBytes))
            InfoRow("Nguồn phụ đề", job.subtitleSource?.label ?: "—")
            InfoRow("Định dạng", "MP4 • AAC 192 kbps")
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.38f),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(0.62f),
        )
    }
}

private fun statusLabel(status: JobStatus): String = when (status) {
    JobStatus.QUEUED -> "Đang chờ xử lý"
    JobStatus.RUNNING -> "Đang xử lý"
    JobStatus.COMPLETED -> "Hoàn tất"
    JobStatus.FAILED -> "Xử lý thất bại"
    JobStatus.CANCELLED -> "Đã hủy xử lý"
}

private fun stageTitle(stage: PipelineStage): String = when (stage) {
    PipelineStage.PREPARING -> "Đang chuẩn bị"
    PipelineStage.TRANSCRIBING -> "Nhận dạng phụ đề"
    PipelineStage.TRANSLATING -> "Dịch tiếng Việt"
    PipelineStage.SYNTHESIZING -> "Lồng tiếng"
    PipelineStage.EXPORTING -> "Xuất video"
    PipelineStage.DONE -> "Hoàn tất"
}
