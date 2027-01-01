package com.videodl.app

import android.content.Context
import androidx.core.content.ContextCompat

/** Cores Material 3 para o que é desenhado no código. Carregadas no onCreate. */
object Palette {
    var primary = 0xFFA8C7FA.toInt()
    var onPrimary = 0xFF062E6F.toInt()
    var surface = 0xFF111318.toInt()
    var surfaceContainer = 0xFF1D2024.toInt()
    var surfaceContainerHigh = 0xFF282A2F.toInt()
    var surfaceContainerHighest = 0xFF33353A.toInt()
    var onSurface = 0xFFE2E2E9.toInt()
    var onSurfaceVariant = 0xFFC4C6CF.toInt()
    var secondaryText = 0xFF9A9BA3.toInt()
    var outline = 0xFF8E9099.toInt()
    var outlineVariant = 0xFF44474E.toInt()
    var secondaryContainer = 0xFF3E4759.toInt()

    fun load(context: Context) {
        primary = ContextCompat.getColor(context, R.color.md_primary)
        onPrimary = ContextCompat.getColor(context, R.color.md_on_primary)
        surface = ContextCompat.getColor(context, R.color.md_surface)
        surfaceContainer = ContextCompat.getColor(context, R.color.md_surface_container)
        surfaceContainerHigh = ContextCompat.getColor(context, R.color.md_surface_container_high)
        surfaceContainerHighest = ContextCompat.getColor(context, R.color.md_surface_container_highest)
        onSurface = ContextCompat.getColor(context, R.color.md_on_surface)
        onSurfaceVariant = ContextCompat.getColor(context, R.color.md_on_surface_variant)
        secondaryText = ContextCompat.getColor(context, R.color.md_secondary_text)
        outline = ContextCompat.getColor(context, R.color.md_outline)
        outlineVariant = ContextCompat.getColor(context, R.color.md_outline_variant)
        secondaryContainer = ContextCompat.getColor(context, R.color.md_secondary_container)
    }

    fun alpha(color: Int, a: Int): Int = (color and 0x00FFFFFF) or (a shl 24)
}
