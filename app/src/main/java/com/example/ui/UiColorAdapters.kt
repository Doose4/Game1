package com.example.ui

import androidx.compose.ui.graphics.Color
import com.example.game.ElementType

/**
 * Presentation-layer adapters converting UI-independent 32-bit ARGB [Long] values
 * into Jetpack Compose [Color] instances.
 */
fun Long.toComposeColor(): Color = Color(this)

val ElementType.composeColor: Color
    get() = colorArgb.toComposeColor()
