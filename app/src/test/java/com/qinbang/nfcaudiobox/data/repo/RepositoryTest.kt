package com.qinbang.nfcaudiobox.data.repo

import com.qinbang.nfcaudiobox.data.db.AudioFile
import com.qinbang.nfcaudiobox.data.db.AudioFileDao
import com.qinbang.nfcaudiobox.data.db.MappingDao
import com.qinbang.nfcaudiobox.data.db.Source
import com.qinbang.nfcaudiobox.data.db.TagMapping
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RepositoryTest {

    private val audioFileDao = mockk<AudioFileDao>(relaxed = true)
    private val mappingDao = mockk<MappingDao>(relaxed = true)
    private val repository = Repository(audioFileDao, mappingDao)

    @Test
    fun `observeAudioFiles delegates to dao`() = runTest {
        val file = audioFile("a")
        every { audioFileDao.observeAll() } returns flowOf(listOf(file))

        val result = repository.observeAudioFiles().first()

        assertEquals(listOf(file), result)
    }

    @Test
    fun `findMappingForUid delegates to dao with same uid`() = runTest {
        val mapping = mapping(uid = "04a1b2c3", audioId = "a")
        every { mappingDao.findMappingForUid("04a1b2c3") } returns flowOf(mapping)

        val result = repository.findMappingForUid("04a1b2c3").first()

        assertEquals(mapping, result)
    }

    @Test
    fun `findMappingForUid returns null when dao has no row`() = runTest {
        every { mappingDao.findMappingForUid("deadbeef") } returns flowOf(null)

        val result = repository.findMappingForUid("deadbeef").first()

        assertNull(result)
    }

    @Test
    fun `upsertMapping forwards to dao`() = runTest {
        val mapping = mapping(uid = "04a1b2c3", audioId = "a")
        coEvery { mappingDao.upsert(mapping) } returns Unit

        repository.upsertMapping(mapping)

        coVerify(exactly = 1) { mappingDao.upsert(mapping) }
    }

    @Test
    fun `deleteMappingByUid forwards to dao`() = runTest {
        coEvery { mappingDao.deleteByUid("04a1b2c3") } returns Unit

        repository.deleteMappingByUid("04a1b2c3")

        coVerify(exactly = 1) { mappingDao.deleteByUid("04a1b2c3") }
    }

    @Test
    fun `findAudioFile returns dao result`() = runTest {
        val file = audioFile("a")
        coEvery { audioFileDao.findById("a") } returns file

        assertEquals(file, repository.findAudioFile("a"))
    }

    private fun audioFile(id: String) = AudioFile(
        id = id,
        displayName = "track-$id",
        storageUri = "file:///tmp/$id.m4a",
        source = Source.IMPORTED,
        durationMs = 1_000L,
        createdAt = 0L,
    )

    private fun mapping(uid: String, audioId: String) = TagMapping(
        tagUid = uid,
        audioFileId = audioId,
        label = null,
        pairedAt = 0L,
    )
}
