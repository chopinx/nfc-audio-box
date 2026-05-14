package com.qinbang.nfcaudiobox.data.repo

import com.qinbang.nfcaudiobox.data.db.AudioFile
import com.qinbang.nfcaudiobox.data.db.AudioFileDao
import com.qinbang.nfcaudiobox.data.db.MappingDao
import com.qinbang.nfcaudiobox.data.db.TagMapping
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Single public surface over the Room DAOs. The UI never touches DAOs directly.
 *
 * Audio file lifecycle (insert/delete) is owned by [com.qinbang.nfcaudiobox.data.storage.AudioStorage]
 * because deleting an [AudioFile] without also deleting its on-disk bytes leaves orphans.
 */
@Singleton
class Repository @Inject constructor(
    private val audioFileDao: AudioFileDao,
    private val mappingDao: MappingDao,
) {

    fun observeAudioFiles(): Flow<List<AudioFile>> = audioFileDao.observeAll()

    fun observeAudioFile(id: String): Flow<AudioFile?> = audioFileDao.observeById(id)

    suspend fun findAudioFile(id: String): AudioFile? = audioFileDao.findById(id)

    fun observeMappings(): Flow<List<TagMapping>> = mappingDao.observeAll()

    fun findMappingForUid(uid: String): Flow<TagMapping?> = mappingDao.findMappingForUid(uid)

    fun observeMappingsForAudio(audioFileId: String): Flow<List<TagMapping>> =
        mappingDao.observeMappingsForAudio(audioFileId)

    suspend fun upsertMapping(mapping: TagMapping) = mappingDao.upsert(mapping)

    suspend fun deleteMapping(mapping: TagMapping) = mappingDao.delete(mapping)

    suspend fun deleteMappingByUid(uid: String) = mappingDao.deleteByUid(uid)
}
