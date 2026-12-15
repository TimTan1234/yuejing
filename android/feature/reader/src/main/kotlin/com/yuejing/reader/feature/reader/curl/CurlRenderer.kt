package com.yuejing.reader.feature.reader.curl

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader

/** Draws from the view's existing full-page bitmaps. All drawing objects belong to this renderer. */
internal class CurlRenderer(density: Float) {
    private val xs = FloatArray(6)
    private val ys = FloatArray(6)
    private val currentPath = Path()
    private val backPath = Path()
    private val reflection = Matrix()
    private val shadowTransform = Matrix()
    private val matrixValues = FloatArray(9).apply { this[8] = 1f }

    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val nextShadowWidth = (24f * density).coerceAtLeast(1f)
    private val edgeShadowWidth = (14f * density).coerceAtLeast(1f)
    private val maxEdgeBow = 12f * density
    private val nextShadowPaint = Paint().apply {
        shader = LinearGradient(0f, 0f, nextShadowWidth, 0f, 0x72000000, Color.TRANSPARENT, Shader.TileMode.CLAMP)
    }
    // Shadow the lifted free edge casts on the still-flat part of the page.
    private val edgeShadowPaint = Paint().apply {
        shader = LinearGradient(0f, 0f, -edgeShadowWidth, 0f, 0x48000000, Color.TRANSPARENT, Shader.TileMode.CLAMP)
    }

    // Light across the back, in fold-local units: x = -1 is the free edge, x = 0 the crease.
    // Dim at the edge, brightest just before the crease, then rolling off over it like a bent sheet.
    private val backLightPaint = Paint().apply {
        shader = LinearGradient(
            -1f, 0f, 0f, 0f,
            intArrayOf(0x38000000, 0x0affffff, 0x30ffffff, 0x14ffffff),
            floatArrayOf(0f, 0.3f, 0.85f, 1f),
            Shader.TileMode.CLAMP,
        )
    }

    fun draw(canvas: Canvas, current: Bitmap, under: Bitmap, geometry: CurlGeometry, backgroundArgb: Int) {
        val progress = geometry.progress
        if (progress <= 0f) {
            canvas.drawBitmap(current, 0f, 0f, bitmapPaint)
            return
        }
        canvas.drawBitmap(under, 0f, 0f, bitmapPaint)
        if (progress >= 1f) return

        val sx = geometry.foldStartX
        val sy = geometry.foldStartY
        val nx = geometry.foldNormalX
        val ny = geometry.foldNormalY
        val twiceOffset = 2f * (nx * sx + ny * sy)
        val skew = -2f * nx * ny
        setTransform(reflection, 1f - 2f * nx * nx, skew, nx * twiceOffset, skew, 1f - 2f * ny * ny, ny * twiceOffset)
        setTransform(shadowTransform, nx, -ny, sx, ny, nx, sy)

        val strength = minOf(1f, progress * 8f, (1f - progress) * 5f)
        val shadowAlpha = (255f * strength).toInt()
        val span = geometry.width + geometry.height
        val pageSave = canvas.save()
        canvas.clipRect(0f, 0f, geometry.width, geometry.height)
        nextShadowPaint.alpha = shadowAlpha
        drawShadow(canvas, 0f, nextShadowWidth, span, nextShadowPaint)

        val frontCount = geometry.currentPagePolygon(xs, ys)
        if (frontCount > 0) {
            currentPath.rewind()
            currentPath.moveTo(xs[0], ys[0])
            for (index in 1 until frontCount) currentPath.lineTo(xs[index], ys[index])
            currentPath.close()
            val frontSave = canvas.save()
            canvas.clipPath(currentPath)
            canvas.drawBitmap(current, 0f, 0f, bitmapPaint)
            canvas.restoreToCount(frontSave)
        }

        // Distance from the crease to the free edge of the turned paper.
        val backDepth = maxOf(1f, nx * (sx - geometry.cornerX) + ny * (sy - geometry.cornerY))
        edgeShadowPaint.alpha = shadowAlpha
        drawShadow(canvas, -backDepth - edgeShadowWidth, -backDepth, span, edgeShadowPaint)

        val backCount = geometry.backPolygon(xs, ys)
        if (backCount > 0) {
            buildBackPath(backCount, geometry, strength)
            val backSave = canvas.save()
            canvas.clipPath(backPath)
            canvas.drawBitmap(current, reflection, bitmapPaint)
            // Text shows through faintly, as on the back of a thin sheet.
            canvas.drawColor((backgroundArgb and 0x00ffffff) or 0xcc000000.toInt())
            backLightPaint.alpha = shadowAlpha
            canvas.concat(shadowTransform)
            canvas.scale(backDepth, 1f)
            canvas.drawRect(-1f, -span, 0f, span, backLightPaint)
            canvas.restoreToCount(backSave)
        }
        canvas.restoreToCount(pageSave)
    }

    private fun buildBackPath(count: Int, geometry: CurlGeometry, strength: Float) {
        backPath.rewind()
        backPath.moveTo(xs[0], ys[0])
        for (index in 1 until count) {
            val y = ys[index]
            if (geometry.foldNormalY != 0f && xs[index - 1] == geometry.width && xs[index] == geometry.width) {
                // Bow only the free edge; its endpoints, including the dragged corner, still follow the reflection.
                val middleY = (ys[index - 1] + y) / 2f
                val distance = (geometry.width - geometry.foldStartX) * geometry.foldNormalX +
                    (middleY - geometry.foldStartY) * geometry.foldNormalY
                val bow = minOf(maxEdgeBow * strength, distance.coerceAtLeast(0f) * 0.3f)
                backPath.quadTo(geometry.width - bow, middleY, xs[index], y)
            } else {
                backPath.lineTo(xs[index], y)
            }
        }
        backPath.close()
        backPath.transform(reflection)
    }

    private fun drawShadow(canvas: Canvas, left: Float, right: Float, span: Float, paint: Paint) {
        val save = canvas.save()
        canvas.concat(shadowTransform)
        canvas.drawRect(left, -span, right, span, paint)
        canvas.restoreToCount(save)
    }

    private fun setTransform(matrix: Matrix, a: Float, b: Float, x: Float, c: Float, d: Float, y: Float) {
        matrixValues[0] = a
        matrixValues[1] = b
        matrixValues[2] = x
        matrixValues[3] = c
        matrixValues[4] = d
        matrixValues[5] = y
        matrix.setValues(matrixValues)
    }
}
