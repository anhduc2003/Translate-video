package com.translatevideo.app.data.media

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import androidx.annotation.RequiresApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

class OutputPublisher(private val context: Context) {
    suspend fun publish(sourceFile: File, title: String): String? = withContext(Dispatchers.IO) {
        if (!sourceFile.exists()) return@withContext null
        val displayName = sanitizeFileName(title)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            publishToMediaStore(sourceFile, displayName)
        } else {
            publishToAppMovies(sourceFile, displayName)
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun publishToMediaStore(sourceFile: File, displayName: String): String? {
        val resolver = context.contentResolver
        val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/TranslateVideo")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        var uri: Uri? = null
        return try {
            uri = resolver.insert(collection, values) ?: return null
            resolver.openOutputStream(uri)?.use { output ->
                sourceFile.inputStream().use { input -> input.copyTo(output, DEFAULT_BUFFER_SIZE) }
            } ?: throw IllegalStateException("Không mở được tệp đầu ra.")
            val done = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
            uri.toString()
        } catch (error: Exception) {
            Log.w(TAG, "Không thể lưu video vào MediaStore", error)
            runCatching { uri?.let { resolver.delete(it, null, null) } }
            null
        }
    }

    private fun publishToAppMovies(sourceFile: File, displayName: String): String? {
        return try {
            val baseDir = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir
            val dir = File(baseDir, "TranslateVideo").apply { mkdirs() }
            var destination = File(dir, displayName)
            var counter = 2
            while (destination.exists()) {
                destination = File(dir, displayName.removeSuffix(".mp4") + "_$counter.mp4")
                counter++
            }
            sourceFile.inputStream().use { input ->
                FileOutputStream(destination).use { output -> input.copyTo(output, DEFAULT_BUFFER_SIZE) }
            }
            Uri.fromFile(destination).toString()
        } catch (error: Exception) {
            Log.w(TAG, "Không thể sao chép video đầu ra", error)
            null
        }
    }

    fun deletePublished(uriString: String?) {
        if (uriString.isNullOrBlank()) return
        runCatching {
            val uri = Uri.parse(uriString)
            when (uri.scheme) {
                "content" -> context.contentResolver.delete(uri, null, null)
                "file" -> uri.path?.let { File(it).delete() }
            }
        }
    }

    fun sanitizeFileName(title: String): String {
        val base = title.substringBeforeLast('.').ifBlank { title }
            .replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "_")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .take(70)
            .ifBlank { "video" }
        return "${base}_vi.mp4"
    }

    companion object {
        private const val TAG = "OutputPublisher"
    }
}
