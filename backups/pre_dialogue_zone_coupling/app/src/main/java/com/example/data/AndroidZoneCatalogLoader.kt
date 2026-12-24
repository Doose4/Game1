package com.example.data

import android.content.Context
import android.content.res.AssetManager
import android.util.Log
import com.example.game.ZoneCatalogSource
import com.example.game.content.ZoneCatalogLoader

/**
 * Android asset entrypoint that loads `assets/content/zones.json` into
 * [com.example.game.WorldZones] at startup and falls back to the built-in
 * zone definitions if the asset is missing or invalid.
 */
object AndroidZoneCatalogLoader {
    const val ZONES_ASSET_PATH = "content/zones.json"
    private const val TAG = "AndroidZoneCatalog"

    fun initialize(
        context: Context,
        assetPath: String = ZONES_ASSET_PATH
    ): ZoneCatalogSource = initialize(context.assets, assetPath)

    fun initialize(
        assets: AssetManager,
        assetPath: String = ZONES_ASSET_PATH
    ): ZoneCatalogSource = ZoneCatalogLoader.loadIntoCatalogOrFallback(
        openStream = { assets.open(assetPath) },
        fileName = assetPath,
        onFallback = { error ->
            Log.w(TAG, "Failed to load '$assetPath'; using built-in WorldZones fallback.", error)
        }
    )
}
