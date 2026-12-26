package com.shubham.photoresizer.core.data.recovery

import com.shubham.photoresizer.core.common.dispatchers.AppDispatchers
import com.shubham.photoresizer.core.common.logging.AppLogger
import com.shubham.photoresizer.core.common.model.OperationType
import com.shubham.photoresizer.core.common.model.ProcessingStatus
import com.shubham.photoresizer.core.data.history.HistoryEntry
import com.shubham.photoresizer.core.data.history.HistoryRepository
import com.shubham.photoresizer.core.data.storage.AtomicFileWriter
import com.shubham.photoresizer.core.data.storage.TempFileManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class ActiveJobCheckpoint(
    val jobId: String,
    val operationTypeKey: String,
    val startedAtEpochMs: Long,
    val tempDirName: String,
    val inputLabel: String,
) {
    val operationType: OperationType
        get() = OperationType.fromStorageKey(operationTypeKey)
}

interface ActiveJobCheckpointStore {
    suspend fun save(checkpoint: ActiveJobCheckpoint)
    suspend fun read(): ActiveJobCheckpoint?
    suspend fun clear()
}

class FileActiveJobCheckpointStore(
    filesDir: File,
    private val dispatchers: AppDispatchers,
    private val logger: AppLogger,
) : ActiveJobCheckpointStore {
    private val checkpointFile = File(filesDir, CHECKPOINT_FILE_NAME)
    private val mutex = Mutex()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    override suspend fun save(checkpoint: ActiveJobCheckpoint) {
        withContext(dispatchers.io) {
            mutex.withLock {
                val payload = json.encodeToString(ActiveJobCheckpoint.serializer(), checkpoint)
                AtomicFileWriter.writeUtf8Atomically(checkpointFile, payload, keepBackup = false)
            }
        }
    }

    override suspend fun read(): ActiveJobCheckpoint? = withContext(dispatchers.io) {
        mutex.withLock {
            if (!checkpointFile.exists()) return@withLock null
            runCatching {
                val raw = checkpointFile.readText(Charsets.UTF_8)
                json.decodeFromString(ActiveJobCheckpoint.serializer(), raw)
            }.onFailure {
                logger.warn(TAG, "Active job checkpoint was corrupted; clearing")
                checkpointFile.delete()
            }.getOrNull()
        }
    }

    override suspend fun clear() {
        withContext(dispatchers.io) {
            mutex.withLock {
                if (checkpointFile.exists()) {
                    checkpointFile.delete()
                }
            }
        }
    }

    companion object {
        const val CHECKPOINT_FILE_NAME = "active_job.json"
        private const val TAG = "CheckpointStore"
    }
}

data class InterruptedJobNotice(
    val jobId: String,
    val operationType: OperationType,
    val startedAtEpochMs: Long,
)

/**
 * Runs off the main thread on startup to recover cleanly from prior process kills or OOM crashes:
 * 1) Checks for an orphaned active-job checkpoint.
 * 2) Sweeps orphaned temp directories and expired share exports.
 * 3) Logs an INTERRUPTED metadata entry in history (never a fake success).
 * 4) Surfaces a non-blocking banner notice until dismissed.
 */
class CrashRecoveryCoordinator(
    private val checkpointStore: ActiveJobCheckpointStore,
    private val tempFileManager: TempFileManager,
    private val historyRepository: HistoryRepository,
    private val logger: AppLogger,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    private val _interruptedNotice = MutableStateFlow<InterruptedJobNotice?>(null)
    val interruptedNotice: StateFlow<InterruptedJobNotice?> = _interruptedNotice.asStateFlow()

    suspend fun runStartupRecovery() {
        val orphaned = checkpointStore.read()
        if (orphaned != null) {
            logger.info(TAG, "Recovered orphaned processing checkpoint")
            tempFileManager.deleteJobDir(orphaned.tempDirName)
            runCatching {
                historyRepository.record(
                    HistoryEntry(
                        id = "interrupted_${orphaned.jobId}",
                        operationTypeKey = orphaned.operationTypeKey,
                        statusKey = ProcessingStatus.INTERRUPTED.storageKey,
                        inputLabel = orphaned.inputLabel,
                        createdAtEpochMs = clockMs(),
                    ),
                )
            }
            checkpointStore.clear()
            _interruptedNotice.value = InterruptedJobNotice(
                jobId = orphaned.jobId,
                operationType = orphaned.operationType,
                startedAtEpochMs = orphaned.startedAtEpochMs,
            )
        } else {
            runCatching { historyRepository.load() }
        }
        tempFileManager.cleanupStale(activeTempDirName = null)
    }

    fun dismissNotice() {
        _interruptedNotice.value = null
    }

    private companion object {
        const val TAG = "CrashRecovery"
    }
}
