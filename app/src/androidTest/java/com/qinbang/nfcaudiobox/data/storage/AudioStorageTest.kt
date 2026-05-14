package com.qinbang.nfcaudiobox.data.storage

import android.content.Context
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.qinbang.nfcaudiobox.data.db.AudioFile
import com.qinbang.nfcaudiobox.data.db.AudioFileDao
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/**
 * Covers the rollback contract on [AudioStorage.import]: a DB-insert failure must not leave
 * the on-disk file behind. Source URI is `file://` rather than `content://` to keep the test
 * dependency-free (no FileProvider manifest plumbing).
 */
@RunWith(AndroidJUnit4::class)
class AudioStorageTest {

    private lateinit var context: Context
    private lateinit var audioDir: File
    private lateinit var sourceFile: File

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        audioDir = File(context.filesDir, "audio")
        audioDir.deleteRecursively()
        sourceFile = File(context.cacheDir, "src-${UUID.randomUUID()}.bin").apply {
            writeBytes(ByteArray(64) { it.toByte() })
        }
    }

    @After
    fun tearDown() {
        audioDir.deleteRecursively()
        sourceFile.delete()
    }

    @Test
    fun import_rollsBackFile_whenDaoInsertThrows() = runBlocking {
        val storage = AudioStorage(context, ThrowingAudioFileDao())

        try {
            storage.import(Uri.fromFile(sourceFile))
            fail("expected import to rethrow")
        } catch (expected: IllegalStateException) {
            // expected: rethrown by the catch in import()
        }

        val leftoverFiles = audioDir.listFiles().orEmpty()
        assertTrue(
            "audio dir should be empty after rollback but contained: " +
                leftoverFiles.joinToString { it.name },
            leftoverFiles.isEmpty(),
        )
    }

    @Test
    fun import_writesFileAndReturnsEntity_onSuccess() = runBlocking {
        val recording = RecordingAudioFileDao()
        val storage = AudioStorage(context, recording)

        val entity = storage.import(Uri.fromFile(sourceFile))

        assertNotNull(recording.lastInserted)
        assertEquals(entity, recording.lastInserted)
        val written = File(Uri.parse(entity.storageUri).path!!)
        assertTrue("imported file should exist on disk", written.exists())
        assertEquals(64, written.length())
    }

    private class ThrowingAudioFileDao : AudioFileDao {
        override fun observeAll(): Flow<List<AudioFile>> = flowOf(emptyList())
        override fun observeById(id: String): Flow<AudioFile?> = flowOf(null)
        override suspend fun findById(id: String): AudioFile? = null
        override suspend fun insert(audioFile: AudioFile) {
            throw IllegalStateException("simulated DB failure")
        }
        override suspend fun update(audioFile: AudioFile) = Unit
        override suspend fun delete(audioFile: AudioFile) = Unit
    }

    private class RecordingAudioFileDao : AudioFileDao {
        var lastInserted: AudioFile? = null
        override fun observeAll(): Flow<List<AudioFile>> = flowOf(emptyList())
        override fun observeById(id: String): Flow<AudioFile?> = flowOf(null)
        override suspend fun findById(id: String): AudioFile? = null
        override suspend fun insert(audioFile: AudioFile) { lastInserted = audioFile }
        override suspend fun update(audioFile: AudioFile) = Unit
        override suspend fun delete(audioFile: AudioFile) = Unit
    }
}
