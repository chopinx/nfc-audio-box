package com.qinbang.nfcaudiobox.data.storage

import android.content.ContentResolver
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.net.toFile
import androidx.core.net.toUri
import com.qinbang.nfcaudiobox.data.db.AudioFile
import com.qinbang.nfcaudiobox.data.db.AudioFileDao
import com.qinbang.nfcaudiobox.data.db.Source
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Owns the bytes-on-disk side of [AudioFile] rows. Always pair an `audio_files` row with the
 * file under [audioDir] — bypassing this class will leak files or orphan rows.
 *
 * Files live in `filesDir/audio/<uuid>.<ext>` so they are excluded from Google Auto Backup
 * (see `res/xml/backup_rules.xml`) and survive across app updates.
 */
@Singleton
class AudioStorage @Inject constructor(
    @ApplicationContext private val context: Context,
    private val audioFileDao: AudioFileDao,
) {

    private val audioDir: File by lazy {
        File(context.filesDir, AUDIO_SUBDIR).apply { mkdirs() }
    }

    /**
     * Copy a SAF content URI into app-private storage and persist a row. If anything past
     * the file-creation point throws (partial copy, probe failure, DB insert failure), the
     * on-disk file is removed so a failed import never leaves an orphan.
     */
    suspend fun import(contentUri: Uri): AudioFile = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val displayName = queryDisplayName(resolver, contentUri) ?: "Untitled"
        val extension = resolveExtension(resolver, contentUri, displayName)
        val id = UUID.randomUUID().toString()
        val target = File(audioDir, "$id.$extension")

        try {
            resolver.openInputStream(contentUri)?.use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            } ?: throw IllegalStateException("Could not open input stream for $contentUri")

            val durationMs = probeDurationMs(target)
            val entity = AudioFile(
                id = id,
                displayName = displayName,
                storageUri = target.toUri().toString(),
                source = Source.IMPORTED,
                durationMs = durationMs,
                createdAt = System.currentTimeMillis(),
            )
            audioFileDao.insert(entity)
            entity
        } catch (t: Throwable) {
            target.delete()
            throw t
        }
    }

    /** Delete the on-disk bytes and the DB row (which cascades any tag mappings). */
    suspend fun delete(audioFile: AudioFile) = withContext(Dispatchers.IO) {
        audioFile.storageUri.toUri().toFile().delete()
        audioFileDao.delete(audioFile)
    }

    private fun queryDisplayName(resolver: ContentResolver, uri: Uri): String? =
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }

    private fun resolveExtension(
        resolver: ContentResolver,
        uri: Uri,
        displayName: String,
    ): String {
        displayName.substringAfterLast('.', "").takeIf { it.isNotBlank() }?.let { return it }
        val mime = resolver.getType(uri)
        return MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: DEFAULT_EXTENSION
    }

    // Returns 0L for both "could not probe" and "0-length file"; UI treats both as unknown duration.
    private fun probeDurationMs(file: File): Long = MediaMetadataRetriever().use { mmr ->
        runCatching {
            mmr.setDataSource(file.absolutePath)
            mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        }.getOrElse { 0L }
    }

    // Custom inline use(): MediaMetadataRetriever only became AutoCloseable in API 29, but min SDK is 26.
    private inline fun <T> MediaMetadataRetriever.use(block: (MediaMetadataRetriever) -> T): T =
        try { block(this) } finally { release() }

    companion object {
        private const val AUDIO_SUBDIR = "audio"
        private const val DEFAULT_EXTENSION = "m4a"
    }
}
