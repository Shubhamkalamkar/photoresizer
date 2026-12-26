package com.shubham.photoresizer.di

import com.shubham.photoresizer.BuildConfig
import com.shubham.photoresizer.core.common.ads.AdsController
import com.shubham.photoresizer.core.common.ads.NoOpAdsController
import com.shubham.photoresizer.core.common.dispatchers.AppDispatchers
import com.shubham.photoresizer.core.common.dispatchers.DefaultAppDispatchers
import com.shubham.photoresizer.core.common.logging.AppLogger
import com.shubham.photoresizer.core.common.model.OperationRegistry
import com.shubham.photoresizer.core.common.model.OutputVerifier
import com.shubham.photoresizer.core.data.history.AtomicJsonHistoryRepository
import com.shubham.photoresizer.core.data.history.HistoryRepository
import com.shubham.photoresizer.core.data.logging.AndroidAppLogger
import com.shubham.photoresizer.core.data.preferences.DataStorePreferencesRepository
import com.shubham.photoresizer.core.data.preferences.PreferencesRepository
import com.shubham.photoresizer.core.data.presets.AssetPresetRepository
import com.shubham.photoresizer.core.data.presets.PresetRepository
import com.shubham.photoresizer.core.data.recovery.ActiveJobCheckpointStore
import com.shubham.photoresizer.core.data.recovery.CrashRecoveryCoordinator
import com.shubham.photoresizer.core.data.recovery.FileActiveJobCheckpointStore
import com.shubham.photoresizer.core.data.storage.TempFileManager
import com.shubham.photoresizer.core.image.compress.ImageCompressionEngine
import com.shubham.photoresizer.core.image.convert.ImageConvertEngine
import com.shubham.photoresizer.core.image.edit.ImageEditEngine
import com.shubham.photoresizer.core.image.resize.ImageResizeEngine
import com.shubham.photoresizer.core.media.decode.AndroidMemoryBudgetProvider
import com.shubham.photoresizer.core.media.decode.MemoryBudgetProvider
import com.shubham.photoresizer.core.media.decode.SafeBitmapDecoder
import com.shubham.photoresizer.core.media.metadata.AndroidMediaMetadataReader
import com.shubham.photoresizer.core.media.metadata.MediaMetadataReader
import com.shubham.photoresizer.core.media.model.ImageOutputSpec
import com.shubham.photoresizer.core.media.storage.MediaOutputWriter
import com.shubham.photoresizer.core.media.storage.StatFsStorageSpaceChecker
import com.shubham.photoresizer.core.media.storage.StorageSpaceChecker
import com.shubham.photoresizer.core.media.verify.AndroidImageOutputVerifier
import com.shubham.photoresizer.feature.home.HomeViewModel
import com.shubham.photoresizer.feature.resize.ResizeViewModel
import com.shubham.photoresizer.feature.compress.CompressViewModel
import com.shubham.photoresizer.feature.convert.ConvertViewModel
import com.shubham.photoresizer.feature.edit.EditViewModel
import com.shubham.photoresizer.feature.history.HistoryViewModel
import com.shubham.photoresizer.feature.presets.PresetsViewModel
import com.shubham.photoresizer.feature.settings.SettingsViewModel
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val appModule = module {
    single<AppDispatchers> { DefaultAppDispatchers() }
    single<AppLogger> { AndroidAppLogger(enableDebugLogs = BuildConfig.DEBUG) }
    single<AdsController> { NoOpAdsController }
    single { OperationRegistry() }

    single<PreferencesRepository> { DataStorePreferencesRepository(androidContext()) }
    single<PresetRepository> {
        AssetPresetRepository(
            context = androidContext(),
            dispatchers = get(),
            logger = get(),
        )
    }
    single {
        TempFileManager(
            cacheRootDir = androidContext().cacheDir,
            dispatchers = get(),
            logger = get(),
        )
    }
    single<ActiveJobCheckpointStore> {
        FileActiveJobCheckpointStore(
            filesDir = androidContext().filesDir,
            dispatchers = get(),
            logger = get(),
        )
    }
    single<HistoryRepository> {
        AtomicJsonHistoryRepository(
            filesDir = androidContext().filesDir,
            dispatchers = get(),
            logger = get(),
        )
    }
    single {
        CrashRecoveryCoordinator(
            checkpointStore = get(),
            tempFileManager = get(),
            historyRepository = get(),
            logger = get(),
        )
    }

    single<MemoryBudgetProvider> { AndroidMemoryBudgetProvider(androidContext()) }
    single<StorageSpaceChecker> { StatFsStorageSpaceChecker() }
    single<OutputVerifier<ImageOutputSpec>> { AndroidImageOutputVerifier(dispatchers = get()) }
    single<MediaMetadataReader> {
        AndroidMediaMetadataReader(
            context = androidContext(),
            dispatchers = get(),
            logger = get(),
        )
    }
    single {
        SafeBitmapDecoder(
            context = androidContext(),
            memoryBudgetProvider = get(),
            dispatchers = get(),
            logger = get(),
        )
    }
    single {
        MediaOutputWriter(
            context = androidContext(),
            tempFileManager = get(),
            outputVerifier = get(),
            storageSpaceChecker = get(),
            dispatchers = get(),
            logger = get(),
        )
    }

    single {
        ImageResizeEngine(
            safeBitmapDecoder = get(),
            tempFileManager = get(),
            checkpointStore = get(),
            storageSpaceChecker = get(),
            outputVerifier = get(),
            dispatchers = get(),
            logger = get(),
        )
    }

    single {
        ImageCompressionEngine(
            safeBitmapDecoder = get(),
            tempFileManager = get(),
            checkpointStore = get(),
            storageSpaceChecker = get(),
            outputVerifier = get(),
            dispatchers = get(),
            logger = get(),
        )
    }

    single {
        ImageConvertEngine(
            safeBitmapDecoder = get(),
            tempFileManager = get(),
            checkpointStore = get(),
            storageSpaceChecker = get(),
            outputVerifier = get(),
            dispatchers = get(),
            logger = get(),
        )
    }

    single {
        ImageEditEngine(
            safeBitmapDecoder = get(),
            tempFileManager = get(),
            checkpointStore = get(),
            storageSpaceChecker = get(),
            outputVerifier = get(),
            dispatchers = get(),
            logger = get(),
        )
    }

    viewModel {
        HomeViewModel(
            operationRegistry = get(),
            historyRepository = get(),
            preferencesRepository = get(),
            crashRecoveryCoordinator = get(),
            adsController = get(),
        )
    }

    viewModel {
        ResizeViewModel(
            savedStateHandle = get(),
            metadataReader = get(),
            resizeEngine = get(),
            mediaOutputWriter = get(),
            historyRepository = get(),
            preferencesRepository = get(),
        )
    }

    viewModel {
        CompressViewModel(
            savedStateHandle = get(),
            metadataReader = get(),
            compressionEngine = get(),
            resizeEngine = get(),
            mediaOutputWriter = get(),
            historyRepository = get(),
            preferencesRepository = get(),
        )
    }

    viewModel {
        ConvertViewModel(
            savedStateHandle = get(),
            metadataReader = get(),
            convertEngine = get(),
            resizeEngine = get(),
            mediaOutputWriter = get(),
            historyRepository = get(),
            preferencesRepository = get(),
        )
    }

    viewModel {
        EditViewModel(
            metadataReader = get(),
            editEngine = get(),
            resizeEngine = get(),
            mediaOutputWriter = get(),
            historyRepository = get(),
            preferencesRepository = get(),
        )
    }

    viewModel {
        PresetsViewModel(
            presetRepository = get(),
            preferencesRepository = get(),
            metadataReader = get(),
        )
    }

    viewModel {
        HistoryViewModel(
            historyRepository = get(),
            preferencesRepository = get(),
        )
    }

    viewModel {
        SettingsViewModel(
            preferencesRepository = get(),
        )
    }
}
