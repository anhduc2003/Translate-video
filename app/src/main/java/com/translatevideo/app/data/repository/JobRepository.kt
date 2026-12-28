package com.translatevideo.app.data.repository

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.translatevideo.app.data.db.JobDao
import com.translatevideo.app.data.db.JobEntity
import com.translatevideo.app.data.media.OutputPublisher
import com.translatevideo.app.domain.model.CuePair
import com.translatevideo.app.domain.model.Job
import com.translatevideo.app.domain.model.JobStatus
import com.translatevideo.app.domain.model.PipelineProgress
import com.translatevideo.app.domain.model.PipelineResult
import com.translatevideo.app.domain.model.PipelineStage
import com.translatevideo.app.domain.model.SubtitleSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class JobRepository(
    private val context: Context,
    private val dao: JobDao,
    private val gson: Gson,
    private val outputPublisher: OutputPublisher,
) {
    private val jobsDir = File(context.filesDir, "jobs")
    private val cueListType = object : TypeToken<List<CuePair>>() {}.type
    private val updateMutex = Mutex()
    private val cleanupMutex = Mutex()
    private val activeJobs = ConcurrentHashMap.newKeySet<String>()

    fun observeJobs(): Flow<List<Job>> = dao.observeAll()
        .map { entities -> entities.map { it.toDomain() } }
        .flowOn(Dispatchers.Default)

    fun observeJob(id: String): Flow<Job?> = dao.observeById(id)
        .map { it?.toDomain() }
        .flowOn(Dispatchers.Default)

    suspend fun getJob(id: String): Job? = dao.getById(id)?.toDomain()

    fun jobDir(id: String): File = File(jobsDir, id)

    suspend fun createJob(sourceUri: Uri, title: String, copyInput: Boolean): String = withContext(Dispatchers.IO) {
        val id = UUID.randomUUID().toString()
        val dir = jobDir(id).apply { mkdirs() }
        try {
            val localInput = if (copyInput) copyInputToJobDir(sourceUri, dir) else null
            val now = System.currentTimeMillis()
            val cleanTitle = sanitizeTitle(title.ifBlank { displayName(sourceUri) ?: "Video" })
            val entity = JobEntity(
                id = id,
                title = cleanTitle,
                sourceUri = sourceUri.toString(),
                localInputPath = localInput?.absolutePath,
                outputPath = null,
                outputUri = null,
                status = JobStatus.QUEUED.name,
                stage = PipelineStage.PREPARING.name,
                progress = 0f,
                statusMessage = "Đang chờ xử lý...",
                errorMessage = null,
                durationMs = 0L,
                sourceLanguage = null,
                subtitleSource = null,
                cueCount = 0,
                translatedCueCount = 0,
                voiceName = null,
                cuesJson = null,
                createdAt = now,
                updatedAt = now,
                completedAt = null,
                fileSizeBytes = null,
            )
            dao.upsert(entity)
            id
        } catch (error: Exception) {
            runCatching { dir.deleteRecursively() }
            throw error
        }
    }

    suspend fun markRunning(id: String): Boolean = cleanupMutex.withLock {
        activeJobs += id
        try {
            var started = false
            update(id) { entity ->
                if (entity.status != JobStatus.QUEUED.name) return@update entity
                started = true
                entity.copy(
                    status = JobStatus.RUNNING.name,
                    stage = PipelineStage.PREPARING.name,
                    progress = 0f,
                    statusMessage = "Đang chuẩn bị xử lý...",
                    errorMessage = null,
                    updatedAt = System.currentTimeMillis(),
                )
            }
            if (!started) activeJobs -= id
            started
        } catch (error: Throwable) {
            activeJobs -= id
            throw error
        }
    }

    suspend fun updateProgress(id: String, progress: PipelineProgress) {
        update(id) { entity ->
            if (entity.status != JobStatus.RUNNING.name && entity.status != JobStatus.QUEUED.name) return@update entity
            entity.copy(
                stage = progress.stage.name,
                progress = progress.overallProgress.coerceIn(0f, 1f),
                statusMessage = progress.message,
                cueCount = progress.cueCount ?: entity.cueCount,
                translatedCueCount = progress.translatedCueCount ?: entity.translatedCueCount,
                updatedAt = System.currentTimeMillis(),
            )
        }
    }

    suspend fun markCompleted(id: String, result: PipelineResult, outputUri: String?): Boolean =
        cleanupMutex.withLock {
            try {
                var completed = false
                update(id) { entity ->
                    if (entity.status != JobStatus.RUNNING.name) return@update entity
                    completed = true
                    val now = System.currentTimeMillis()
                    entity.copy(
                        status = JobStatus.COMPLETED.name,
                        stage = PipelineStage.DONE.name,
                        progress = 1f,
                        statusMessage = "Hoàn tất",
                        errorMessage = null,
                        durationMs = result.durationMs,
                        sourceLanguage = result.detectedLanguage.code,
                        subtitleSource = result.subtitleSource.name,
                        cueCount = result.cues.size,
                        translatedCueCount = result.cues.size,
                        voiceName = result.voiceName,
                        cuesJson = gson.toJson(result.cues),
                        outputPath = result.outputFile,
                        outputUri = outputUri,
                        completedAt = now,
                        updatedAt = now,
                        fileSizeBytes = result.fileSizeBytes,
                    )
                }
                completed
            } finally {
                activeJobs -= id
            }
        }

    suspend fun markFailed(id: String, message: String) {
        cleanupMutex.withLock {
            try {
                update(id) { entity ->
                    if (entity.status != JobStatus.RUNNING.name && entity.status != JobStatus.QUEUED.name) {
                        return@update entity
                    }
                    entity.copy(
                        status = JobStatus.FAILED.name,
                        statusMessage = "Xử lý thất bại",
                        errorMessage = message,
                        updatedAt = System.currentTimeMillis(),
                    )
                }
            } finally {
                activeJobs -= id
            }
        }
    }

    suspend fun markCancelled(id: String) {
        cleanupMutex.withLock {
            try {
                update(id) { entity ->
                    if (entity.status != JobStatus.RUNNING.name && entity.status != JobStatus.QUEUED.name) {
                        return@update entity
                    }
                    entity.copy(
                        status = JobStatus.CANCELLED.name,
                        statusMessage = "Đã hủy xử lý",
                        errorMessage = null,
                        updatedAt = System.currentTimeMillis(),
                    )
                }
            } finally {
                activeJobs -= id
            }
        }
    }

    suspend fun retryJob(id: String) {
        cleanupMutex.withLock {
            activeJobs -= id
            update(id) { entity ->
                if (entity.status != JobStatus.FAILED.name && entity.status != JobStatus.CANCELLED.name) {
                    return@update entity
                }
                entity.outputPath?.let { runCatching { File(it).delete() } }
                entity.copy(
                    status = JobStatus.QUEUED.name,
                    stage = PipelineStage.PREPARING.name,
                    progress = 0f,
                    statusMessage = "Đang chờ xử lý...",
                    errorMessage = null,
                    durationMs = 0L,
                    sourceLanguage = null,
                    subtitleSource = null,
                    cueCount = 0,
                    translatedCueCount = 0,
                    voiceName = null,
                    cuesJson = null,
                    outputPath = null,
                    outputUri = null,
                    completedAt = null,
                    fileSizeBytes = null,
                    updatedAt = System.currentTimeMillis(),
                )
            }
        }
    }

    suspend fun recoverInterruptedJobs(appStartedAt: Long = System.currentTimeMillis()) {
        val active = dao.getActive().filter { it.updatedAt < appStartedAt }
        for (entity in active) {
            markFailed(
                entity.id,
                "Tiến trình bị gián đoạn khi ứng dụng đóng. Nhấn Thử lại để tiếp tục.",
            )
        }
    }

    suspend fun deleteJob(id: String) {
        cleanupMutex.withLock {
            updateMutex.withLock {
                activeJobs -= id
                val entity = dao.getById(id)
                if (entity != null) {
                    outputPublisher.deletePublished(entity.outputUri)
                }
                runCatching { jobDir(id).deleteRecursively() }
                dao.deleteById(id)
            }
        }
    }

    suspend fun cleanupTempFiles(id: String) {
        withContext(Dispatchers.IO) {
            val dir = jobDir(id)
            TEMP_NAMES.forEach { name -> runCatching { File(dir, name).deleteRecursively() } }
        }
    }

    suspend fun cleanupAllTempFiles() {
        cleanupMutex.withLock {
            withContext(Dispatchers.IO) {
                val active = activeJobs.toSet() +
                    runCatching { dao.getActive().map { it.id } }.getOrDefault(emptyList())
                jobsDir.listFiles()?.forEach { dir ->
                    if (dir.name in active) return@forEach
                    TEMP_NAMES.forEach { name -> runCatching { File(dir, name).deleteRecursively() } }
                }
            }
        }
    }

    fun displayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0) cursor.getString(index) else null
                } else {
                    null
                }
            }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')
    }

    private fun copyInputToJobDir(uri: Uri, dir: File): File {
        val name = displayName(uri).orEmpty()
        val extension = name.substringAfterLast('.', "").lowercase()
            .takeIf { it.matches(Regex("[a-z0-9]{2,5}")) }
            ?: extensionFromMime(context.contentResolver.getType(uri))
        val destination = File(dir, "input.$extension")
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("Không thể đọc video đã chọn.")
        input.use { source ->
            FileOutputStream(destination).use { output -> source.copyTo(output, 1024 * 1024) }
        }
        if (destination.length() <= 0L) {
            destination.delete()
            throw IllegalStateException("Video đã chọn rỗng hoặc không hợp lệ.")
        }
        return destination
    }

    private fun extensionFromMime(mime: String?): String {
        return when (mime?.lowercase()) {
            "video/mp4" -> "mp4"
            "video/x-matroska", "video/mkv" -> "mkv"
            "video/webm" -> "webm"
            "video/quicktime" -> "mov"
            "video/x-msvideo", "video/avi" -> "avi"
            "video/3gpp" -> "3gp"
            "video/x-flv" -> "flv"
            else -> "mp4"
        }
    }

    private fun sanitizeTitle(raw: String): String {
        val withoutExtension = raw.substringBeforeLast('.').ifBlank { raw }
        return withoutExtension.replace(Regex("""\s+"""), " ").trim().take(100).ifBlank { "Video" }
    }

    private suspend fun update(id: String, transform: (JobEntity) -> JobEntity) {
        updateMutex.withLock {
            val current = dao.getById(id) ?: return
            val updated = transform(current)
            if (updated != current) dao.upsert(updated)
        }
    }

    private fun JobEntity.toDomain(): Job {
        val cues = if (cuesJson.isNullOrBlank()) {
            emptyList()
        } else {
            runCatching { gson.fromJson<List<CuePair>>(cuesJson, cueListType) }.getOrDefault(emptyList())
        }
        return Job(
            id = id,
            title = title,
            sourceUri = sourceUri,
            localInputPath = localInputPath,
            outputPath = outputPath,
            outputUri = outputUri,
            status = runCatching { JobStatus.valueOf(status) }.getOrDefault(JobStatus.FAILED),
            stage = runCatching { PipelineStage.valueOf(stage) }.getOrDefault(PipelineStage.PREPARING),
            progress = progress.coerceIn(0f, 1f),
            statusMessage = statusMessage,
            errorMessage = errorMessage,
            durationMs = durationMs,
            sourceLanguage = sourceLanguage,
            subtitleSource = subtitleSource?.let { runCatching { SubtitleSource.valueOf(it) }.getOrNull() },
            cueCount = cueCount,
            translatedCueCount = translatedCueCount,
            voiceName = voiceName,
            cues = cues,
            createdAt = createdAt,
            updatedAt = updatedAt,
            completedAt = completedAt,
            fileSizeBytes = fileSizeBytes,
        )
    }

    companion object {
        private const val TAG = "JobRepository"
        private val TEMP_NAMES = listOf(
            "audio.pcm",
            "audio.wav",
            "audio.mp3",
            "chunks",
            "tts",
            "dub.wav",
            "original.srt",
            "vi.srt",
            "embedded.srt",
        )
    }
}
