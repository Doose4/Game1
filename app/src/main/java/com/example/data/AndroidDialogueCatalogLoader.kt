package com.example.data

import android.content.Context
import android.content.res.AssetManager
import android.util.Log
import com.example.game.DialogueCatalogSource
import com.example.game.content.DialogueCatalogLoader

/**
 * Android asset entrypoint that loads `assets/content/dialogue.json` into
 * [com.example.game.DialogueCatalog] at startup and falls back to the built-in
 * dialogue catalog if the asset is missing or invalid.
 */
object AndroidDialogueCatalogLoader {
    const val DIALOGUE_ASSET_PATH = "content/dialogue.json"
    private const val TAG = "AndroidDialogueCatalog"

    fun initialize(
        context: Context,
        assetPath: String = DIALOGUE_ASSET_PATH
    ): DialogueCatalogSource = initialize(context.assets, assetPath)

    fun initialize(
        assets: AssetManager,
        assetPath: String = DIALOGUE_ASSET_PATH
    ): DialogueCatalogSource = DialogueCatalogLoader.loadIntoCatalogOrFallback(
        openStream = { assets.open(assetPath) },
        fileName = assetPath,
        onFallback = { error ->
            Log.w(TAG, "Failed to load '$assetPath'; using built-in DialogueCatalog fallback.", error)
        }
    )
}
