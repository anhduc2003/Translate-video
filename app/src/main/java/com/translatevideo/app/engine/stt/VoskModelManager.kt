package com.translatevideo.app.engine.stt

import android.content.Context
import android.util.Log
import com.translatevideo.app.domain.model.SourceLanguage
import com.translatevideo.app.domain.pipeline.PipelineException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.ZipInputStream
import kotlin.coroutines.coroutineContext

class VoskModelManager(
    context: Context,
    private val client: OkHttpClient,
) {
    private val modelsDir = File(context.filesDir, "vosk-models")

    fun isModelReady(language: SourceLanguage): Boolean {
        val spec = language.voskModel ?: return false
        return findModelRoot(File(modelsDir, spec.directoryName)) != null
    }

    suspend fun ensureModel(
        language: SourceLanguage,
        onProgress: (Float, String) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val spec = language.voskModel
            ?: throw PipelineException("Chưa hỗ trợ nhận dạng ngoại tuyến cho ${language.label}. Hãy chọn ngôn ngữ nguồn khác hoặc bật AI trực tuyến.")
        val targetDir = File(modelsDir, spec.directoryName)
        findModelRoot(targetDir)?.let {
            onProgress(1f, "Mô hình giọng nói ${language.label} đã sẵn sàng.")
            return@withContext it
        }
        modelsDir.mkdirs()
        if (targetDir.exists()) runCatching { targetDir.deleteRecursively() }
        val partFile = File(modelsDir, "${spec.directoryName}.zip.part")
        val tempDir = File(modelsDir, "${spec.directoryName}.tmp")
        runCatching { partFile.delete(); tempDir.deleteRecursively() }
        try {
            onProgress(0f, "Đang tải mô hình giọng nói ${language.label} (~${spec.approximateSizeMb} MB)...")
            val request = Request.Builder().url(spec.url).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw PipelineException("Không thể tải mô hình giọng nói ${language.label} (mã HTTP ${response.code}).")
                }
                val body = response.body ?: throw PipelineException("Máy chủ mô hình giọng nói trả về dữ liệu rỗng.")
                val total = body.contentLength()
                body.byteStream().use { input ->
                    FileOutputStream(partFile).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var downloaded = 0L
                        var lastPercent = -1
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            val fraction = if (total > 0) (downloaded.toDouble() / total).toFloat() else 0f
                            val percent = (fraction * 100).toInt()
                            if (percent != lastPercent) {
                                lastPercent = percent
                                onProgress(
                                    (fraction * 0.85f).coerceIn(0f, 0.85f),
                                    "Đang tải mô hình ${language.label}... $percent%",
                                )
                            }
                        }
                    }
                }
            }
            coroutineContext.ensureActive()
            onProgress(0.88f, "Đang giải nén mô hình giọng nói...")
            tempDir.mkdirs()
            unzip(partFile, tempDir)
            val root = findModelRoot(tempDir)
                ?: throw PipelineException("Mô hình giọng nói tải về không hợp lệ.")
            if (root == tempDir) {
                if (!tempDir.renameTo(targetDir)) {
                    tempDir.copyRecursively(targetDir, overwrite = true)
                    tempDir.deleteRecursively()
                }
            } else {
                if (!root.renameTo(targetDir)) {
                    root.copyRecursively(targetDir, overwrite = true)
                    tempDir.deleteRecursively()
                } else {
                    tempDir.deleteRecursively()
                }
            }
            partFile.delete()
            val ready = findModelRoot(targetDir) ?: targetDir
            onProgress(1f, "Mô hình giọng nói ${language.label} đã sẵn sàng.")
            ready
        } catch (error: PipelineException) {
            runCatching { partFile.delete(); tempDir.deleteRecursively() }
            throw error
        } catch (error: IOException) {
            runCatching { partFile.delete(); tempDir.deleteRecursively() }
            throw PipelineException("Không thể tải mô hình giọng nói ${language.label}. Kiểm tra kết nối mạng và thử lại.", error)
        } catch (error: Exception) {
            runCatching { partFile.delete(); tempDir.deleteRecursively() }
            throw error
        }
    }

    private fun unzip(zipFile: File, destination: File) {
        val destinationPath = destination.canonicalPath + File.separator
        ZipInputStream(zipFile.inputStream().buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val target = File(destination, entry.name)
                val canonical = target.canonicalPath
                if (!canonical.startsWith(destinationPath) && canonical != destination.canonicalPath) {
                    throw PipelineException("Tệp mô hình giọng nói không hợp lệ.")
                }
                if (entry.isDirectory) {
                    target.mkdirs()
                } else {
                    target.parentFile?.mkdirs()
                    FileOutputStream(target).use { output -> zip.copyTo(output, 64 * 1024) }
                }
                zip.closeEntry()
            }
        }
    }

    private fun findModelRoot(dir: File): File? {
        if (!dir.exists() || !dir.isDirectory) return null
        if (File(dir, "conf/model.conf").exists() || File(dir, "am/final.mdl").exists()) return dir
        val children = dir.listFiles()?.filter { it.isDirectory }.orEmpty()
        for (child in children) {
            if (File(child, "conf/model.conf").exists() || File(child, "am/final.mdl").exists()) return child
        }
        return null
    }

    companion object {
        private const val TAG = "VoskModelManager"
    }
}
