package com.translatevideo.app.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.translatevideo.app.TranslateVideoApp
import com.translatevideo.app.data.di.AppContainer
import com.translatevideo.app.domain.model.Job
import com.translatevideo.app.domain.model.PipelineProgress
import com.translatevideo.app.domain.model.PipelineRequest
import com.translatevideo.app.domain.pipeline.PipelineException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job as CoroutineJob
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FileOutputStream
import java.util.Collections

class ProcessingService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queue = Channel<String>(Channel.UNLIMITED)
    private val cancelledIds = Collections.synchronizedSet(mutableSetOf<String>())
    private lateinit var container: AppContainer
    private lateinit var notifications: NotificationHelper
    @Volatile private var currentJobId: String? = null
    @Volatile private var currentJobHandle: CoroutineJob? = null
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        container = (application as TranslateVideoApp).container
        notifications = NotificationHelper(this)
        notifications.createChannels()
        serviceScope.launch {
            while (isActive) {
                val jobId = withTimeoutOrNull(500L) { queue.receive() }
                if (jobId == null) {
                    if (currentJobId == null) break
                    continue
                }
                if (cancelledIds.remove(jobId)) continue
                val handle = serviceScope.launch(start = CoroutineStart.LAZY) { processJob(jobId) }
                currentJobHandle = handle
                currentJobId = jobId
                handle.start()
                handle.join()
                currentJobHandle = null
                currentJobId = null
            }
            runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        val jobId = intent?.getStringExtra(EXTRA_JOB_ID)
        if (jobId.isNullOrBlank()) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (action == ACTION_CANCEL) {
            handleCancel(jobId)
            return START_NOT_STICKY
        }
        if (action == ACTION_START) {
            val title = intent.getStringExtra(EXTRA_JOB_TITLE).orEmpty().ifBlank { "Video" }
            startForegroundCompat(jobId, title)
            queue.trySend(jobId)
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startForegroundCompat(jobId: String, title: String) {
        val notification = notifications.buildProgressNotification(
            title = title,
            percent = 0,
            message = "Đang chuẩn bị xử lý...",
            jobId = jobId,
        )
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        ServiceCompat.startForeground(this, NotificationHelper.PROGRESS_NOTIFICATION_ID, notification, type)
    }

    private fun handleCancel(jobId: String) {
        if (currentJobId == jobId) {
            currentJobHandle?.cancel()
        } else {
            cancelledIds += jobId
        }
        serviceScope.launch {
            withContext(NonCancellable) {
                runCatching { container.jobRepository.markCancelled(jobId) }
            }
        }
    }

    private suspend fun processJob(jobId: String) {
        if (cancelledIds.remove(jobId)) {
            withContext(NonCancellable) {
                runCatching { container.jobRepository.markCancelled(jobId) }
            }
            return
        }
        val job = container.jobRepository.getJob(jobId) ?: return
        if (job.status == com.translatevideo.app.domain.model.JobStatus.COMPLETED) return
        acquireWakeLock()
        try {
            if (!container.jobRepository.markRunning(jobId)) return
            val settings = container.settingsRepository.current()
            val apiKey = container.settingsRepository.apiKey()
            val inputPath = resolveInputPath(job)
            val request = PipelineRequest(
                jobId = jobId,
                title = job.title,
                sourceUri = job.sourceUri,
                inputPath = inputPath,
                jobDir = container.jobRepository.jobDir(jobId).absolutePath,
                settings = settings,
                apiKey = apiKey,
            )
            var lastUpdateAt = 0L
            var lastPercent = -1
            val result = container.pipeline.run(request) { progress ->
                val now = System.currentTimeMillis()
                val percent = (progress.overallProgress * 100).toInt().coerceIn(0, 100)
                if (now - lastUpdateAt >= 250L || percent != lastPercent) {
                    lastUpdateAt = now
                    lastPercent = percent
                    serviceScope.launch {
                        runCatching { container.jobRepository.updateProgress(jobId, progress) }
                    }
                    notifications.updateProgress(job.title, percent, progress.message, jobId)
                }
            }
            notifications.updateProgress(job.title, 99, "Đang lưu video vào thư viện...", jobId)
            val outputUri = container.outputPublisher.publish(File(result.outputFile), job.title)
            val completed = container.jobRepository.markCompleted(jobId, result, outputUri)
            if (completed) {
                container.jobRepository.cleanupTempFiles(jobId)
                notifications.notifyDone(jobId, job.title)
            } else {
                container.outputPublisher.deletePublished(outputUri)
                notifications.cancelProgress()
            }
        } catch (error: CancellationException) {
            withContext(NonCancellable) {
                runCatching { container.jobRepository.markCancelled(jobId) }
            }
            notifications.cancelProgress()
        } catch (error: Exception) {
            Log.e(TAG, "Xử lý video thất bại", error)
            withContext(NonCancellable) {
                runCatching { container.jobRepository.markFailed(jobId, friendlyMessage(error)) }
            }
            notifications.cancelProgress()
        } finally {
            releaseWakeLock()
        }
    }

    private suspend fun resolveInputPath(job: Job): String = withContext(Dispatchers.IO) {
        val local = job.localInputPath?.let { File(it) }
        if (local != null && local.exists()) return@withContext local.absolutePath
        val uri = Uri.parse(job.sourceUri)
        when (uri.scheme) {
            "file" -> uri.path ?: job.sourceUri
            "content" -> {
                val destination = File(container.jobRepository.jobDir(job.id), "input.mp4")
                val part = File(destination.parentFile, destination.name + ".part")
                runCatching { part.delete() }
                val input = runCatching { contentResolver.openInputStream(uri) }.getOrNull()
                    ?: throw PipelineException(
                        "Không thể đọc video đã chọn. Hãy chọn lại video hoặc cấp quyền truy cập.",
                    )
                try {
                    input.use { source ->
                        FileOutputStream(part).use { output ->
                            val buffer = ByteArray(1024 * 1024)
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val read = source.read(buffer)
                                if (read < 0) break
                                if (read > 0) output.write(buffer, 0, read)
                            }
                            output.flush()
                        }
                    }
                    if (part.length() <= 0L) {
                        throw PipelineException("Video đã chọn rỗng hoặc không hợp lệ.")
                    }
                    runCatching { destination.delete() }
                    if (!part.renameTo(destination)) {
                        throw PipelineException("Không thể hoàn tất sao chép video đã chọn.")
                    }
                    destination.absolutePath
                } catch (error: CancellationException) {
                    runCatching { part.delete() }
                    throw error
                } catch (error: PipelineException) {
                    runCatching { part.delete() }
                    throw error
                } catch (error: Exception) {
                    runCatching { part.delete() }
                    throw PipelineException("Không thể sao chép video đã chọn vào bộ nhớ ứng dụng.", error)
                }
            }
            else -> job.sourceUri
        }
    }

    private fun friendlyMessage(error: Throwable): String {
        val raw = when (error) {
            is PipelineException -> error.message
            else -> error.message ?: "Đã xảy ra lỗi không xác định."
        }.orEmpty().trim()
        return raw.ifBlank { "Đã xảy ra lỗi không xác định." }.take(1_200)
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        runCatching {
            val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ViDub:processing").apply {
                setReferenceCounted(false)
                acquire(6 * 60 * 60 * 1000L)
            }
        }
    }

    private fun releaseWakeLock() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        wakeLock = null
    }

    companion object {
        private const val TAG = "ProcessingService"
        const val ACTION_START = "com.translatevideo.app.action.START_PROCESSING"
        const val ACTION_CANCEL = "com.translatevideo.app.action.CANCEL_PROCESSING"
        const val EXTRA_JOB_ID = "job_id"
        const val EXTRA_JOB_TITLE = "job_title"

        fun start(context: Context, jobId: String, title: String) {
            val intent = Intent(context, ProcessingService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_JOB_ID, jobId)
                putExtra(EXTRA_JOB_TITLE, title)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun cancel(context: Context, jobId: String) {
            val intent = Intent(context, ProcessingService::class.java).apply {
                action = ACTION_CANCEL
                putExtra(EXTRA_JOB_ID, jobId)
            }
            runCatching { context.startService(intent) }
        }
    }
}
