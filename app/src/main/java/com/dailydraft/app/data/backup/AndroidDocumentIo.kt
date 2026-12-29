package com.dailydraft.app.data.backup

import android.content.Context
import android.net.Uri
import com.dailydraft.app.di.IoDispatcher
import com.dailydraft.app.domain.backup.BackupDocumentIo
import com.dailydraft.app.domain.review.DegradedEventLogger
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AndroidDocumentIo
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val degradedEventLogger: DegradedEventLogger,
        @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    ) : BackupDocumentIo {
        // Intentional DocumentProvider fault-isolation boundary: CancellationException is rethrown and
        // fatal Errors propagate, while unexpected provider failures log a non-secret DEGRADED event.
        @Suppress("TooGenericExceptionCaught")
        override suspend fun writeText(
            uriString: String,
            content: String,
        ): Result<Unit> =
            withContext(ioDispatcher) {
                try {
                    val uri = Uri.parse(uriString)
                    val outputStream =
                        context.contentResolver.openOutputStream(uri, "wt")
                            ?: context.contentResolver.openOutputStream(uri)
                            ?: throw IOException("Could not open destination file for writing.")
                    outputStream.use { stream ->
                        stream.write(content.toByteArray(Charsets.UTF_8))
                        stream.flush()
                    }
                    Result.success(Unit)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    degradedEventLogger.warn(
                        LOG_TAG,
                        "status=\"DEGRADED\" event=\"document_write_failed\" cause=\"${e::class.simpleName}\"",
                    )
                    Result.failure(IOException("Could not write file. Please check storage access and try again.", e))
                }
            }

        // Intentional DocumentProvider fault-isolation boundary: CancellationException is rethrown and
        // fatal Errors propagate, while unexpected provider failures log a non-secret DEGRADED event.
        @Suppress("TooGenericExceptionCaught")
        override suspend fun readText(uriString: String): Result<String> =
            withContext(ioDispatcher) {
                try {
                    val uri = Uri.parse(uriString)
                    val inputStream =
                        context.contentResolver.openInputStream(uri)
                            ?: throw IOException("Could not open selected backup file.")
                    val bytes =
                        inputStream.use { stream ->
                            val buffer = ByteArray(BUFFER_SIZE_BYTES)
                            val out = ByteArrayOutputStream()
                            var total = 0
                            while (true) {
                                val read = stream.read(buffer)
                                if (read == -1) break
                                total += read
                                require(total <= MAX_BACKUP_BYTES) {
                                    "Backup file exceeds the 25 MB safety limit."
                                }
                                out.write(buffer, 0, read)
                            }
                            out.toByteArray()
                        }
                    if (bytes.isEmpty()) {
                        return@withContext Result.failure(IllegalArgumentException("Selected backup file is empty."))
                    }
                    val decoded =
                        Charsets.UTF_8
                            .newDecoder()
                            .onMalformedInput(CodingErrorAction.REPORT)
                            .onUnmappableCharacter(CodingErrorAction.REPORT)
                            .decode(ByteBuffer.wrap(bytes))
                            .toString()
                    Result.success(decoded)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: IllegalArgumentException) {
                    degradedEventLogger.warn(
                        LOG_TAG,
                        "status=\"DEGRADED\" event=\"document_read_rejected\" cause=\"${e::class.simpleName}\"",
                    )
                    Result.failure(e)
                } catch (e: CharacterCodingException) {
                    degradedEventLogger.warn(
                        LOG_TAG,
                        "status=\"DEGRADED\" event=\"document_read_invalid_utf8\"",
                    )
                    Result.failure(IllegalArgumentException("Backup file is not valid UTF-8 text.", e))
                } catch (e: Exception) {
                    degradedEventLogger.warn(
                        LOG_TAG,
                        "status=\"DEGRADED\" event=\"document_read_failed\" cause=\"${e::class.simpleName}\"",
                    )
                    Result.failure(
                        IOException("Could not read backup file. Please check file access and try again.", e),
                    )
                }
            }

        companion object {
            private const val LOG_TAG = "AndroidDocumentIo"
            private const val BUFFER_SIZE_BYTES = 8 * 1024
            const val MAX_BACKUP_BYTES: Int = 25 * 1024 * 1024
        }
    }
