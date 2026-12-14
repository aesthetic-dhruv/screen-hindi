package com.raj.screenhindi

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import kotlin.math.max
import kotlin.math.min

/** One OCR line with its position and translated text. */
data class TranslatedLine(
    val box: Rect,
    val original: String,
    val hindi: String
)

/**
 * Draws translated text over a copy of the screenshot.
 * English text is covered with a patch of the sampled background
 * colour, then the translation is drawn in the same place.
 * The rest of the picture is left completely untouched.
 */
object ImageRenderer {

    fun render(original: Bitmap, lines: List<TranslatedLine>, hinglish: Boolean): Bitmap {
        val result = original.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(result)
        val patchPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.LEFT
        }

        for (line in lines) {
            val box = line.box
            if (box.width() <= 0 || box.height() <= 0) continue
            val text = if (hinglish) HinglishTransliterator.convert(line.hindi) else line.hindi
            if (text.isBlank()) continue

            // 1) Cover the English text with sampled background colour
            val bg = sampleBackground(original, box)
            patchPaint.color = bg
            val padX = max(2, box.width() / 40)
            val padY = max(2, box.height() / 8)
            canvas.drawRect(
                (box.left - padX).toFloat(), (box.top - padY).toFloat(),
                (box.right + padX).toFloat(), (box.bottom + padY).toFloat(),
                patchPaint
            )

            // 2) Pick a readable text colour against that background
            textPaint.color = if (isDark(bg)) Color.WHITE else Color.BLACK

            // 3) Fit the translated text inside the box (shrink font, wrap if needed)
            drawFittedText(canvas, textPaint, text, box)
        }
        return result
    }

    /** Average colour of pixels just outside the box border. */
    private fun sampleBackground(bitmap: Bitmap, box: Rect): Int {
        var r = 0L; var g = 0L; var b = 0L; var count = 0
        val step = max(1, box.width() / 24)
        val top = (box.top - 3).coerceIn(0, bitmap.height - 1)
        val bottom = (box.bottom + 3).coerceIn(0, bitmap.height - 1)
        var x = box.left.coerceIn(0, bitmap.width - 1)
        val xEnd = box.right.coerceIn(0, bitmap.width - 1)
        while (x <= xEnd) {
            for (y in intArrayOf(top, bottom)) {
                val px = bitmap.getPixel(x, y)
                r += Color.red(px); g += Color.green(px); b += Color.blue(px); count++
            }
            x += step
        }
        if (count == 0) return Color.WHITE
        return Color.rgb((r / count).toInt(), (g / count).toInt(), (b / count).toInt())
    }

    private fun isDark(color: Int): Boolean {
        val luminance = 0.299 * Color.red(color) + 0.587 * Color.green(color) +
            0.114 * Color.blue(color)
        return luminance < 140
    }

    private fun drawFittedText(canvas: Canvas, paint: Paint, text: String, box: Rect) {
        val maxWidth = box.width().toFloat()
        var textSize = box.height() * 0.82f
        val minSize = 11f

        // Shrink until it fits on one line, or we hit the minimum size
        paint.textSize = textSize
        while (paint.measureText(text) > maxWidth && textSize > minSize) {
            textSize -= 1f
            paint.textSize = textSize
        }

        if (paint.measureText(text) <= maxWidth) {
            val baseline = box.top + box.height() / 2f -
                (paint.descent() + paint.ascent()) / 2f
            canvas.drawText(text, box.left.toFloat(), baseline, paint)
            return
        }

        // Still too long: wrap into lines at minimum size, growing downwards
        paint.textSize = minSize
        val words = text.split(' ')
        val wrapped = mutableListOf<String>()
        var current = StringBuilder()
        for (word in words) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            if (paint.measureText(candidate) <= maxWidth || current.isEmpty()) {
                current = StringBuilder(candidate)
            } else {
                wrapped.add(current.toString())
                current = StringBuilder(word)
            }
        }
        if (current.isNotEmpty()) wrapped.add(current.toString())

        val lineHeight = minSize * 1.25f
        var y = box.top + minSize
        val maxY = min(canvas.height.toFloat(), box.bottom + lineHeight * 2)
        for (lineText in wrapped) {
            if (y > maxY) break
            canvas.drawText(lineText, box.left.toFloat(), y, paint)
            y += lineHeight
        }
    }
}
