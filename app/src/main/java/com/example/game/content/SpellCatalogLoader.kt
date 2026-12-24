package com.example.game.content

import com.example.game.SpellCatalog
import com.example.game.SpellCatalogSource
import java.io.InputStream

/**
 * Pure-Kotlin runtime spell catalog initializer with safe fallback to
 * [SpellCatalog.builtinSpells] whenever stream opening, JSON parsing, or
 * validation fails.
 */
object SpellCatalogLoader {

    fun loadIntoCatalogOrFallback(
        openStream: () -> InputStream,
        fileName: String = SpellContentLoader.DEFAULT_SPELLS_FILE,
        onFallback: ((Exception) -> Unit)? = null
    ): SpellCatalogSource {
        return try {
            val loaded = openStream().use { stream ->
                SpellContentLoader.loadFromStream(stream, fileName)
            }
            SpellCatalog.installLoadedSpells(loaded)
            SpellCatalog.activeSource
        } catch (e: Exception) {
            SpellCatalog.resetToFallback()
            onFallback?.invoke(e)
            SpellCatalog.activeSource
        }
    }
}
