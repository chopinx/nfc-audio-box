package com.qinbang.nfcaudiobox.data.db

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [AudioFile::class, TagMapping::class],
    version = 1,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun audioFileDao(): AudioFileDao
    abstract fun mappingDao(): MappingDao
}
