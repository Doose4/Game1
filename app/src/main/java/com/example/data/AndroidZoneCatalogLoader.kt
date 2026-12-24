package com.example.data

import android.content.Context
import android.content.res.AssetManager
import android.util.Log
import com.example.game.ZoneCatalogSource
import com.example.game.content.DialogueContentLoader
import com.example.game.content.ZoneCatalogLoader

/**
 * Android asset entrypoint that loads `assets/content/zones.json` into
 * [com.example.game.WorldZones] at startup, validating dialogue/lore references
 * against the candidate `assets/content/dialogue.json` file, and falls back to
 * the built-in zone definitions if either asset is missing or invalid.
 */
object AndroidZoneCatalogLoader {
    const val ZONES_ASSET_PATH = "content/zones.json"
    private const val TAG = "AndroidZoneCatalog"

    fun initialize(
        context: Context,
        assetPath: String = ZONES_ASSET_PATH,
        dialogueAssetPath: String = AndroidDialogueCatalogLoader.DIALOGUE_ASSET_PATH
    ): ZoneCatalogSource = initialize(context.assets, assetPath, dialogueAssetPath)

    fun initialize(
        assets: AssetManager,
        assetPath: String = ZONES_ASSET_PATH,
        dialogueAssetPath: String = AndroidDialogueCatalogLoader.DIALOGUE_ASSET_PATH
    ): ZoneCatalogSource = ZoneCatalogLoader.loadIntoCatalogOrFallback(
        openStream = { assets.open(assetPath) },
        fileName = assetPath,
        loadExpectedDialogueRefs = {
            assets.open(dialogueAssetPath).use { stream ->
                DialogueContentLoader.loadRefsFromStream(stream, dialogueAssetPath)
            }
        },
        onFallback = { error ->
            Log.w(
                TAG,
                "Failed to load '$assetPath' (dialogue refs: '$dialogueAssetPath'); using built-in WorldZones fallback.",
                error
            )
        }
    )
}
