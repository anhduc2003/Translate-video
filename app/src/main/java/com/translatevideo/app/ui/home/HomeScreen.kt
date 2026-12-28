package com.translatevideo.app.ui.home

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MovieFilter
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.translatevideo.app.domain.model.Job
import com.translatevideo.app.service.ProcessingService
import com.translatevideo.app.ui.appViewModel
import com.translatevideo.app.ui.components.AppLogo
import com.translatevideo.app.ui.components.JobCard
import com.translatevideo.app.ui.components.SectionHeader
import com.translatevideo.app.ui.theme.Indigo700
import com.translatevideo.app.ui.theme.Orange500
import com.translatevideo.app.ui.theme.Pink600
import com.translatevideo.app.ui.theme.Teal600
import com.translatevideo.app.ui.theme.Violet600

@Composable
fun HomeScreen(
    onOpenJob: (String) -> Unit,
    onOpenLibrary: () -> Unit,
) {
    val viewModel: HomeViewModel = appViewModel { HomeViewModel(it) }
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.errorMessage) {
        uiState.errorMessage?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.clearError()
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val copyInput = try {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                false
            } catch (error: SecurityException) {
                true
            }
            viewModel.createJob(uri, copyInput) { id, title ->
                ProcessingService.start(context, id, title)
                onOpenJob(id)
            }
        }
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        picker.launch(arrayOf("video/*"))
    }
    val openPicker = {
        val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (needsPermission) {
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            picker.launch(arrayOf("video/*"))
        }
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
                .statusBarsPadding(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppLogo()
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "ViDub",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "Dịch & lồng tiếng video tự động",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            item {
                HeroCard(isCreating = uiState.isCreating, onPickVideo = openPicker)
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SectionHeader(title = "Quy trình tự động")
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ProcessStepCard(
                            modifier = Modifier.weight(1f),
                            number = "01",
                            icon = Icons.Rounded.Subtitles,
                            accent = Indigo700,
                            title = "Nhận dạng phụ đề",
                            description = "Đọc phụ đề có sẵn hoặc nghe giọng nói trong video.",
                        )
                        ProcessStepCard(
                            modifier = Modifier.weight(1f),
                            number = "02",
                            icon = Icons.Rounded.Translate,
                            accent = Teal600,
                            title = "Dịch tiếng Việt",
                            description = "Dịch tự nhiên bằng ML Kit hoặc AI trực tuyến.",
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ProcessStepCard(
                            modifier = Modifier.weight(1f),
                            number = "03",
                            icon = Icons.Rounded.RecordVoiceOver,
                            accent = Orange500,
                            title = "Lồng tiếng",
                            description = "Tạo giọng đọc tiếng Việt khớp từng câu.",
                        )
                        ProcessStepCard(
                            modifier = Modifier.weight(1f),
                            number = "04",
                            icon = Icons.Rounded.MovieFilter,
                            accent = Pink600,
                            title = "Xuất video",
                            description = "Ghép âm thanh, phụ đề và lưu vào thư viện.",
                        )
                    }
                }
            }
            item {
                SectionHeader(
                    title = "Gần đây",
                    actionLabel = if (uiState.totalJobs > 0) "Xem tất cả" else null,
                    onAction = onOpenLibrary,
                )
            }
            if (uiState.recentJobs.isEmpty()) {
                item {
                    Card(
                        shape = RoundedCornerShape(22.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Movie,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                            Spacer(Modifier.width(14.dp))
                            Column {
                                Text("Chưa có video nào", style = MaterialTheme.typography.titleSmall)
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    "Chọn một video để bắt đầu dịch và lồng tiếng tự động.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            } else {
                items(uiState.recentJobs, key = { it.id }) { job: Job ->
                    JobCard(job = job, onClick = { onOpenJob(job.id) })
                }
            }
            item {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f)),
                ) {
                    Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
                        Icon(
                            imageVector = Icons.Rounded.Lightbulb,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "Mẹo: Ứng dụng xử lý hoàn toàn trên thiết bị với ML Kit, Vosk và giọng đọc Android. Bật AI trực tuyến trong Cài đặt để có bản dịch tự nhiên hơn.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroCard(
    isCreating: Boolean,
    onPickVideo: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(Color(0xFF312E81), Color(0xFF6D28D9), Color(0xFF9333EA)),
                ),
            ),
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            drawCircle(
                color = Color.White.copy(alpha = 0.08f),
                radius = size.minDimension * 0.62f,
                center = Offset(size.width * 1.02f, size.height * 0.02f),
            )
            drawCircle(
                color = Color(0xFFFDBA74).copy(alpha = 0.16f),
                radius = size.minDimension * 0.34f,
                center = Offset(size.width * 0.88f, size.height * 0.96f),
            )
            val barCount = 16
            val barWidth = 4.dp.toPx()
            val gap = 5.dp.toPx()
            val startX = size.width - barCount * (barWidth + gap) - 10.dp.toPx()
            val baseY = size.height - 16.dp.toPx()
            for (i in 0 until barCount) {
                val height = (10 + ((i * 29) % 38)).dp.toPx()
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.16f),
                    topLeft = Offset(startX + i * (barWidth + gap), baseY - height),
                    size = Size(barWidth, height),
                    cornerRadius = CornerRadius(barWidth / 2f),
                )
            }
        }
        Column(
            modifier = Modifier.padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(
                color = Color.White.copy(alpha = 0.16f),
                contentColor = Color.White,
                shape = RoundedCornerShape(50),
            ) {
                Text(
                    text = "TỰ ĐỘNG 100% • TIẾNG VIỆT",
                    style = MaterialTheme.typography.labelSmall,
                    letterSpacing = 0.7.sp,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
            Text(
                text = "Biến mọi video thành tiếng Việt",
                style = MaterialTheme.typography.headlineLarge,
                color = Color.White,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Tự động nhận dạng phụ đề, dịch sang tiếng Việt, lồng tiếng và xuất video chỉ với một lần chạm.",
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.86f),
            )
            Button(
                onClick = onPickVideo,
                enabled = !isCreating,
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color.White,
                    contentColor = Indigo700,
                    disabledContainerColor = Color.White.copy(alpha = 0.75f),
                    disabledContentColor = Indigo700,
                ),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
            ) {
                if (isCreating) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = Indigo700,
                    )
                } else {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (isCreating) "Đang chuẩn bị..." else "Chọn video",
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Phụ đề", "Lồng tiếng", "Xuất MP4").forEach { label ->
                    Surface(
                        color = Color.White.copy(alpha = 0.13f),
                        contentColor = Color.White,
                        shape = RoundedCornerShape(50),
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProcessStepCard(
    modifier: Modifier,
    number: String,
    icon: ImageVector,
    accent: Color,
    title: String,
    description: String,
) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(accent.copy(alpha = 0.13f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = number,
                style = MaterialTheme.typography.labelSmall,
                color = accent,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(2.dp))
            Text(text = title, style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
