package com.example.data

import android.content.Context
import android.content.res.AssetManager
import android.util.Log
import com.example.game.EnemyCatalogSource
import com.example.game.content.EnemyCatalogLoader

/**
 * Android asset entrypoint that loads `assets/content/enemies.json` into
 * [com.example.game.EnemyCatalog] at startup and falls back to the built-in
 * catalog if the asset is missing or invalid.
 */
object AndroidEnemyCatalogLoader {
    const val ENEMIES_ASSET_PATH = "content/enemies.json"
    private const val TAG = "AndroidEnemyCatalog"

    fun initialize(
        context: Context,
        assetPath: String = ENEMIES_ASSET_PATH
    ): EnemyCatalogSource = initialize(context.assets, assetPath)

    fun initialize(
        assets: AssetManager,
        assetPath: String = ENEMIES_ASSET_PATH
    ): EnemyCatalogSource = EnemyCatalogLoader.loadIntoCatalogOrFallback(
        openStream = { assets.open(assetPath) },
        fileName = assetPath,
        onFallback = { error ->
            Log.w(TAG, "Failed to load '$assetPath'; using built-in EnemyCatalog fallback.", error)
        }
    )
}
