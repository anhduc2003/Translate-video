package com.translatevideo.app.ui.job

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.translatevideo.app.data.di.AppContainer
import com.translatevideo.app.domain.model.Job
import com.translatevideo.app.service.ProcessingService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class JobViewModel(
    private val container: AppContainer,
    private val jobId: String,
) : ViewModel() {
    val job: StateFlow<Job?> = container.jobRepository.observeJob(jobId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun cancel() {
        ProcessingService.cancel(container.appContext, jobId)
    }

    fun retry() {
        viewModelScope.launch {
            val current = container.jobRepository.getJob(jobId) ?: return@launch
            container.jobRepository.retryJob(jobId)
            ProcessingService.start(container.appContext, jobId, current.title)
        }
    }

    fun delete(onDeleted: () -> Unit) {
        viewModelScope.launch {
            val current = container.jobRepository.getJob(jobId)
            if (current?.isActive == true) {
                ProcessingService.cancel(container.appContext, jobId)
            }
            runCatching { container.jobRepository.deleteJob(jobId) }
            withContext(Dispatchers.Main) { onDeleted() }
        }
    }
}
