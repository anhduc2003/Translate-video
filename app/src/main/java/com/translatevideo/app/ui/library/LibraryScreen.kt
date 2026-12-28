package com.translatevideo.app.ui.library

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.translatevideo.app.domain.model.Job
import com.translatevideo.app.domain.model.JobStatus
import com.translatevideo.app.ui.appViewModel
import com.translatevideo.app.ui.components.EmptyState
import com.translatevideo.app.ui.components.JobCard

@Composable
fun LibraryScreen(
    onOpenJob: (String) -> Unit,
    onGoHome: () -> Unit,
) {
    val viewModel: LibraryViewModel = appViewModel { LibraryViewModel(it) }
    val jobs by viewModel.jobs.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var filter by remember { mutableStateOf(LibraryFilter.ALL) }
    var pendingDelete by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(Unit) {
        viewModel.messages.collect { snackbarHostState.showSnackbar(it) }
    }

    val filtered = remember(jobs, filter) {
        when (filter) {
            LibraryFilter.ALL -> jobs
            LibraryFilter.COMPLETED -> jobs.filter { it.status == JobStatus.COMPLETED }
            LibraryFilter.ACTIVE -> jobs.filter { it.isActive }
            LibraryFilter.FAILED -> jobs.filter { it.status == JobStatus.FAILED || it.status == JobStatus.CANCELLED }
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
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Text(
                    text = "Lịch sử",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Tất cả video bạn đã xử lý",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LibraryFilter.entries.forEach { option ->
                        val selected = filter == option
                        FilterChip(
                            selected = selected,
                            onClick = { filter = option },
                            label = { Text(option.label) },
                            shape = MaterialTheme.shapes.small,
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                        )
                    }
                }
            }
            if (filtered.isEmpty()) {
                item {
                    EmptyState(
                        icon = Icons.Rounded.VideoLibrary,
                        title = if (jobs.isEmpty()) "Chưa có video nào" else "Không có video phù hợp",
                        message = if (jobs.isEmpty()) {
                            "Chọn một video để bắt đầu dịch phụ đề và lồng tiếng tiếng Việt hoàn toàn tự động."
                        } else {
                            "Thử chọn bộ lọc khác để xem các video còn lại."
                        },
                        actionLabel = if (jobs.isEmpty()) "Tạo video mới" else null,
                        onAction = if (jobs.isEmpty()) onGoHome else null,
                    )
                }
            } else {
                items(filtered, key = { it.id }) { job ->
                    JobCard(
                        job = job,
                        onClick = { onOpenJob(job.id) },
                        onDelete = { pendingDelete = job },
                    )
                }
            }
        }
    }

    pendingDelete?.let { job ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Xóa video này?") },
            text = {
                Text("Video \"${job.title}\" và bản lồng tiếng sẽ bị xóa khỏi ứng dụng và Thư viện.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.deleteJob(job.id)
                        pendingDelete = null
                    },
                ) {
                    Text("Xóa", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text("Hủy")
                }
            },
        )
    }
}
