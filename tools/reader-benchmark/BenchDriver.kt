package com.yuejing.reader

import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.FrameMetrics
import android.view.MotionEvent
import androidx.lifecycle.lifecycleScope
import com.yuejing.reader.core.model.PageTurnMode
import com.yuejing.reader.feature.reader.BenchProbe as Probe
import java.io.File
import kotlinx.coroutines.*
import java.util.concurrent.ConcurrentLinkedQueue

/** Only compiled in the isolated build produced by stage.py. */
internal class BenchDriver(private val activity: MainActivity) {
    private val window = activity.window
    private val decor get() = window.decorView
    private data class Frame(val vsync: Long, val elapsed: Long, val budget: Long, val lost: Int)
    private val frames = ConcurrentLinkedQueue<Frame>()
    private val logFile by lazy {
        File(activity.getExternalFilesDir(null), "bench-${android.os.Process.myPid()}.txt")
    }
    private fun log(line: String) { logFile.appendText(line + "\n") }

    fun start() {
        val task = activity.intent.getStringExtra("bench") ?: return
        val worker = HandlerThread("TestFrames").apply { start() }
        val listener = android.view.Window.OnFrameMetricsAvailableListener { _, f, lost ->
            val vsync = f.getMetric(FrameMetrics.VSYNC_TIMESTAMP)
            val duration = f.getMetric(FrameMetrics.TOTAL_DURATION)
            frames.add(Frame(vsync, duration, f.getMetric(FrameMetrics.DEADLINE), lost))
        }
        window.addOnFrameMetricsAvailableListener(listener, Handler(worker.looper))
        activity.lifecycleScope.launch {
            try {
                delay(1100)
                check(activity.packageName == "com.yuejing.reader.perftest" && activity.hasWindowFocus())
                log("start $task ${decor.width}x${decor.height} ${decor.display.refreshRate}")
                when (task) {
                    "seed" -> seed()
                    "cold" -> open(1)
                    "suite" -> {
                        repeat(30) {
                            open(it + 1)
                            if (it < 29) {
                                delay(290)
                                activity.onBackPressedDispatcher.onBackPressed()
                                delay(460)
                                check(!Probe.attached)
                            }
                        }
                        delay(700)
                        measure("menu") {
                            repeat(40) {
                                tap(.5f, .5f)
                                delay(350)
                                check(Probe.menu == (it % 2 == 0))
                            }
                        }
                        measure("middle") { repeat(100) { drag(.50f) } }
                        measure("corner") { repeat(100) { drag(if (it % 2 == 0) .84f else .16f) } }
                    }
                }
                log("done $task")
            } catch (e: Exception) {
                log("failed $task ${e.javaClass.simpleName} page=${Probe.page} menu=${Probe.menu}")
            } finally {
                window.removeOnFrameMetricsAvailableListener(listener)
                worker.quitSafely()
            }
        }
    }

    private suspend fun seed() {
        activity.prefs.update { it.copy(pageTurnMode = PageTurnMode.CURL) }
        val file = File(activity.cacheDir, "ReaderBench.txt")
        withContext(Dispatchers.IO) {
            file.bufferedWriter().use { out ->
                out.appendLine("第一章 雨后的渡口")
                repeat(1700) { out.appendLine("第${it + 1}段。山谷中飘着薄雾，清晨的木桥还留着昨夜的雨水。小船穿过桥洞，向着河口的灯塔缓缓驶去。") }
            }
        }
        activity.importer.import(listOf(android.net.Uri.fromFile(file)))
        delay(900)
        tap(.16f, .51f)
        withTimeout(6000) { while (!Probe.attached) delay(16) }
        delay(900)
        log("seeded ${Probe.chapter} ${Probe.page} ${Probe.offset}")
    }

    private suspend fun open(index: Int) {
        check(!Probe.attached)
        Probe.arm(decor)
        val start = System.nanoTime()
        tap(.83f, .224f)
        withTimeout(4000) { while (Probe.commitTime == 0L) delay(10) }
        check(Probe.drawTime > start && Probe.commitTime >= Probe.drawTime)
        log("read $index ${Probe.drawTime - start} ${Probe.commitTime - start} ${Probe.chapter} ${Probe.page} ${Probe.offset}")
        delay(100)
    }

    private suspend fun measure(name: String, block: suspend () -> Unit) {
        val start = System.nanoTime()
        block()
        val end = System.nanoTime()
        delay(220)
        val sample = frames.filter { it.vsync in start..end }
        val hz = decor.display.refreshRate
        val limit = (1e9 / hz).toLong()
        val sorted = sample.map { it.elapsed }.sorted()
        log("frames $name $hz ${sample.size} ${sample.count { it.elapsed > limit }} " +
            "${sample.count { it.budget > 0 && it.elapsed > it.budget }} ${sample.sumOf { it.lost }} " +
            "${sorted[(sorted.size * 95 - 1) / 100]} ${sorted.last()}")
    }

    private fun send(time: Long, action: Int, x: Float, y: Float) {
        check(activity.hasWindowFocus())
        val e = MotionEvent.obtain(time, SystemClock.uptimeMillis(), action, decor.width * x, decor.height * y, 0)
        e.source = android.view.InputDevice.SOURCE_TOUCHSCREEN
        try { activity.dispatchTouchEvent(e) } finally { e.recycle() }
    }

    private fun tap(x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        send(now, MotionEvent.ACTION_DOWN, x, y)
        send(now, MotionEvent.ACTION_UP, x, y)
    }

    private suspend fun drag(y: Float) {
        val page = Probe.page
        val now = SystemClock.uptimeMillis()
        send(now, MotionEvent.ACTION_DOWN, .90f, y)
        for (i in 1..8) {
            delay(16)
            send(now, MotionEvent.ACTION_MOVE, .90f - .08f * i, y)
        }
        send(now, MotionEvent.ACTION_UP, .26f, y)
        withTimeout(1600) { while (Probe.page == page) delay(12) }
        check(Probe.page == page + 1)
        delay(75)
    }
}
