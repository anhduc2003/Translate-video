package com.translatevideo.app.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.translatevideo.app.data.di.AppContainer
import com.translatevideo.app.domain.model.Job
import com.translatevideo.app.service.ProcessingService
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class LibraryFilter(val label: String) {
    ALL("Tất cả"),
    COMPLETED("Hoàn tất"),
    ACTIVE("Đang xử lý"),
    FAILED("Lỗi / Đã hủy"),
}

class LibraryViewModel(private val container: AppContainer) : ViewModel() {
    val jobs: StateFlow<List<Job>> = container.jobRepository.observeJobs()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val messages = _messages.asSharedFlow()

    fun deleteJob(jobId: String) {
        viewModelScope.launch {
            val job = container.jobRepository.getJob(jobId)
            if (job?.isActive == true) {
                ProcessingService.cancel(container.appContext, jobId)
            }
            runCatching { container.jobRepository.deleteJob(jobId) }
                .onFailure { _messages.tryEmit(it.message ?: "Không thể xóa video.") }
        }
    }
}
