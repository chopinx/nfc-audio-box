package com.qinbang.nfcaudiobox.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface MappingDao {

    @Query("SELECT * FROM tag_mappings ORDER BY pairedAt DESC")
    fun observeAll(): Flow<List<TagMapping>>

    @Query("SELECT * FROM tag_mappings WHERE tagUid = :uid LIMIT 1")
    fun findMappingForUid(uid: String): Flow<TagMapping?>

    @Query("SELECT * FROM tag_mappings WHERE audioFileId = :audioFileId")
    fun observeMappingsForAudio(audioFileId: String): Flow<List<TagMapping>>

    /** Upsert by tagUid: re-pairing a tag replaces the previous mapping. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(mapping: TagMapping)

    @Delete
    suspend fun delete(mapping: TagMapping)

    @Query("DELETE FROM tag_mappings WHERE tagUid = :uid")
    suspend fun deleteByUid(uid: String)
}
