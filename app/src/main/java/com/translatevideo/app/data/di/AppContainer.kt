package com.translatevideo.app.data.di

import android.content.Context
import com.google.gson.Gson
import com.translatevideo.app.data.db.AppDatabase
import com.translatevideo.app.data.media.OutputPublisher
import com.translatevideo.app.data.prefs.KeystoreSecretStore
import com.translatevideo.app.data.prefs.SecretStore
import com.translatevideo.app.data.prefs.SettingsRepository
import com.translatevideo.app.data.repository.JobRepository
import com.translatevideo.app.domain.pipeline.VideoPipeline
import com.translatevideo.app.engine.ffmpeg.FfmpegMediaEngine
import com.translatevideo.app.engine.fonts.FontManager
import com.translatevideo.app.engine.network.OpenAiClient
import com.translatevideo.app.engine.stt.VoskModelManager
import com.translatevideo.app.engine.translate.MlKitLanguageDetector
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext
    val gson = Gson()
    val database: AppDatabase = AppDatabase.build(appContext)
    val secretStore: SecretStore = KeystoreSecretStore(appContext)
    val settingsRepository = SettingsRepository(appContext, secretStore)
    val outputPublisher = OutputPublisher(appContext)
    val jobRepository = JobRepository(appContext, database.jobDao(), gson, outputPublisher)
    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .callTimeout(180, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()
    val openAiClient = OpenAiClient(okHttpClient, gson)
    val mediaEngine = FfmpegMediaEngine(appContext)
    val voskModelManager = VoskModelManager(appContext, okHttpClient)
    val fontManager = FontManager(appContext)
    val languageDetector = MlKitLanguageDetector()
    val pipeline = VideoPipeline(
        context = appContext,
        mediaEngine = mediaEngine,
        modelManager = voskModelManager,
        fontManager = fontManager,
        languageDetector = languageDetector,
        openAiClient = openAiClient,
        gson = gson,
    )
    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    init {
        val appStartedAt = System.currentTimeMillis()
        applicationScope.launch(Dispatchers.IO) {
            runCatching { jobRepository.recoverInterruptedJobs(appStartedAt) }
        }
    }
}
