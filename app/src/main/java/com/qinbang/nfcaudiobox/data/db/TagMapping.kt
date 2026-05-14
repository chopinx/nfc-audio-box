package com.qinbang.nfcaudiobox.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "tag_mappings",
    foreignKeys = [
        ForeignKey(
            entity = AudioFile::class,
            parentColumns = ["id"],
            childColumns = ["audioFileId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("audioFileId")],
)
data class TagMapping(
    @PrimaryKey val tagUid: String,
    val audioFileId: String,
    val label: String?,
    val pairedAt: Long,
)
