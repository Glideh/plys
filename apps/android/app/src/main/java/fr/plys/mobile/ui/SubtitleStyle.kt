package fr.plys.mobile.ui

import android.content.Context
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.graphics.fonts.FontStyle
import android.os.Build
import androidx.core.content.res.ResourcesCompat
import fr.plys.mobile.R

/** Subtitle text sizes; the keys are the ones the web player stores. */
enum class SubtitleSize(val key: String, val sp: Float, val label: Int) {
    SMALL("small", 24f, R.string.subtitle_size_small),
    MEDIUM("medium", 30f, R.string.subtitle_size_medium),
    LARGE("large", 38f, R.string.subtitle_size_large),
    EXTRA_LARGE("xlarge", 46f, R.string.subtitle_size_extra_large),
}

/** Weights of Nunito's variable weight axis; the keys are the ones the web player stores. */
enum class SubtitleWeight(val key: String, val value: Int, val label: Int) {
    REGULAR("regular", 400, R.string.subtitle_weight_regular),
    SEMI_BOLD("semibold", 600, R.string.subtitle_weight_semi_bold),
    BOLD("bold", 700, R.string.subtitle_weight_bold),
    EXTRA_BOLD("extrabold", 800, R.string.subtitle_weight_extra_bold),
}

/**
 * What keeps subtitles readable over the picture: a dark box behind the text, or a black outline around the letters.
 * [outline] is the outline's width outside the letters, as a fraction of the text size, the same on every client.
 */
enum class SubtitleBackground(val key: String, val label: Int, val outline: Float) {
    BOX("box", R.string.subtitle_background_box, 0f),
    // At the medium size, as thick as the 2dp outline Media3 drew before.
    OUTLINE_THIN("outline-thin", R.string.subtitle_background_outline_thin, 0.035f),
    OUTLINE_MEDIUM("outline-medium", R.string.subtitle_background_outline_medium, 0.06f),
    OUTLINE_THICK("outline-thick", R.string.subtitle_background_outline_thick, 0.09f),
}

data class SubtitleStyle(
    val size: SubtitleSize = SubtitleSize.MEDIUM,
    val weight: SubtitleWeight = SubtitleWeight.EXTRA_BOLD,
    val background: SubtitleBackground = SubtitleBackground.OUTLINE_THIN,
)

/** Stored values of older versions: their single outline is the thin one. */
private val legacyBackgrounds = mapOf("outline" to SubtitleBackground.OUTLINE_THIN)

/** Reads stored keys; an unknown or missing one falls back to the default. */
internal fun subtitleStyleOf(size: String?, weight: String?, background: String?) = SubtitleStyle(
    SubtitleSize.entries.firstOrNull { it.key == size } ?: SubtitleSize.MEDIUM,
    SubtitleWeight.entries.firstOrNull { it.key == weight } ?: SubtitleWeight.EXTRA_BOLD,
    SubtitleBackground.entries.firstOrNull { it.key == background } ?: legacyBackgrounds[background] ?: SubtitleBackground.OUTLINE_THIN,
)

/** Dark box behind the text, at 80% opacity. */
internal const val SUBTITLE_BOX_COLOR = 0xCC000000.toInt()

/** The subtitle style chosen on this device, kept in its local preferences. */
class SubtitleStyleStore(context: Context) {
    private val preferences = context.getSharedPreferences("player", Context.MODE_PRIVATE)

    fun read(): SubtitleStyle = subtitleStyleOf(
        preferences.getString(SIZE, null), preferences.getString(WEIGHT, null), preferences.getString(BACKGROUND, null),
    )

    fun save(style: SubtitleStyle) {
        preferences.edit().putString(SIZE, style.size.key).putString(WEIGHT, style.weight.key)
            .putString(BACKGROUND, style.background.key).apply()
    }

    private companion object {
        const val SIZE = "subtitle_size"
        const val WEIGHT = "subtitle_weight"
        const val BACKGROUND = "subtitle_background"
    }
}

/** The `font-variation-settings` value that sets Nunito's weight axis. */
internal fun weightVariation(weight: SubtitleWeight) = "'wght' ${weight.value}"

/**
 * Nunito at [weight]. Nunito is a variable font: from Android 10 the typeface is an instance of its weight axis, with
 * no synthetic bold. Before, the base typeface is returned and [SubtitleCueView] sets the axis on its paint.
 */
internal fun subtitleTypeface(context: Context, weight: SubtitleWeight): Typeface {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        runCatching {
            val font = Font.Builder(context.resources, R.font.nunito)
                .setWeight(weight.value).setFontVariationSettings(weightVariation(weight)).build()
            return Typeface.CustomFallbackBuilder(FontFamily.Builder(font).build())
                .setStyle(FontStyle(weight.value, FontStyle.FONT_SLANT_UPRIGHT)).build()
        }
    }
    return ResourcesCompat.getFont(context, R.font.nunito) ?: Typeface.DEFAULT
}

/** Space kept under subtitles while the controls are hidden, as a fraction of the screen height. */
internal const val SUBTITLE_BOTTOM_MARGIN = 0.06f

/**
 * Bottom padding of the subtitle view. The view sits in the picture's frame, so a letterboxed picture already leaves
 * [gapBelow] pixels between it and the bottom of the screen. While the controls show, subtitles move up just above
 * them, whatever the picture's shape, instead of the controls' whole height above the picture.
 */
internal fun subtitleBottomPadding(screenHeight: Int, gapBelow: Int, controlsHeight: Int?): Int {
    val margin = (screenHeight * SUBTITLE_BOTTOM_MARGIN).toInt()
    return if (controlsHeight == null) margin else maxOf(margin, controlsHeight - gapBelow.coerceAtLeast(0))
}
