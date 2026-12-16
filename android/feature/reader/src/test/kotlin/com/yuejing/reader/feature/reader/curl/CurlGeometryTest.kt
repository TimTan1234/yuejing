package com.yuejing.reader.feature.reader.curl

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CurlGeometryTest {
    @Test
    fun dragDefaultsToStraightFoldAcrossTheScreen() {
        for (y in listOf(0f, 160f, 500f, 840f, 1000f)) {
            assertEquals(CurlCorner.MIDDLE, dragCorner(y, 1000))
        }
    }

    @Test
    fun enabledCornerFoldsKeepTheCenterAndBoundariesStraight() {
        assertEquals(CurlCorner.TOP_RIGHT, dragCorner(160f, 1000, enabled = true))
        assertEquals(CurlCorner.MIDDLE, dragCorner(300f, 1000, enabled = true))
        assertEquals(CurlCorner.MIDDLE, dragCorner(700f, 1000, enabled = true))
        assertEquals(CurlCorner.BOTTOM_RIGHT, dragCorner(840f, 1000, enabled = true))
    }

    @Test
    fun bothFoldEndsStayOnThePageEdgesForEveryCorner() {
        val geometry = CurlGeometry(width, height)
        val touches = listOf(1_000f to 800f, 875f to 100f, 750f to 1_320f, 480f to 800f, 0f to 700f, -500f to 300f)
        for (corner in CurlCorner.entries) {
            for ((x, y) in touches) {
                geometry.update(corner, x, y)
                assertOnEdge(geometry.foldStartX, geometry.foldStartY)
                assertOnEdge(geometry.foldEndX, geometry.foldEndY)
                assertTrue(
                    geometry.foldStartX != geometry.foldEndX || geometry.foldStartY != geometry.foldEndY,
                    "Fold collapsed for $corner at ($x, $y)",
                )
            }
        }
    }

    @Test
    fun tiltedFoldClipsATriangleAtTheRightEdgeOrATrapezoidAtTheOppositeEdge() {
        val geometry = CurlGeometry(width, height)
        for (corner in listOf(CurlCorner.TOP_RIGHT, CurlCorner.BOTTOM_RIGHT)) {
            val top = corner == CurlCorner.TOP_RIGHT
            geometry.update(corner, 750f, if (top) 300f else height - 300f)
            val foldPoints = listOf(geometry.foldStartX to geometry.foldStartY, geometry.foldEndX to geometry.foldEndY)
            assertTrue(foldPoints.any { (x, y) -> x == width && y > 0f && y < height })
            assertPartition(geometry, currentCount = 5, backCount = 3)

            geometry.update(corner, 750f, if (top) 10f else height - 10f)
            val oppositeY = if (top) height else 0f
            assertTrue(geometry.foldStartY == oppositeY || geometry.foldEndY == oppositeY)
            assertTrue(geometry.foldStartX < width && geometry.foldEndX < width)
            assertPartition(geometry, currentCount = 4, backCount = 4)
        }
    }

    @Test
    fun allThreeCornersPartitionThePageToWithinOneSquarePixel() {
        val geometry = CurlGeometry(1_272f, 2_800f)
        for (corner in CurlCorner.entries) {
            for (column in -50..50) {
                for (row in 0..20) {
                    geometry.update(corner, geometry.width * column / 50f, geometry.height * row / 20f)
                    assertPartition(geometry)
                }
            }
        }
    }

    @Test
    fun middleFoldIsVerticalAndTheBackIsAsWideAsTheTurn() {
        val geometry = CurlGeometry(width, height)
        val xs = FloatArray(6)
        val ys = FloatArray(6)
        for (x in listOf(900f, 500f, 0f, -500f, -900f)) {
            geometry.update(CurlCorner.MIDDLE, x, height / 2f)
            val foldX = (width + x) / 2f
            assertEquals(foldX, geometry.foldStartX)
            assertEquals(foldX, geometry.foldEndX)
            assertEquals(0f, geometry.foldStartY)
            assertEquals(height, geometry.foldEndY)
            assertEquals(4, geometry.backPolygon(xs, ys))
            assertEquals(width - foldX, (0..3).maxOf { xs[it] } - (0..3).minOf { xs[it] })
            assertEquals((width - x) / (2f * width), geometry.progress)
            assertPartition(geometry, currentCount = 4, backCount = 4)
        }
    }

    @Test
    fun originalCornerReflectsToTheConstrainedFingerPosition() {
        val geometry = CurlGeometry(width, height)
        for (corner in listOf(CurlCorner.TOP_RIGHT, CurlCorner.BOTTOM_RIGHT)) {
            val anchorY = if (corner == CurlCorner.TOP_RIGHT) 0f else height
            val direction = if (corner == CurlCorner.TOP_RIGHT) 1f else -1f
            for ((touchX, rise) in listOf(500f to 200f, 800f to 800f, -750f to 900f, -800f to 100f)) {
                val touchY = anchorY + direction * rise
                val distance = hypot(touchX.toDouble(), rise.toDouble())
                val scale = minOf(1.0, width / distance)
                assertCornerReflection(
                    geometry, corner, touchX, touchY, anchorY,
                    expectedX = touchX * scale,
                    expectedY = anchorY + direction * rise * scale,
                )
            }
        }
        assertCornerReflection(
            geometry, CurlCorner.MIDDLE, -300f, height / 2f, height / 2f,
            expectedX = -300.0,
            expectedY = height / 2.0,
        )
    }

    @Test
    fun exactlyOneWidthLeftOfThePageCompletesTheTurnForAllCorners() {
        val geometry = CurlGeometry(width, height)
        for (corner in CurlCorner.entries) {
            geometry.update(corner, 0f, height / 2f)
            assertEquals(0.5f, geometry.progress)
            assertTrue(geometry.currentPagePolygon(FloatArray(6), FloatArray(6)) > 0)

            geometry.update(corner, -width, height / 2f)
            assertEquals(-width, geometry.cornerX)
            assertEquals(1f, geometry.progress)
            assertEquals(0f, geometry.foldStartX)
            assertEquals(0f, geometry.foldEndX)
            assertPartition(geometry, currentCount = 0, backCount = 4)
        }
    }

    @Test
    fun horizontalTouchBeyondEitherEndStaysWithinTheTurnRange() {
        val geometry = CurlGeometry(width, height)
        for (corner in CurlCorner.entries) {
            val y = if (corner == CurlCorner.BOTTOM_RIGHT) height else 0f
            geometry.update(corner, width + 100f, y)
            assertEquals(width, geometry.cornerX)
            assertEquals(0f, geometry.progress)
            assertPartition(geometry, currentCount = 4, backCount = 0)

            geometry.update(corner, -width - 100f, y)
            assertEquals(-width, geometry.cornerX)
            assertEquals(1f, geometry.progress)
            assertPartition(geometry, currentCount = 0, backCount = 4)
        }
    }

    @Test
    fun progressIsMonotonicAcrossTheFullHorizontalTravel() {
        val geometry = CurlGeometry(width, height)
        for (corner in CurlCorner.entries) {
            val touchY = when (corner) {
                CurlCorner.TOP_RIGHT -> 300f
                CurlCorner.BOTTOM_RIGHT -> height - 300f
                CurlCorner.MIDDLE -> height / 2f
            }
            var previous = -1f
            for (column in 20 downTo -20) {
                geometry.update(corner, width * column / 20f, touchY)
                assertTrue(geometry.progress > previous, "$corner at column $column")
                previous = geometry.progress
            }
            assertEquals(1f, previous)
            for (column in -19..20) {
                geometry.update(corner, width * column / 20f, touchY)
                assertTrue(geometry.progress < previous, "$corner at column $column")
                previous = geometry.progress
            }
        }
    }

    private fun assertCornerReflection(
        geometry: CurlGeometry,
        corner: CurlCorner,
        touchX: Float,
        touchY: Float,
        anchorY: Float,
        expectedX: Double,
        expectedY: Double,
    ) {
        geometry.update(corner, touchX, touchY)
        assertEquals(expectedX, geometry.cornerX.toDouble(), 0.001)
        assertEquals(expectedY, geometry.cornerY.toDouble(), 0.001)

        val tx = (geometry.foldEndX - geometry.foldStartX).toDouble()
        val ty = (geometry.foldEndY - geometry.foldStartY).toDouble()
        val length = hypot(tx, ty)
        val nx = ty / length
        val ny = -tx / length
        val distance = nx * (width - geometry.foldStartX) + ny * (anchorY - geometry.foldStartY)
        assertEquals(expectedX, width - 2 * nx * distance, 0.001)
        assertEquals(expectedY, anchorY - 2 * ny * distance, 0.001)
    }

    private fun assertOnEdge(x: Float, y: Float) {
        assertTrue(x in 0f..width && y in 0f..height)
        assertTrue(x == 0f || x == width || y == 0f || y == height, "Point ($x, $y) is not on a page edge")
    }

    private fun assertPartition(geometry: CurlGeometry, currentCount: Int? = null, backCount: Int? = null) {
        val xs = FloatArray(6)
        val ys = FloatArray(6)
        val front = geometry.currentPagePolygon(xs, ys)
        if (currentCount != null) assertEquals(currentCount, front)
        val frontArea = area(xs, ys, front, geometry)
        val back = geometry.backPolygon(xs, ys)
        if (backCount != null) assertEquals(backCount, back)
        val backArea = area(xs, ys, back, geometry)
        assertTrue(abs(frontArea + backArea - (geometry.width.toDouble() * geometry.height)) < 1.0)
    }

    private fun area(xs: FloatArray, ys: FloatArray, count: Int, geometry: CurlGeometry): Double {
        assertTrue(count == 0 || count in 3..6)
        var sum = 0.0
        for (index in 0 until count) {
            val next = (index + 1) % count
            assertTrue(xs[index] in 0f..geometry.width && ys[index] in 0f..geometry.height)
            assertTrue(xs[index] != xs[next] || ys[index] != ys[next], "Duplicate polygon vertices")
            sum += xs[index].toDouble() * ys[next] - xs[next].toDouble() * ys[index]
        }
        if (count > 0) assertTrue(sum != 0.0, "Degenerate polygon")
        return abs(sum) / 2.0
    }

    private companion object {
        const val width = 1_000f
        const val height = 1_600f
    }
}
