package com.translatevideo.app.ui.home

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.translatevideo.app.data.di.AppContainer
import com.translatevideo.app.domain.model.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class HomeUiState(
    val recentJobs: List<Job> = emptyList(),
    val totalJobs: Int = 0,
    val isCreating: Boolean = false,
    val errorMessage: String? = null,
)

class HomeViewModel(private val container: AppContainer) : ViewModel() {
    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            container.jobRepository.observeJobs().collect { jobs ->
                _uiState.update { it.copy(recentJobs = jobs.take(3), totalJobs = jobs.size) }
            }
        }
    }

    fun createJob(uri: Uri, copyInput: Boolean, onCreated: (String, String) -> Unit) {
        if (_uiState.value.isCreating) return
        _uiState.update { it.copy(isCreating = true, errorMessage = null) }
        viewModelScope.launch {
            runCatching {
                val title = container.jobRepository.displayName(uri) ?: "Video"
                val id = withContext(Dispatchers.IO) {
                    container.jobRepository.createJob(uri, title, copyInput = copyInput)
                }
                id to title
            }.onSuccess { (id, title) ->
                _uiState.update { it.copy(isCreating = false) }
                onCreated(id, title)
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        isCreating = false,
                        errorMessage = error.message ?: "Không thể chuẩn bị video đã chọn.",
                    )
                }
            }
        }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }
}
