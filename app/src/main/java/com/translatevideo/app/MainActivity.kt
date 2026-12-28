package com.translatevideo.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.content.IntentCompat
import com.translatevideo.app.ui.AppRoot
import com.translatevideo.app.ui.theme.ViDubTheme
import kotlinx.coroutines.flow.MutableSharedFlow

class MainActivity : ComponentActivity() {
    private val shareRequests = MutableSharedFlow<Uri>(replay = 1, extraBufferCapacity = 1)
    private val openJobRequests = MutableSharedFlow<String>(replay = 1, extraBufferCapacity = 1)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)
        setContent {
            ViDubTheme {
                AppRoot(
                    shareRequests = shareRequests,
                    openJobRequests = openJobRequests,
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        val openJobId = intent.getStringExtra(EXTRA_OPEN_JOB_ID)
        if (!openJobId.isNullOrBlank()) {
            openJobRequests.tryEmit(openJobId)
            intent.removeExtra(EXTRA_OPEN_JOB_ID)
        }
        val uri: Uri? = when {
            intent.action == Intent.ACTION_SEND && intent.type?.startsWith("video/") == true ->
                IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            intent.action == Intent.ACTION_VIEW -> intent.data
            else -> null
        }
        if (uri != null) {
            shareRequests.tryEmit(uri)
            intent.removeExtra(Intent.EXTRA_STREAM)
            intent.data = null
        }
    }

    companion object {
        const val EXTRA_OPEN_JOB_ID = "open_job_id"
    }
}
