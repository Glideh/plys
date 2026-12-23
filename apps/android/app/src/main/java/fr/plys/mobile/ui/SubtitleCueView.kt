package fr.plys.mobile.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.AbsoluteSizeSpan
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.View
import androidx.core.graphics.withTranslation
import androidx.media3.common.text.Cue
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Width of the stroke drawn under the letters: twice the outline, since half the stroke lies under the fill. */
internal fun outlineStrokeWidth(textSizePx: Float, background: SubtitleBackground): Float = 2 * background.outline * textSizePx

/**
 * Draws text cues over the picture, in place of Media3's subtitle view, whose outline has a fixed width: each cue is
 * drawn twice, first as a black stroke whose width follows the text size, then as the white fill.
 *
 * The cues are placed as Media3's canvas renderer places them (line, position, anchors, size and alignment, the
 * view's padding and a bottom margin of [BOTTOM_PADDING_FRACTION]), and their embedded font sizes are ignored, so the
 * chosen size applies. Image cues are left to Media3's view. The layouts are built again only when the cues, the style
 * or the view's frame change.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class SubtitleCueView(context: Context) : View(context) {
    private val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    private var cues: List<Cue> = emptyList()
    private var textSizePx = 0f
    private var typeface: Typeface = Typeface.DEFAULT
    private var weight = SubtitleWeight.EXTRA_BOLD
    private var background = SubtitleBackground.OUTLINE_THIN
    private var placed: List<PlacedCue> = emptyList()
    private var frame = IntArray(0)

    private class PlacedCue(val left: Int, val top: Int, val fill: StaticLayout, val edge: StaticLayout?)

    fun setCues(cues: List<Cue>) {
        if (cues == this.cues) return
        this.cues = cues
        rebuild()
    }

    fun setStyle(textSizePx: Float, typeface: Typeface, weight: SubtitleWeight, background: SubtitleBackground) {
        if (textSizePx == this.textSizePx && typeface == this.typeface && weight == this.weight && background == this.background) return
        this.textSizePx = textSizePx
        this.typeface = typeface
        this.weight = weight
        this.background = background
        rebuild()
    }

    private fun rebuild() {
        frame = IntArray(0)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val current = intArrayOf(width, height, paddingLeft, paddingTop, paddingRight, paddingBottom)
        if (!current.contentEquals(frame)) {
            frame = current
            placed = layout()
        }
        if (placed.isEmpty()) return
        val stroke = outlineStrokeWidth(textSizePx, background)
        for (cue in placed) canvas.withTranslation(cue.left.toFloat(), cue.top.toFloat()) {
            if (cue.edge != null) {
                paint.style = Paint.Style.STROKE
                paint.strokeJoin = Paint.Join.ROUND
                paint.strokeWidth = stroke
                paint.color = Color.BLACK
                cue.edge.draw(this)
            }
            paint.style = Paint.Style.FILL
            paint.color = Color.WHITE
            cue.fill.draw(this)
        }
    }

    private fun layout(): List<PlacedCue> {
        val left = paddingLeft
        val top = paddingTop
        val right = width - paddingRight
        val bottom = height - paddingBottom
        if (cues.isEmpty() || textSizePx <= 0f || bottom <= top || right <= left) return emptyList()
        paint.typeface = typeface
        // Android 10 and later get the weight from the typeface; before, the axis is set on the paint. The paint skips
        // a value it already holds, even though the typeface set above dropped it: it is cleared first.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            paint.fontVariationSettings = null
            paint.fontVariationSettings = weightVariation(weight)
        }
        paint.textSize = textSizePx
        return cues.mapNotNull { cue -> place(cue, left, top, right, bottom) }
    }

    /** Media3's `SubtitlePainter.setupTextLayout`, for a text cue at the view's text size. */
    private fun place(cue: Cue, parentLeft: Int, parentTop: Int, parentRight: Int, parentBottom: Int): PlacedCue? {
        val source = cue.text ?: return null
        if (source.isEmpty()) return null
        val text = SpannableStringBuilder(source)
        // As Media3's view with setApplyEmbeddedFontSizes(false): the chosen size applies to the whole cue.
        text.getSpans(0, text.length, AbsoluteSizeSpan::class.java).forEach(text::removeSpan)
        text.getSpans(0, text.length, RelativeSizeSpan::class.java).forEach(text::removeSpan)
        val outlined = background != SubtitleBackground.BOX
        if (!outlined) text.setSpan(BackgroundColorSpan(SUBTITLE_BOX_COLOR), 0, text.length, Spanned.SPAN_PRIORITY)
        // An embedded colour would paint the outline in that colour.
        val edgeText = if (outlined) SpannableStringBuilder(text).also { edge ->
            edge.getSpans(0, edge.length, ForegroundColorSpan::class.java).forEach(edge::removeSpan)
        } else null

        val parentWidth = parentRight - parentLeft
        val parentHeight = parentBottom - parentTop
        val paddingX = (textSizePx * INNER_PADDING_RATIO + 0.5f).toInt()
        var available = parentWidth - paddingX * 2
        if (cue.size != Cue.DIMEN_UNSET) available = (available * cue.size).toInt()
        if (available <= 0) return null
        val alignment = cue.textAlignment ?: Layout.Alignment.ALIGN_CENTER

        val measured = staticLayout(text, available, alignment)
        val textHeight = measured.height
        var textWidth = 0
        for (line in 0 until measured.lineCount) textWidth = max(ceil(measured.getLineWidth(line)).toInt(), textWidth)
        if (cue.size != Cue.DIMEN_UNSET && textWidth < available) textWidth = available
        textWidth += paddingX * 2

        val textLeft: Int
        val textRight: Int
        if (cue.position != Cue.DIMEN_UNSET) {
            val anchor = (parentWidth * cue.position).roundToInt() + parentLeft
            val start = when (cue.positionAnchor) {
                Cue.ANCHOR_TYPE_END -> anchor - textWidth
                Cue.ANCHOR_TYPE_MIDDLE -> (anchor * 2 - textWidth) / 2
                else -> anchor
            }
            textLeft = max(start, parentLeft)
            textRight = min(textLeft + textWidth, parentRight)
        } else {
            textLeft = (parentWidth - textWidth) / 2 + parentLeft
            textRight = textLeft + textWidth
        }
        val finalWidth = textRight - textLeft
        if (finalWidth <= 0) return null

        var textTop: Int
        if (cue.line != Cue.DIMEN_UNSET) {
            if (cue.lineType == Cue.LINE_TYPE_FRACTION) {
                val anchor = (parentHeight * cue.line).roundToInt() + parentTop
                textTop = when (cue.lineAnchor) {
                    Cue.ANCHOR_TYPE_END -> anchor - textHeight
                    Cue.ANCHOR_TYPE_MIDDLE -> (anchor * 2 - textHeight) / 2
                    else -> anchor
                }
            } else {
                val firstLineHeight = measured.getLineBottom(0) - measured.getLineTop(0)
                textTop = if (cue.line >= 0) (cue.line * firstLineHeight).roundToInt() + parentTop
                else ((cue.line + 1) * firstLineHeight).roundToInt() + parentBottom - textHeight
            }
            if (textTop + textHeight > parentBottom) textTop = parentBottom - textHeight
            else if (textTop < parentTop) textTop = parentTop
        } else {
            textTop = parentBottom - textHeight - (parentHeight * BOTTOM_PADDING_FRACTION).toInt()
        }

        return PlacedCue(
            textLeft, textTop,
            staticLayout(text, finalWidth, alignment),
            edgeText?.let { staticLayout(it, finalWidth, alignment) },
        )
    }

    private fun staticLayout(text: CharSequence, width: Int, alignment: Layout.Alignment): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, width).setAlignment(alignment).setIncludePad(true).build()

    private companion object {
        /** Media3's horizontal padding around a cue, as a fraction of the text size. */
        const val INNER_PADDING_RATIO = 0.125f

        /** Media3's `SubtitleView.DEFAULT_BOTTOM_PADDING_FRACTION`, under cues with no line of their own. */
        const val BOTTOM_PADDING_FRACTION = 0.08f
    }
}
