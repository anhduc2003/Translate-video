package com.translatevideo.app.engine.fonts

import android.content.Context
import java.io.File

class FontManager(private val context: Context) {
    fun ensureFonts(): File {
        val dir = File(context.filesDir, "fonts")
        dir.mkdirs()
        for (name in FONT_ASSETS) {
            val target = File(dir, name)
            if (!target.exists() || target.length() <= 0L) {
                context.assets.open("fonts/$name").use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                }
            }
        }
        return dir
    }

    companion object {
        private val FONT_ASSETS = listOf("BeVietnamPro-Regular.ttf", "BeVietnamPro-Bold.ttf")
    }
}
