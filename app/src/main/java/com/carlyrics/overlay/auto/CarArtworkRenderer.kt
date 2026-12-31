package com.carlyrics.overlay.auto

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import com.carlyrics.overlay.prefs.AutoCardTheme

/**
 * Renders a high-contrast 512x512 big-font synchronized lyrics card in 4 selectable themes
 * (Pure Minimal, Midnight Glass, Karaoke Center, Neon Cockpit) for Android Auto's Album Art slot.
 */
object CarArtworkRenderer {

    private const val SIZE_PX = 512
    private const val CORNER_RADIUS_PX = 42f
    private const val PADDING_H = 38f

    /**
     * Pre-renders the dimmed/scrimmed 512x512 base canvas from Spotify's album art once per track.
     */
    fun prepareScrimmedBaseArt(source: Bitmap?): Bitmap {
        val output = Bitmap.createBitmap(SIZE_PX, SIZE_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val rect = RectF(0f, 0f, SIZE_PX.toFloat(), SIZE_PX.toFloat())

        if (source != null) {
            val bitmapShader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            val scale = maxOf(
                SIZE_PX.toFloat() / source.width.coerceAtLeast(1),
                SIZE_PX.toFloat() / source.height.coerceAtLeast(1)
            )
            val dx = (SIZE_PX - source.width * scale) * 0.5f
            val dy = (SIZE_PX - source.height * scale) * 0.5f
            val matrix = Matrix().apply {
                setScale(scale, scale)
                postTranslate(dx, dy)
            }
            bitmapShader.setLocalMatrix(matrix)

            val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = bitmapShader
                isFilterBitmap = true
            }
            canvas.drawRoundRect(rect, CORNER_RADIUS_PX, CORNER_RADIUS_PX, imagePaint)

            val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f,
                    0f,
                    0f,
                    SIZE_PX.toFloat(),
                    intArrayOf(0xBA0A0F18.toInt(), 0xD9090D15.toInt(), 0xEE06090F.toInt()),
                    floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRoundRect(rect, CORNER_RADIUS_PX, CORNER_RADIUS_PX, scrimPaint)
        } else {
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f,
                    0f,
                    SIZE_PX.toFloat(),
                    SIZE_PX.toFloat(),
                    intArrayOf(0xFF102A22.toInt(), 0xFF0B121D.toInt(), 0xFF06090F.toInt()),
                    floatArrayOf(0f, 0.52f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRoundRect(rect, CORNER_RADIUS_PX, CORNER_RADIUS_PX, bgPaint)
        }

        return output
    }

    /**
     * Renders a crisp 512x512 clean square copy of Spotify's original album art (no text overlay)
     * so Android Auto produces a rich colorful ambient background blur and clean side cover.
     */
    fun renderCleanAlbumArt(source: Bitmap?): Bitmap {
        if (source == null) return renderPlaceholderArt()
        val output = Bitmap.createBitmap(SIZE_PX, SIZE_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val bitmapShader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        val scale = maxOf(
            SIZE_PX.toFloat() / source.width.coerceAtLeast(1),
            SIZE_PX.toFloat() / source.height.coerceAtLeast(1)
        )
        val dx = (SIZE_PX - source.width * scale) * 0.5f
        val dy = (SIZE_PX - source.height * scale) * 0.5f
        val matrix = Matrix().apply {
            setScale(scale, scale)
            postTranslate(dx, dy)
        }
        bitmapShader.setLocalMatrix(matrix)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = bitmapShader
            isFilterBitmap = true
        }
        canvas.drawRect(0f, 0f, SIZE_PX.toFloat(), SIZE_PX.toFloat(), paint)
        return output
    }

    /**
     * Renders big, bold synchronized lyrics styled with [theme].
     */
    fun renderLyricCard(
        theme: AutoCardTheme,
        baseArt: Bitmap,
        cleanArt: Bitmap?,
        trackHeader: String,
        prevLyric: String,
        activeLyric: String,
        nextLyric: String,
        progressFraction: Float
    ): Bitmap {
        return when (theme) {
            AutoCardTheme.ALBUM_ART -> cleanArt ?: renderPlaceholderArt()

            AutoCardTheme.PURE_MINIMAL -> renderPureMinimal(
                trackHeader,
                activeLyric,
                nextLyric,
                progressFraction
            )

            AutoCardTheme.MIDNIGHT_GLASS -> renderMidnightGlass(
                baseArt,
                trackHeader,
                activeLyric,
                nextLyric,
                progressFraction
            )

            AutoCardTheme.KARAOKE_CENTER -> renderKaraokeCenter(
                baseArt,
                trackHeader,
                prevLyric,
                activeLyric,
                nextLyric,
                progressFraction
            )

            AutoCardTheme.NEON_COCKPIT -> renderNeonCockpit(
                trackHeader,
                activeLyric,
                nextLyric,
                progressFraction
            )
        }
    }

    /**
     * Theme 1 (Default): Pure Minimal — matte charcoal, amber track tag, extra-large daylight contrast.
     */
    private fun renderPureMinimal(
        trackHeader: String,
        activeLyric: String,
        nextLyric: String,
        progressFraction: Float
    ): Bitmap {
        val output = Bitmap.createBitmap(SIZE_PX, SIZE_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val rect = RectF(0f, 0f, SIZE_PX.toFloat(), SIZE_PX.toFloat())
        val contentWidth = (SIZE_PX - PADDING_H * 2).toInt()

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF111317.toInt()
        }
        canvas.drawRoundRect(rect, CORNER_RADIUS_PX, CORNER_RADIUS_PX, bgPaint)
        drawBorder(canvas, 0x26FFFFFF, 3f)

        // Warm amber header
        drawHeader(canvas, "♪ $trackHeader", 0xFFFBBF24.toInt(), contentWidth, centered = false)
        drawDivider(canvas, 0x1AFFFFFF)

        // Extra-large bold white typography
        val activeSize = when {
            activeLyric.length <= 20 -> 64f
            activeLyric.length <= 36 -> 56f
            activeLyric.length <= 56 -> 48f
            else -> 40f
        }
        val activePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = activeSize
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val nextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x8CFFFFFF.toInt()
            textSize = 28f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        }

        drawTwoLineBlock(canvas, contentWidth, activeLyric, nextLyric, activePaint, nextPaint)
        drawProgressBar(canvas, progressFraction, intArrayOf(0xFFFBBF24.toInt(), 0xFFF59E0B.toInt()))
        return output
    }

