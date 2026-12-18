package com.khaas.player.ui

import android.content.Context
import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight

/**
 * The app font: Monaspace Radon, bold everywhere (SIL OFL, github.com/githubnext/monaspace). Only two small files are bundled
 * (assets/fonts: Bold and Bold Italic, trimmed to Latin / Greek / Cyrillic). The one Bold file serves every weight, so all text
 * reads bold at the sizes the app already uses. "Default fonts" in Settings turns this off and the phone's normal font is used.
 */
object AppFonts {
    const val BOLD = "fonts/MonaspaceRadon-Bold.ttf"
    const val BOLD_ITALIC = "fonts/MonaspaceRadon-BoldItalic.ttf"

    @Volatile private var cached: FontFamily? = null

    /** The Radon family, or null if the files are missing from the build (the normal font then stays, nothing breaks). */
    fun family(ctx: Context): FontFamily? {
        cached?.let { return it }
        val a = ctx.applicationContext.assets
        val names = runCatching { a.list("fonts")?.toSet() }.getOrNull() ?: return null
        if (BOLD.substringAfter('/') !in names) return null
        val hasIt = BOLD_ITALIC.substringAfter('/') in names
        val weights = listOf(FontWeight.Thin, FontWeight.ExtraLight, FontWeight.Light, FontWeight.Normal, FontWeight.Medium,
            FontWeight.SemiBold, FontWeight.Bold, FontWeight.ExtraBold, FontWeight.Black)
        val fonts = ArrayList<Font>()
        for (w in weights) {
            fonts += Font(BOLD, a, w, FontStyle.Normal)
            fonts += Font(if (hasIt) BOLD_ITALIC else BOLD, a, w, FontStyle.Italic)
        }
        return FontFamily(fonts).also { cached = it }
    }

    fun status(ctx: Context, defaultFonts: Boolean): String = when {
        defaultFonts -> "Using the phone's default fonts."
        family(ctx) != null -> "Using Monaspace Radon Bold."
        else -> "Radon font files are missing from this build, so the normal font is used."
    }

    fun typography(f: FontFamily): Typography {
        val t = Typography()
        return t.copy(
            displayLarge = t.displayLarge.copy(fontFamily = f), displayMedium = t.displayMedium.copy(fontFamily = f), displaySmall = t.displaySmall.copy(fontFamily = f),
            headlineLarge = t.headlineLarge.copy(fontFamily = f), headlineMedium = t.headlineMedium.copy(fontFamily = f), headlineSmall = t.headlineSmall.copy(fontFamily = f),
            titleLarge = t.titleLarge.copy(fontFamily = f), titleMedium = t.titleMedium.copy(fontFamily = f), titleSmall = t.titleSmall.copy(fontFamily = f),
            bodyLarge = t.bodyLarge.copy(fontFamily = f), bodyMedium = t.bodyMedium.copy(fontFamily = f), bodySmall = t.bodySmall.copy(fontFamily = f),
            labelLarge = t.labelLarge.copy(fontFamily = f), labelMedium = t.labelMedium.copy(fontFamily = f), labelSmall = t.labelSmall.copy(fontFamily = f)
        )
    }
}
