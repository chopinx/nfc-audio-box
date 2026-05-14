package com.qinbang.nfcaudiobox.data.db

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AudioFileDaoTest {

    private lateinit var db: AppDatabase
    private lateinit var dao: AudioFileDao

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.audioFileDao()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun insertThenObserve_returnsRow() = runBlocking {
        val file = newAudioFile(id = "a", name = "Twinkle", createdAt = 1L)
        dao.insert(file)

        val rows = dao.observeAll().first()

        assertEquals(listOf(file), rows)
    }

    @Test
    fun observeAll_ordersByCreatedAtDesc() = runBlocking {
        val older = newAudioFile(id = "a", name = "Older", createdAt = 1L)
        val newer = newAudioFile(id = "b", name = "Newer", createdAt = 2L)
        dao.insert(older)
        dao.insert(newer)

        val rows = dao.observeAll().first()

        assertEquals(listOf(newer, older), rows)
    }

    @Test
    fun delete_removesRow() = runBlocking {
        val file = newAudioFile(id = "a", name = "Twinkle", createdAt = 1L)
        dao.insert(file)

        dao.delete(file)

        assertNull(dao.findById("a"))
        assertEquals(emptyList<AudioFile>(), dao.observeAll().first())
    }

    @Test
    fun findById_returnsRow() = runBlocking {
        val file = newAudioFile(id = "a", name = "Twinkle", createdAt = 1L)
        dao.insert(file)

        assertEquals(file, dao.findById("a"))
    }

    private fun newAudioFile(id: String, name: String, createdAt: Long) = AudioFile(
        id = id,
        displayName = name,
        storageUri = "file:///tmp/$id.m4a",
        source = Source.IMPORTED,
        durationMs = 1_000L,
        createdAt = createdAt,
    )
}