    /**
     * Theme 2: Midnight Glass — scrimmed Spotify album art, emerald accents, frosted glass rim.
     */
    private fun renderMidnightGlass(
        baseArt: Bitmap,
        trackHeader: String,
        activeLyric: String,
        nextLyric: String,
        progressFraction: Float
    ): Bitmap {
        val output = baseArt.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(output)
        val contentWidth = (SIZE_PX - PADDING_H * 2).toInt()

        drawBorder(canvas, 0x3DFFFFFF, 3.5f)
        drawHeader(canvas, "♪ $trackHeader", 0xFF1ED760.toInt(), contentWidth, centered = false)
        drawDivider(canvas, 0x22FFFFFF)

        val activeSize = when {
            activeLyric.length <= 24 -> 56f
            activeLyric.length <= 42 -> 48f
            activeLyric.length <= 65 -> 42f
            else -> 36f
        }
        val activePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = activeSize
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setShadowLayer(8f, 0f, 3f, 0xCC000000.toInt())
        }
        val nextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xA8FFFFFF.toInt()
            textSize = 28f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        }

        drawTwoLineBlock(canvas, contentWidth, activeLyric, nextLyric, activePaint, nextPaint)
        drawProgressBar(canvas, progressFraction, intArrayOf(0xFF1ED760.toInt(), 0xFF10B981.toInt()))
        return output
    }

    /**
     * Theme 3: Karaoke Center — centered 3-line Apple Music style with soft purple radial glow.
     */
    private fun renderKaraokeCenter(
        baseArt: Bitmap,
        trackHeader: String,
        prevLyric: String,
        activeLyric: String,
        nextLyric: String,
        progressFraction: Float
    ): Bitmap {
        val output = baseArt.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(output)
        val rect = RectF(0f, 0f, SIZE_PX.toFloat(), SIZE_PX.toFloat())
        val contentWidth = (SIZE_PX - PADDING_H * 2).toInt()

        // Purple-violet radial spotlight tint over album art
        val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                SIZE_PX * 0.5f,
                SIZE_PX * 0.25f,
                SIZE_PX * 0.85f,
                intArrayOf(0x99581C87.toInt(), 0xDD0A0C14.toInt()),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(rect, CORNER_RADIUS_PX, CORNER_RADIUS_PX, tintPaint)
        drawBorder(canvas, 0x4DD8B4FE, 3.5f)

        drawHeader(canvas, "♪ $trackHeader", 0xFFE9D5FF.toInt(), contentWidth, centered = true)
        drawDivider(canvas, 0x1EFFFFFF)

        val prevPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x5EFFFFFF.toInt()
            textSize = 24f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        }
        val activeSize = when {
            activeLyric.length <= 24 -> 54f
            activeLyric.length <= 42 -> 46f
            activeLyric.length <= 65 -> 40f
            else -> 34f
        }
        val activePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = activeSize
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setShadowLayer(12f, 0f, 0f, 0x88E9D5FF.toInt())
        }
        val nextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x99F3E8FF.toInt()
            textSize = 26f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        }

        val prevLayout = if (prevLyric.isNotBlank()) {
            StaticLayout.Builder
                .obtain(prevLyric, 0, prevLyric.length, prevPaint, contentWidth)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setMaxLines(1)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build()
        } else {
            null
        }

        val activeLayout = StaticLayout.Builder
            .obtain(activeLyric, 0, activeLyric.length, activePaint, contentWidth)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setLineSpacing(6f, 1.0f)
            .setMaxLines(3)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()

        val nextLayout = if (nextLyric.isNotBlank()) {
            StaticLayout.Builder
                .obtain(nextLyric, 0, nextLyric.length, nextPaint, contentWidth)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setLineSpacing(4f, 1.0f)
                .setMaxLines(2)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build()
        } else {
            null
        }

        val gapPrev = if (prevLayout != null) 16f else 0f
        val gapNext = if (nextLayout != null) 18f else 0f
        val totalHeight = (prevLayout?.height ?: 0) + gapPrev + activeLayout.height + gapNext + (nextLayout?.height ?: 0)
        val availableTop = 98f
        val availableBottom = 456f
        val startY = (availableTop + (availableBottom - availableTop - totalHeight) * 0.5f)
            .coerceAtLeast(availableTop)

        canvas.save()
        canvas.translate(PADDING_H, startY)
        if (prevLayout != null) {
            prevLayout.draw(canvas)
            canvas.translate(0f, prevLayout.height + gapPrev)
        }
        activeLayout.draw(canvas)
        if (nextLayout != null) {
            canvas.translate(0f, activeLayout.height + gapNext)
            nextLayout.draw(canvas)
        }
        canvas.restore()

        drawProgressBar(canvas, progressFraction, intArrayOf(0xFFC084FC.toInt(), 0xFFF472B6.toInt()))
        return output
    }

    /**
     * Theme 4: Neon Cockpit — pitch-black OLED with glowing cyan border and emerald accent bar.
     */
    private fun renderNeonCockpit(
        trackHeader: String,
        activeLyric: String,
        nextLyric: String,
        progressFraction: Float
    ): Bitmap {
        val output = Bitmap.createBitmap(SIZE_PX, SIZE_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val rect = RectF(0f, 0f, SIZE_PX.toFloat(), SIZE_PX.toFloat())
        val contentWidth = (SIZE_PX - PADDING_H * 2).toInt()

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f,
                0f,
                SIZE_PX.toFloat(),
                SIZE_PX.toFloat(),
                intArrayOf(0xFF05070B.toInt(), 0xFF09131C.toInt()),
                null,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(rect, CORNER_RADIUS_PX, CORNER_RADIUS_PX, bgPaint)
        drawBorder(canvas, 0xB322D3EE.toInt(), 4.5f)

        drawHeader(canvas, "♪ $trackHeader", 0xFF67E8F9.toInt(), contentWidth, centered = false)
        drawDivider(canvas, 0x3322D3EE)

        val accentOffset = 22f
        val textWidth = (contentWidth - accentOffset).toInt()

        val activeSize = when {
            activeLyric.length <= 22 -> 54f
            activeLyric.length <= 40 -> 46f
            activeLyric.length <= 62 -> 40f
            else -> 34f
        }
        val activePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = activeSize
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val nextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x8CA5F3FC.toInt()
            textSize = 26f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        }

        val activeLayout = StaticLayout.Builder
            .obtain(activeLyric, 0, activeLyric.length, activePaint, textWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(6f, 1.0f)
            .setMaxLines(4)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()

        val nextLayout = if (nextLyric.isNotBlank()) {
            StaticLayout.Builder
                .obtain(nextLyric, 0, nextLyric.length, nextPaint, textWidth)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(4f, 1.0f)
                .setMaxLines(2)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build()
        } else {
            null
        }

        val gap = if (nextLayout != null) 22f else 0f
        val totalHeight = activeLayout.height + gap + (nextLayout?.height ?: 0)
        val availableTop = 98f
        val availableBottom = 456f
        val startY = (availableTop + (availableBottom - availableTop - totalHeight) * 0.48f)
            .coerceAtLeast(availableTop)

        // Glowing emerald vertical bar beside active lyric
        val barRect = RectF(PADDING_H, startY + 4f, PADDING_H + 8f, startY + activeLayout.height - 4f)
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF1ED760.toInt()
        }
        canvas.drawRoundRect(barRect, 4f, 4f, barPaint)

        canvas.save()
        canvas.translate(PADDING_H + accentOffset, startY)
        activeLayout.draw(canvas)
        if (nextLayout != null) {
            canvas.translate(0f, activeLayout.height + gap)
            nextLayout.draw(canvas)
        }
        canvas.restore()

        drawProgressBar(canvas, progressFraction, intArrayOf(0xFF1ED760.toInt(), 0xFF22D3EE.toInt()))
        return output
    }

    private fun drawBorder(canvas: Canvas, color: Int, strokeWidth: Float) {
        val inset = strokeWidth * 0.5f + 1f
        val rimRect = RectF(inset, inset, SIZE_PX - inset, SIZE_PX - inset)
        val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            this.strokeWidth = strokeWidth
            this.color = color
        }
        canvas.drawRoundRect(rimRect, CORNER_RADIUS_PX, CORNER_RADIUS_PX, rimPaint)
    }

    private fun drawHeader(
        canvas: Canvas,
        text: String,
        color: Int,
        contentWidth: Int,
        centered: Boolean
    ) {
        val headerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = 26f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = if (centered) Paint.Align.CENTER else Paint.Align.LEFT
        }
        val ellipsized = TextUtils.ellipsize(
            text,
            headerPaint,
            contentWidth.toFloat(),
            TextUtils.TruncateAt.END
        )
        val x = if (centered) SIZE_PX / 2f else PADDING_H
        canvas.drawText(ellipsized.toString(), x, 66f, headerPaint)
    }

    private fun drawDivider(canvas: Canvas, color: Int) {
        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            strokeWidth = 2f
        }
        canvas.drawLine(PADDING_H, 86f, SIZE_PX - PADDING_H, 86f, dividerPaint)
    }

    private fun drawTwoLineBlock(
        canvas: Canvas,
        contentWidth: Int,
        activeLyric: String,
        nextLyric: String,
        activePaint: TextPaint,
        nextPaint: TextPaint
    ) {
        val activeLayout = StaticLayout.Builder
            .obtain(activeLyric, 0, activeLyric.length, activePaint, contentWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(6f, 1.0f)
            .setMaxLines(4)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()

        val nextLayout = if (nextLyric.isNotBlank()) {
            StaticLayout.Builder
                .obtain(nextLyric, 0, nextLyric.length, nextPaint, contentWidth)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(4f, 1.0f)
                .setMaxLines(2)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build()
        } else {
            null
        }

        val gap = if (nextLayout != null) 22f else 0f
        val totalTextHeight = activeLayout.height + gap + (nextLayout?.height ?: 0)
        val availableTop = 98f
        val availableBottom = 456f
        val startY = (availableTop + (availableBottom - availableTop - totalTextHeight) * 0.48f)
            .coerceAtLeast(availableTop)

        canvas.save()
        canvas.translate(PADDING_H, startY)
        activeLayout.draw(canvas)
        if (nextLayout != null) {
            canvas.translate(0f, activeLayout.height + gap)
            nextLayout.draw(canvas)
        }
        canvas.restore()
    }

    private fun drawProgressBar(canvas: Canvas, progressFraction: Float, fillColors: IntArray) {
        val barTop = SIZE_PX - 38f
        val barHeight = 7f
        val trackRect = RectF(PADDING_H, barTop, SIZE_PX - PADDING_H, barTop + barHeight)
        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x26FFFFFF
        }
        canvas.drawRoundRect(trackRect, 4f, 4f, trackPaint)

        val clamped = progressFraction.coerceIn(0f, 1f)
        if (clamped > 0f) {
            val fillWidth = (SIZE_PX - PADDING_H * 2) * clamped
            val fillRect = RectF(PADDING_H, barTop, PADDING_H + fillWidth, barTop + barHeight)
            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    PADDING_H,
                    barTop,
                    PADDING_H + fillWidth.coerceAtLeast(1f),
                    barTop,
                    fillColors,
                    null,
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRoundRect(fillRect, 4f, 4f, fillPaint)
        }
    }

    /**
     * Idle / standby placeholder artwork with emerald emblem.
     */
    fun renderPlaceholderArt(): Bitmap {
        val output = prepareScrimmedBaseArt(null)
        val canvas = Canvas(output)
        drawBorder(canvas, 0x38FFFFFF, 3.5f)

        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x241ED760
        }
        canvas.drawCircle(SIZE_PX / 2f, SIZE_PX / 2f - 28f, 108f, glowPaint)

        val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF1ED760.toInt()
        }
        canvas.drawCircle(SIZE_PX / 2f, SIZE_PX / 2f - 28f, 76f, circlePaint)

        val notePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#06130B")
            style = Paint.Style.FILL
        }
        val cx = SIZE_PX / 2f
        val cy = SIZE_PX / 2f - 28f
        val notePath = Path().apply {
            addRect(cx + 2f, cy - 42f, cx + 18f, cy + 28f, Path.Direction.CW)
            addRect(cx + 2f, cy - 42f, cx + 46f, cy - 24f, Path.Direction.CW)
        }
        canvas.drawPath(notePath, notePaint)
        canvas.drawCircle(cx - 10f, cy + 28f, 22f, notePaint)

        val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 36f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("CarLyrics", SIZE_PX / 2f, SIZE_PX - 106f, labelPaint)

        val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x99FFFFFF.toInt()
            textSize = 24f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("Putar lagu di Spotify", SIZE_PX / 2f, SIZE_PX - 66f, subPaint)

        return output
    }
}
