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

    /**
     * Inserts a new [AudioFile]. Uses [OnConflictStrategy.ABORT] (Room's default): a UUID
     * collision throws instead of replacing, because `tag_mappings` `ON DELETE CASCADE` would
     * silently destroy every mapping pointing at the existing row before re-inserting. Use
     * [update] for legitimate mutations.
     */
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(audioFile: AudioFile)

    @Update
    suspend fun update(audioFile: AudioFile)

    @Delete
    suspend fun delete(audioFile: AudioFile)
}
