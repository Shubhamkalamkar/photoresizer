package com.shubham.photoresizer.core.data

import com.shubham.photoresizer.core.common.dispatchers.AppDispatchers
import com.shubham.photoresizer.core.common.logging.NoOpAppLogger
import com.shubham.photoresizer.core.common.model.OperationType
import com.shubham.photoresizer.core.common.model.ProcessingStatus
import com.shubham.photoresizer.core.data.history.AtomicJsonHistoryRepository
import com.shubham.photoresizer.core.data.history.HistoryEntry
import com.shubham.photoresizer.core.data.recovery.ActiveJobCheckpoint
import com.shubham.photoresizer.core.data.recovery.CrashRecoveryCoordinator
import com.shubham.photoresizer.core.data.recovery.FileActiveJobCheckpointStore
import com.shubham.photoresizer.core.data.storage.TempFileManager
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CoreDataTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun testDispatchers(dispatcher: CoroutineDispatcher): AppDispatchers =
        object : AppDispatchers {
            override val io: CoroutineDispatcher = dispatcher
            override val default: CoroutineDispatcher = dispatcher
            override val main: CoroutineDispatcher = dispatcher
        }

    @Test
    fun historyRepository_persistsAtomicallyAndCapsEntries() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val filesDir = tempFolder.newFolder("files_cap")
        val repo = AtomicJsonHistoryRepository(
            filesDir = filesDir,
            dispatchers = testDispatchers(dispatcher),
            logger = NoOpAppLogger,
            maxEntries = 3,
        )

        repeat(5) { idx ->
            repo.record(
                HistoryEntry(
                    id = "id_$idx",
                    operationTypeKey = OperationType.COMPRESS.storageKey,
                    statusKey = ProcessingStatus.COMPLETED.storageKey,
                    inputLabel = "img_$idx.jpg",
                    outputBytes = 40_000L + idx,
                    createdAtEpochMs = 1_000L + idx,
                ),
            )
        }

        val reloaded = AtomicJsonHistoryRepository(
            filesDir = filesDir,
            dispatchers = testDispatchers(dispatcher),
            logger = NoOpAppLogger,
            maxEntries = 3,
        ).load()

        assertEquals(listOf("id_4", "id_3", "id_2"), reloaded.map { it.id })
        assertTrue(File(filesDir, "${AtomicJsonHistoryRepository.HISTORY_FILE_NAME}.bak").exists())
    }

    @Test
    fun historyRepository_recoversFromBackupWhenPrimaryCorrupted() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val filesDir = tempFolder.newFolder("files_recover")
        val repo = AtomicJsonHistoryRepository(
            filesDir = filesDir,
            dispatchers = testDispatchers(dispatcher),
            logger = NoOpAppLogger,
        )

        repo.record(
            HistoryEntry(
                id = "first",
                operationTypeKey = OperationType.RESIZE.storageKey,
                statusKey = ProcessingStatus.COMPLETED.storageKey,
                inputLabel = "portrait.jpg",
                createdAtEpochMs = 100L,
            ),
        )
        // Second write creates a backup containing "first".
        repo.record(
            HistoryEntry(
                id = "second",
                operationTypeKey = OperationType.COMPRESS.storageKey,
                statusKey = ProcessingStatus.COMPLETED.storageKey,
                inputLabel = "signature.jpg",
                createdAtEpochMs = 200L,
            ),
        )

        // Corrupt primary file.
        File(filesDir, AtomicJsonHistoryRepository.HISTORY_FILE_NAME).writeText("{broken json")

        val recovered = AtomicJsonHistoryRepository(
            filesDir = filesDir,
            dispatchers = testDispatchers(dispatcher),
            logger = NoOpAppLogger,
        ).load()

        assertEquals(listOf("first"), recovered.map { it.id })
    }

    @Test
    fun historyRepository_toleratesUnknownOperationTypeAndStatus() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val filesDir = tempFolder.newFolder("files_unknown")
        val file = File(filesDir, AtomicJsonHistoryRepository.HISTORY_FILE_NAME)
        file.writeText(
            """
            {"schemaVersion":1,"entries":[{"id":"x","operationTypeKey":"FUTURE_OP","statusKey":"FUTURE_STATUS","inputLabel":"doc","createdAtEpochMs":500}]}
            """.trimIndent(),
        )

        val entries = AtomicJsonHistoryRepository(
            filesDir = filesDir,
            dispatchers = testDispatchers(dispatcher),
            logger = NoOpAppLogger,
        ).load()

        assertEquals(1, entries.size)
        assertEquals(OperationType.UNKNOWN, entries[0].operationType)
        assertEquals(ProcessingStatus.UNKNOWN, entries[0].status)
    }

    @Test
    fun crashRecovery_cleansOrphanTempDirRecordsInterruptedAndExposesNotice() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val dispatchers = testDispatchers(dispatcher)
        val filesDir = tempFolder.newFolder("files_crash")
        val cacheDir = tempFolder.newFolder("cache_crash")
        val now = 100_000_000L

        val tempManager = TempFileManager(cacheDir, dispatchers, NoOpAppLogger) { now }
        val checkpointStore = FileActiveJobCheckpointStore(filesDir, dispatchers, NoOpAppLogger)
        val historyRepo = AtomicJsonHistoryRepository(filesDir, dispatchers, NoOpAppLogger)

        val orphanDir = tempManager.createJobDir("job_42")
        File(orphanDir, "partial.jpg").writeBytes(byteArrayOf(1, 2, 3))
        checkpointStore.save(
            ActiveJobCheckpoint(
                jobId = "job_42",
                operationTypeKey = OperationType.COMPRESS.storageKey,
                startedAtEpochMs = now - 5_000L,
                tempDirName = "job_42",
                inputLabel = "camera.jpg",
            ),
        )

        val expiredShare = File(tempManager.sharedExportsRoot.apply { mkdirs() }, "old.jpg").apply {
            writeBytes(byteArrayOf(4, 5))
            setLastModified(now - TempFileManager.DEFAULT_SHARED_TTL_MS - 10_000L)
        }
        val freshShare = File(tempManager.sharedExportsRoot, "fresh.jpg").apply {
            writeBytes(byteArrayOf(6, 7))
            setLastModified(now - 60_000L)
        }

        val coordinator = CrashRecoveryCoordinator(checkpointStore, tempManager, historyRepo, NoOpAppLogger) { now }
        coordinator.runStartupRecovery()

        assertFalse(orphanDir.exists())
        assertFalse(expiredShare.exists())
        assertTrue(freshShare.exists())
        assertNull(checkpointStore.read())

        val history = historyRepo.load()
        assertEquals(1, history.size)
        assertEquals(ProcessingStatus.INTERRUPTED, history[0].status)
        assertEquals(OperationType.COMPRESS, history[0].operationType)

        assertNotNull(coordinator.interruptedNotice.value)
        coordinator.dismissNotice()
        assertNull(coordinator.interruptedNotice.value)
    }
}
