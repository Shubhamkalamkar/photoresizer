package com.shubham.photoresizer.core.data.history

import com.shubham.photoresizer.core.common.dispatchers.AppDispatchers
import com.shubham.photoresizer.core.common.logging.AppLogger
import com.shubham.photoresizer.core.data.storage.AtomicFileWriter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File

interface HistoryRepository {
    val entries: StateFlow<List<HistoryEntry>>
    suspend fun load(): List<HistoryEntry>
    suspend fun record(entry: HistoryEntry)
    suspend fun clearAll()
}

/**
 * Atomic, corruption-tolerant metadata-only history repository.
 * Writes temp -> fsync -> backup (.bak) -> atomic rename guarded by a Mutex.
 */
class AtomicJsonHistoryRepository(
    filesDir: File,
    private val dispatchers: AppDispatchers,
    private val logger: AppLogger,
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
) : HistoryRepository {
    private val historyFile = File(filesDir, HISTORY_FILE_NAME)
    private val backupFile = File(filesDir, "$HISTORY_FILE_NAME.bak")
    private val mutex = Mutex()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val _entries = MutableStateFlow<List<HistoryEntry>>(emptyList())
    override val entries: StateFlow<List<HistoryEntry>> = _entries.asStateFlow()

    private var loaded = false

    override suspend fun load(): List<HistoryEntry> = withContext(dispatchers.io) {
        mutex.withLock {
            val parsed = readWithFallbackLocked()
            _entries.value = parsed
            loaded = true
            parsed
        }
    }

    override suspend fun record(entry: HistoryEntry) {
        withContext(dispatchers.io) {
            mutex.withLock {
                val current = if (loaded) _entries.value else readWithFallbackLocked()
                val updated = (listOf(entry) + current.filterNot { it.id == entry.id })
                    .sortedByDescending { it.createdAtEpochMs }
                    .take(maxEntries)
                persistLocked(updated)
                _entries.value = updated
                loaded = true
            }
        }
    }

    override suspend fun clearAll() {
        withContext(dispatchers.io) {
            mutex.withLock {
                persistLocked(emptyList())
                _entries.value = emptyList()
                loaded = true
            }
        }
    }

    private fun readWithFallbackLocked(): List<HistoryEntry> {
        if (historyFile.exists()) {
            tryParse(historyFile)?.let { return it }
            logger.warn(TAG, "Primary history file was corrupted; attempting backup recovery")
            quarantineCorruptFile(historyFile)
        }

        if (backupFile.exists()) {
            tryParse(backupFile)?.let { recovered ->
                runCatching { persistLocked(recovered) }
                logger.info(TAG, "Recovered history metadata from backup file")
                return recovered
            }
            logger.warn(TAG, "Backup history file was also corrupted; starting clean")
            quarantineCorruptFile(backupFile)
        }
        return emptyList()
    }

    private fun tryParse(file: File): List<HistoryEntry>? =
        runCatching {
            val content = file.readText(Charsets.UTF_8)
            val envelope = json.decodeFromString(HistoryEnvelope.serializer(), content)
            envelope.entries.take(maxEntries)
        }.getOrNull()

    private fun persistLocked(entries: List<HistoryEntry>) {
        val payload = json.encodeToString(
            HistoryEnvelope.serializer(),
            HistoryEnvelope(
                schemaVersion = HistoryEnvelope.CURRENT_SCHEMA_VERSION,
                entries = entries,
            ),
        )
        AtomicFileWriter.writeUtf8Atomically(historyFile, payload, keepBackup = true)
    }

    private fun quarantineCorruptFile(file: File) {
        val corruptTarget = File(file.parentFile, "${file.name}.corrupt")
        runCatching {
            if (corruptTarget.exists()) corruptTarget.delete()
            file.renameTo(corruptTarget)
        }
    }

    companion object {
        const val HISTORY_FILE_NAME = "history_metadata.json"
        const val DEFAULT_MAX_ENTRIES = 100
        private const val TAG = "HistoryRepository"
    }
}
