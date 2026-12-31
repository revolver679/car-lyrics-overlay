package com.carlyrics.overlay.auto

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils

/**
 * Renders a high-contrast 512x512 big-font synchronized lyrics card directly onto a frosted
 * dark-scrim version of the Spotify album art for Android Auto's large Album Art slot.
 */
object CarArtworkRenderer {

    private const val SIZE_PX = 512
    private const val CORNER_RADIUS_PX = 42f
    private const val PADDING_H = 38f

    /**
     * Pre-renders the dimmed/scrimmed 512x512 base canvas once per track so per-line lyric
     * updates only draw typography onto a fast bitmap copy.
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

            // Frosted dark gradient scrim over album art so white lyrics stay razor-sharp in daylight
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

        // Subtle luminous glass border
        val rimRect = RectF(2f, 2f, SIZE_PX - 2f, SIZE_PX - 2f)
        val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3.5f
            color = 0x3DFFFFFF
        }
        canvas.drawRoundRect(rimRect, CORNER_RADIUS_PX, CORNER_RADIUS_PX, rimPaint)

        return output
    }

    /**
     * Renders big, bold synchronized lyrics onto [baseArt] with emerald track header,
     * auto-sized active lyric line, next lyric preview, and subtle bottom progress bar.
     */
    fun renderLyricCard(
        baseArt: Bitmap,
        trackHeader: String,
        activeLyric: String,
        nextLyric: String,
        progressFraction: Float
    ): Bitmap {
        val output = baseArt.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(output)
        val contentWidth = (SIZE_PX - PADDING_H * 2).toInt()

        // 1. Emerald Track Header at top
        val headerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF1ED760.toInt()
            textSize = 26f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val ellipsizedHeader = TextUtils.ellipsize(
            "♪ $trackHeader",
            headerPaint,
            contentWidth.toFloat(),
            TextUtils.TruncateAt.END
        )
        canvas.drawText(ellipsizedHeader.toString(), PADDING_H, 66f, headerPaint)

        // Subtle top divider
        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x22FFFFFF
            strokeWidth = 2f
        }
        canvas.drawLine(PADDING_H, 86f, SIZE_PX - PADDING_H, 86f, dividerPaint)

        // 2. Active Lyric Line (auto-scaled large bold white text)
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
        val activeLayout = StaticLayout.Builder
            .obtain(activeLyric, 0, activeLyric.length, activePaint, contentWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(6f, 1.0f)
            .setMaxLines(4)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()

        // 3. Next Lyric Preview (softer translucent white underneath)
        val nextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xA8FFFFFF.toInt()
            textSize = 28f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        }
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

        // Vertically center the active + next lyric block between top divider (92) and progress bar (464)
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

        // 4. Subtle Emerald Progress Bar at bottom
        val barTop = SIZE_PX - 38f
        val barHeight = 7f
        val trackRect = RectF(PADDING_H, barTop, SIZE_PX - PADDING_H, barTop + barHeight)
        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x29FFFFFF
        }
        canvas.drawRoundRect(trackRect, 4f, 4f, trackPaint)

        val clampedProgress = progressFraction.coerceIn(0f, 1f)
        if (clampedProgress > 0f) {
            val fillWidth = (SIZE_PX - PADDING_H * 2) * clampedProgress
            val fillRect = RectF(PADDING_H, barTop, PADDING_H + fillWidth, barTop + barHeight)
            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFF1ED760.toInt()
            }
            canvas.drawRoundRect(fillRect, 4f, 4f, fillPaint)
        }

        return output
    }

    /**
     * Idle / standby placeholder artwork with emerald emblem.
     */
    fun renderPlaceholderArt(): Bitmap {
        val output = prepareScrimmedBaseArt(null)
        val canvas = Canvas(output)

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
