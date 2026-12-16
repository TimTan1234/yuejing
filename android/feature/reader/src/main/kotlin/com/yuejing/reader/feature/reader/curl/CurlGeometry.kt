package com.yuejing.reader.feature.reader.curl

import kotlin.math.hypot

internal enum class CurlCorner { TOP_RIGHT, BOTTOM_RIGHT, MIDDLE }

// Keep diagonal folds off until the corner gesture meets the frame budget.
private const val ENABLE_CORNER_CURL = false

internal fun dragCorner(y: Float, height: Int, enabled: Boolean = ENABLE_CORNER_CURL): CurlCorner = when {
    !enabled -> CurlCorner.MIDDLE
    y < height * 0.30f -> CurlCorner.TOP_RIGHT
    y > height * 0.70f -> CurlCorner.BOTTOM_RIGHT
    else -> CurlCorner.MIDDLE
}

/** Page-local geometry in pixels. Both polygons are expressed in unfolded page coordinates. */
internal class CurlGeometry(val width: Float, val height: Float) {
    init {
        require(width.isFinite() && width > 0f && height.isFinite() && height > 0f)
    }

    var foldStartX: Float = width
        private set
    var foldStartY: Float = 0f
        private set
    var foldEndX: Float = width
        private set
    var foldEndY: Float = height
        private set
    var cornerX: Float = width
        private set
    var cornerY: Float = 0f
        private set
    var progress: Float = 0f
        private set

    internal var foldNormalX: Float = 1f
        private set
    internal var foldNormalY: Float = 0f
        private set

    private val pageX = floatArrayOf(0f, width, width, 0f)
    private val pageY = floatArrayOf(0f, 0f, height, height)
    private val side = DoubleArray(4)
    private val intersectionX = FloatArray(4)
    private val intersectionY = FloatArray(4)
    private val crossesEdge = BooleanArray(4)

    fun update(corner: CurlCorner, touchX: Float, touchY: Float) {
        val anchorY = if (corner == CurlCorner.BOTTOM_RIGHT) height else 0f
        val y = if (touchY.isFinite()) touchY else anchorY
        var x = if (touchX.isNaN()) width.toDouble() else touchX.toDouble()
        var dy = y.toDouble() - anchorY
        if (x <= -width) {
            // At the animation endpoint the paper lies completely past the spine.
            cornerX = -width
            cornerY = if (corner == CurlCorner.MIDDLE) y else anchorY
            progress = 1f
            setVerticalFold(0f)
            return
        }

        if (corner == CurlCorner.MIDDLE) {
            cornerX = x.coerceAtMost(width.toDouble()).toFloat()
            cornerY = y
            val foldX = ((cornerX.toDouble() + width) / 2).toFloat()
            progress = ((width.toDouble() - cornerX) / (2.0 * width)).toFloat()
            setVerticalFold(foldX)
            return
        }

        // Radial projection preserves the direction from the fixed spine corner.
        if (!x.isFinite()) x = width.toDouble()
        val radius = hypot(x, dy)
        val projected = radius > width
        if (projected) {
            val scale = width / radius
            x *= scale
            dy *= scale
        }
        cornerX = x.toFloat()
        cornerY = (anchorY + dy).toFloat()
        progress = ((width - x) / (2.0 * width)).toFloat()

        val nx = width - x
        val ny = -dy
        if (dy == 0.0 || nx == 0.0) {
            setVerticalFold(((width + x) / 2).toFloat())
            return
        }

        val length = hypot(nx, ny)
        foldNormalX = (nx / length).toFloat()
        foldNormalY = (ny / length).toFloat()
        // The bisector passes through the spine anchor when both corners are on the same circle.
        val offset = if (projected) 0.0 else (nx * (width + x) - dy * dy) / 2
        for (i in 0..3) {
            side[i] = nx * pageX[i] + ny * (pageY[i].toDouble() - anchorY) - offset
        }
        var foundStart = false
        for (i in 0..3) {
            val next = (i + 1) % 4
            crossesEdge[i] = (side[i] < 0 && side[next] > 0) || (side[i] > 0 && side[next] < 0)
            if (crossesEdge[i]) {
                val fraction = side[i] / (side[i] - side[next])
                intersectionX[i] = (pageX[i] + fraction * (pageX[next] - pageX[i])).toFloat()
                intersectionY[i] = (pageY[i] + fraction * (pageY[next] - pageY[i])).toFloat()
            }
            if (side[i] == 0.0 || crossesEdge[i]) {
                val edgeX = if (side[i] == 0.0) pageX[i] else intersectionX[i]
                val edgeY = if (side[i] == 0.0) pageY[i] else intersectionY[i]
                if (!foundStart) {
                    foldStartX = edgeX
                    foldStartY = edgeY
                    foldEndX = edgeX
                    foldEndY = edgeY
                    foundStart = true
                } else {
                    foldEndX = edgeX
                    foldEndY = edgeY
                }
            }
        }
    }

    /** Unfolded portion of the current page. */
    fun currentPagePolygon(xs: FloatArray, ys: FloatArray): Int = when {
        progress >= 1f -> 0
        progress <= 0f -> pageRectangle(xs, ys)
        else -> clipPolygon(xs, ys, back = false)
    }

    /** Source polygon of the turned portion, before reflection about the fold. */
    fun backPolygon(xs: FloatArray, ys: FloatArray): Int = when {
        progress <= 0f -> 0
        progress >= 1f -> pageRectangle(xs, ys)
        else -> clipPolygon(xs, ys, back = true)
    }

    private fun setVerticalFold(x: Float) {
        foldStartX = x
        foldEndX = x
        foldStartY = 0f
        foldEndY = height
        foldNormalX = 1f
        foldNormalY = 0f
        for (i in 0..3) {
            side[i] = pageX[i].toDouble() - x
            crossesEdge[i] = x > 0f && x < width && pageY[i] == pageY[(i + 1) % 4]
            intersectionX[i] = x
            intersectionY[i] = pageY[i]
        }
    }

    private fun clipPolygon(xs: FloatArray, ys: FloatArray, back: Boolean): Int {
        var size = 0
        for (i in 0..3) {
            if (if (back) side[i] >= 0 else side[i] <= 0) {
                size = appendVertex(xs, ys, size, pageX[i], pageY[i])
            }
            if (crossesEdge[i]) size = appendVertex(xs, ys, size, intersectionX[i], intersectionY[i])
        }
        if (size > 1 && xs[size - 1] == xs[0] && ys[size - 1] == ys[0]) size--
        return if (size >= 3) size else 0
    }

    private fun appendVertex(xs: FloatArray, ys: FloatArray, size: Int, x: Float, y: Float): Int {
        if (size > 0 && xs[size - 1] == x && ys[size - 1] == y) return size
        xs[size] = x
        ys[size] = y
        return size + 1
    }

    private fun pageRectangle(xs: FloatArray, ys: FloatArray): Int {
        xs[0] = 0f
        ys[0] = 0f
        xs[1] = width
        ys[1] = 0f
        xs[2] = width
        ys[2] = height
        xs[3] = 0f
        ys[3] = height
        return 4
    }
}
