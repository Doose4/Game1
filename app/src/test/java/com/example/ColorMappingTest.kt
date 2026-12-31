package com.example

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.example.game.DebugTrainingRoom
import com.example.game.ElementType
import com.example.game.GamePalette
import com.example.game.RoomRegistry
import com.example.ui.composeColor
import com.example.ui.theme.AirYellow
import com.example.ui.theme.BurnishedGold
import com.example.ui.theme.CrimsonDanger
import com.example.ui.theme.EarthGreen
import com.example.ui.theme.EmeraldVital
import com.example.ui.theme.FireRed
import com.example.ui.theme.MutedSteel
import com.example.ui.theme.NeutralGray
import com.example.ui.theme.WaterBlue
import com.example.ui.toComposeColor
import org.junit.Assert.assertEquals
import org.junit.Test

class ColorMappingTest {

    @Test
    fun gamePalette_matchesUiThemeColorsBitForBit() {
        val pairs = listOf(
            GamePalette.BURNISHED_GOLD to BurnishedGold,
            GamePalette.MUTED_STEEL to MutedSteel,
            GamePalette.AIR_YELLOW to AirYellow,
            GamePalette.WATER_BLUE to WaterBlue,
            GamePalette.FIRE_RED to FireRed,
            GamePalette.EARTH_GREEN to EarthGreen,
            GamePalette.NEUTRAL_GRAY to NeutralGray,
            GamePalette.CRIMSON_DANGER to CrimsonDanger,
            GamePalette.EMERALD_VITAL to EmeraldVital
        )

        pairs.forEach { (argbLong, themeColor) ->
            assertEquals(
                "32-bit ARGB mismatch for 0x${argbLong.toString(16)}",
                themeColor.toArgb(),
                argbLong.toComposeColor().toArgb()
            )
            assertEquals(themeColor.toArgb(), argbLong.toInt())
        }
    }

    @Test
    fun toComposeColor_preservesAll32ArgbBitsIncludingAlpha() {
        val samples = listOf(
            0xFFE5B85BL,
            0xFF0A0C12L,
            0x80123456L,
            0x33ABCDEF,
            0x00FFFFFFL,
            0x00000000L
        )

        samples.forEach { argb ->
            val converted = argb.toComposeColor()
            assertEquals(Color(argb).toArgb(), converted.toArgb())
            assertEquals(argb.toInt(), converted.toArgb())
            assertEquals(((argb ushr 24) and 0xFFL) / 255f, converted.alpha, 0.0001f)
            assertEquals(((argb ushr 16) and 0xFFL) / 255f, converted.red, 0.0001f)
            assertEquals(((argb ushr 8) and 0xFFL) / 255f, converted.green, 0.0001f)
            assertEquals((argb and 0xFFL) / 255f, converted.blue, 0.0001f)
        }
    }

    @Test
    fun elementTypes_andAllWorldZones_preserveOpaqueArgbValues() {
        assertEquals(GamePalette.AIR_YELLOW, ElementType.AIR.colorArgb)
        assertEquals(GamePalette.WATER_BLUE, ElementType.WATER.colorArgb)
        assertEquals(GamePalette.FIRE_RED, ElementType.FIRE.colorArgb)
        assertEquals(GamePalette.EARTH_GREEN, ElementType.EARTH.colorArgb)
        assertEquals(GamePalette.NEUTRAL_GRAY, ElementType.NEUTRAL.colorArgb)

        ElementType.entries.forEach { element ->
            assertEquals(0xFFL, (element.colorArgb ushr 24) and 0xFFL)
            assertEquals(element.colorArgb.toInt(), element.composeColor.toArgb())
        }

        (RoomRegistry.allZones + DebugTrainingRoom.createDefinition()).forEach { zone ->
            val id = zone.id
            listOf(
                "$id groundBase" to zone.groundBaseColorArgb,
                "$id groundAccent" to zone.groundAccentColorArgb,
                "$id particle" to zone.particleColorArgb
            ).forEach { (label, argb) ->
                assertEquals("$label alpha must be 0xFF", 0xFFL, (argb ushr 24) and 0xFFL)
                assertEquals("$label round-trip", argb.toInt(), argb.toComposeColor().toArgb())
            }

            zone.exits.forEach { exit ->
                assertEquals("exit ${exit.label} alpha must be 0xFF", 0xFFL, (exit.accentColorArgb ushr 24) and 0xFFL)
                assertEquals(exit.accentColorArgb.toInt(), exit.accentColorArgb.toComposeColor().toArgb())
            }

            zone.interactables.forEach { node ->
                assertEquals("node ${node.id} alpha must be 0xFF", 0xFFL, (node.accentColorArgb ushr 24) and 0xFFL)
                assertEquals(node.accentColorArgb.toInt(), node.accentColorArgb.toComposeColor().toArgb())
            }
        }
    }
}
