package com.translatevideo.app.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "jobs")
data class JobEntity(
    @PrimaryKey val id: String,
    val title: String,
    val sourceUri: String,
    val localInputPath: String?,
    val outputPath: String?,
    val outputUri: String?,
    val status: String,
    val stage: String,
    val progress: Float,
    val statusMessage: String?,
    val errorMessage: String?,
    val durationMs: Long,
    val sourceLanguage: String?,
    val subtitleSource: String?,
    val cueCount: Int,
    val translatedCueCount: Int,
    val voiceName: String?,
    val cuesJson: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val completedAt: Long?,
    val fileSizeBytes: Long?,
)
