package com.qinbang.nfcaudiobox.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "audio_files")
data class AudioFile(
    @PrimaryKey val id: String,
    val displayName: String,
    val storageUri: String,
    val source: Source,
    val durationMs: Long,
    val createdAt: Long,
)
