package com.qinbang.nfcaudiobox.data.db

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MappingDaoTest {

    private lateinit var db: AppDatabase
    private lateinit var audioFileDao: AudioFileDao
    private lateinit var mappingDao: MappingDao

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        audioFileDao = db.audioFileDao()
        mappingDao = db.mappingDao()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun upsert_thenFindByUid_returnsMapping() = runBlocking {
        audioFileDao.insert(audio("a"))
        val mapping = mapping(uid = "04a1b2c3", audioId = "a")

        mappingDao.upsert(mapping)

        assertEquals(mapping, mappingDao.findMappingForUid("04a1b2c3").first())
    }

    @Test
    fun findMappingForUid_returnsNullWhenAbsent() = runBlocking {
        assertNull(mappingDao.findMappingForUid("deadbeef").first())
    }

    @Test
    fun upsert_replacesExistingMappingForSameUid() = runBlocking {
        audioFileDao.insert(audio("a"))
        audioFileDao.insert(audio("b"))
        mappingDao.upsert(mapping(uid = "04a1b2c3", audioId = "a"))

        mappingDao.upsert(mapping(uid = "04a1b2c3", audioId = "b", label = "new"))

        val current = mappingDao.findMappingForUid("04a1b2c3").first()
        assertNotNull(current)
        assertEquals("b", current!!.audioFileId)
        assertEquals("new", current.label)
    }

    @Test
    fun delete_removesMapping() = runBlocking {
        audioFileDao.insert(audio("a"))
        val mapping = mapping(uid = "04a1b2c3", audioId = "a")
        mappingDao.upsert(mapping)

        mappingDao.delete(mapping)

        assertNull(mappingDao.findMappingForUid("04a1b2c3").first())
    }

    @Test
    fun deleteByUid_removesMapping() = runBlocking {
        audioFileDao.insert(audio("a"))
        mappingDao.upsert(mapping(uid = "04a1b2c3", audioId = "a"))

        mappingDao.deleteByUid("04a1b2c3")

        assertNull(mappingDao.findMappingForUid("04a1b2c3").first())
    }

    @Test
    fun deletingAudioFile_cascadesToMappings() = runBlocking {
        val file = audio("a")
        audioFileDao.insert(file)
        mappingDao.upsert(mapping(uid = "04a1b2c3", audioId = "a"))
        mappingDao.upsert(mapping(uid = "04deadbe", audioId = "a"))
        assertEquals(2, mappingDao.observeAll().first().size)

        audioFileDao.delete(file)

        assertEquals(emptyList<TagMapping>(), mappingDao.observeAll().first())
    }

    @Test
    fun observeMappingsForAudio_filtersByAudioFileId() = runBlocking {
        audioFileDao.insert(audio("a"))
        audioFileDao.insert(audio("b"))
        mappingDao.upsert(mapping(uid = "0001", audioId = "a"))
        mappingDao.upsert(mapping(uid = "0002", audioId = "a"))
        mappingDao.upsert(mapping(uid = "0003", audioId = "b"))

        val rowsForA = mappingDao.observeMappingsForAudio("a").first()

        assertEquals(2, rowsForA.size)
        assertEquals(setOf("0001", "0002"), rowsForA.map { it.tagUid }.toSet())
    }

    private fun audio(id: String) = AudioFile(
        id = id,
        displayName = "track-$id",
        storageUri = "file:///tmp/$id.m4a",
        source = Source.IMPORTED,
        durationMs = 1_000L,
        createdAt = 0L,
    )

    private fun mapping(uid: String, audioId: String, label: String? = null) = TagMapping(
        tagUid = uid,
        audioFileId = audioId,
        label = label,
        pairedAt = 0L,
    )
}
