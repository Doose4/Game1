package com.example.data

import android.content.Context
import android.content.res.AssetManager
import android.util.Log
import com.example.game.SpellCatalogSource
import com.example.game.content.SpellCatalogLoader

/**
 * Android asset entrypoint that loads `assets/content/spells.json` into
 * [com.example.game.SpellCatalog] at startup and falls back to the built-in
 * catalog if the asset is missing or invalid.
 */
object AndroidSpellCatalogLoader {
    const val SPELLS_ASSET_PATH = "content/spells.json"
    private const val TAG = "AndroidSpellCatalog"

    fun initialize(
        context: Context,
        assetPath: String = SPELLS_ASSET_PATH
    ): SpellCatalogSource = initialize(context.assets, assetPath)

    fun initialize(
        assets: AssetManager,
        assetPath: String = SPELLS_ASSET_PATH
    ): SpellCatalogSource = SpellCatalogLoader.loadIntoCatalogOrFallback(
        openStream = { assets.open(assetPath) },
        fileName = assetPath,
        onFallback = { error ->
            Log.w(TAG, "Failed to load '$assetPath'; using built-in SpellCatalog fallback.", error)
        }
    )
}
