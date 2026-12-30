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

/**
 * Renders crisp 256x256 rounded-corner album artwork (or a sleek Midnight Cockpit emerald
 * placeholder card when no album art is available) for Android Auto's PaneTemplate image slot.
 */
object CarArtworkRenderer {

    private const val SIZE_PX = 256
    private const val CORNER_RADIUS_PX = 34f

    fun renderRoundedAlbumArt(source: Bitmap): Bitmap {
        val output = Bitmap.createBitmap(SIZE_PX, SIZE_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val rect = RectF(0f, 0f, SIZE_PX.toFloat(), SIZE_PX.toFloat())

        val shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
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
        shader.setLocalMatrix(matrix)

        val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.shader = shader
            isFilterBitmap = true
        }
        canvas.drawRoundRect(rect, CORNER_RADIUS_PX, CORNER_RADIUS_PX, imagePaint)

        // Subtle luminous glass rim
        val rimRect = RectF(1.5f, 1.5f, SIZE_PX - 1.5f, SIZE_PX - 1.5f)
        val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            color = 0x44FFFFFF
        }
        canvas.drawRoundRect(rimRect, CORNER_RADIUS_PX, CORNER_RADIUS_PX, rimPaint)

        return output
    }

    fun renderPlaceholderArt(): Bitmap {
        val output = Bitmap.createBitmap(SIZE_PX, SIZE_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val rect = RectF(0f, 0f, SIZE_PX.toFloat(), SIZE_PX.toFloat())

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f,
                0f,
                SIZE_PX.toFloat(),
                SIZE_PX.toFloat(),
                intArrayOf(0xFF142E25.toInt(), 0xFF0E1622.toInt(), 0xFF090D14.toInt()),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(rect, CORNER_RADIUS_PX, CORNER_RADIUS_PX, bgPaint)

        // Center emerald emblem circle
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x261ED760
        }
        canvas.drawCircle(SIZE_PX / 2f, SIZE_PX / 2f, 72f, glowPaint)

        val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF1ED760.toInt()
        }
        canvas.drawCircle(SIZE_PX / 2f, SIZE_PX / 2f, 52f, circlePaint)

        // Crisp music note glyph
        val notePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#07140B")
            style = Paint.Style.FILL
        }
        val notePath = Path().apply {
            // Vertical stem + top flag
            addRect(130f, 94f, 142f, 148f, Path.Direction.CW)
            addRect(130f, 94f, 162f, 107f, Path.Direction.CW)
        }
        canvas.drawPath(notePath, notePaint)
        canvas.drawCircle(120f, 148f, 16f, notePaint)

        // Subtle glass border
        val rimRect = RectF(1.5f, 1.5f, SIZE_PX - 1.5f, SIZE_PX - 1.5f)
        val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            color = 0x38FFFFFF
        }
        canvas.drawRoundRect(rimRect, CORNER_RADIUS_PX, CORNER_RADIUS_PX, rimPaint)

        return output
    }
}
