package com.shubham.photoresizer.core.data.presets

import android.content.Context
import com.shubham.photoresizer.core.common.dispatchers.AppDispatchers
import com.shubham.photoresizer.core.common.logging.AppLogger
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

interface PresetRepository {
    suspend fun loadPresets(): List<PresetItem>
    suspend fun loadCatalogMeta(): PresetCatalogEnvelope?
}

class AssetPresetRepository(
    context: Context,
    private val dispatchers: AppDispatchers,
    private val logger: AppLogger,
) : PresetRepository {
    private val assets = context.applicationContext.assets
    private val json = Json { ignoreUnknownKeys = true }

    @Volatile
    private var cached: PresetCatalogEnvelope? = null

    override suspend fun loadCatalogMeta(): PresetCatalogEnvelope? = withContext(dispatchers.io) {
        cached?.let { return@withContext it }
        runCatching {
            val raw = assets.open(ASSET_FILE_NAME).bufferedReader(Charsets.UTF_8).use { it.readText() }
            val envelope = json.decodeFromString(PresetCatalogEnvelope.serializer(), raw)
            val errors = PresetCatalogValidator.validate(envelope)
            if (errors.isNotEmpty()) {
                logger.warn(TAG, "Preset catalog validation warnings: ${errors.size}")
            }
            cached = envelope
            envelope
        }.onFailure { ex ->
            logger.error(TAG, "Failed loading bundled presets catalog", ex)
        }.getOrNull()
    }

    override suspend fun loadPresets(): List<PresetItem> =
        loadCatalogMeta()?.presets.orEmpty()

    private companion object {
        const val ASSET_FILE_NAME = "presets.json"
        const val TAG = "PresetRepository"
    }
}
