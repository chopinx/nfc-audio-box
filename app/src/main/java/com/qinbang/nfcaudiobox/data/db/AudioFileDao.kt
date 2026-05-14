package com.qinbang.nfcaudiobox.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface AudioFileDao {

    @Query("SELECT * FROM audio_files ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<AudioFile>>

    @Query("SELECT * FROM audio_files WHERE id = :id")
    fun observeById(id: String): Flow<AudioFile?>

    @Query("SELECT * FROM audio_files WHERE id = :id")
    suspend fun findById(id: String): AudioFile?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(audioFile: AudioFile)

    @Update
    suspend fun update(audioFile: AudioFile)

    @Delete
    suspend fun delete(audioFile: AudioFile)
}
