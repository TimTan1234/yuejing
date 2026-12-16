package com.yuejing.reader.feature.reader

import android.view.Choreographer
import android.view.View

object BenchProbe {
    var attached = false
    var menu = false
    var page = -1
    var offset = -1
    var chapter = -1
    var drawTime = 0L
    var commitTime = 0L

    // Register before traversal. A callback may arrive after the next frame has
    // begun, so bind each callback to its own frame and the current attempt.
    private class Attempt(var drewText: Boolean = false)
    private var current: Attempt? = null

    fun arm(view: View) {
        check(view.isHardwareAccelerated)
        drawTime = 0L
        commitTime = 0L
        val choreographer = Choreographer.getInstance()
        choreographer.postFrameCallback(object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                if (attached) return
                val frame = Attempt()
                current = frame
                view.viewTreeObserver.registerFrameCommitCallback {
                    if (frame === current && frame.drewText) commitTime = System.nanoTime()
                }
                choreographer.postFrameCallback(this)
            }
        })
    }

    fun drawn(ch: Int, index: Int, raw: Int) {
        if (!attached) {
            drawTime = System.nanoTime()
            current?.drewText = true
        }
        attached = true
        chapter = ch
        page = index
        offset = raw
    }
}
