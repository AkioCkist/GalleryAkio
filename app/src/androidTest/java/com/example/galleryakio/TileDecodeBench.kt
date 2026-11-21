package com.example.galleryakio

import android.content.ContentUris
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.net.Uri
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Times region decoding of the biggest JPEG and HEIC on the phone, no UI: one decoder against a
 * pool, and tile sizes. Read with `adb logcat -s TileBench`. Needs media permission already granted.
 */
@RunWith(AndroidJUnit4::class)
class TileDecodeBench {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun biggest(where: String): Uri? {
        val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        return context.contentResolver.query(collection, arrayOf(MediaStore.MediaColumns._ID), where, null, "${MediaStore.MediaColumns.WIDTH} DESC")?.use { c ->
            if (c.moveToFirst()) ContentUris.withAppendedId(collection, c.getLong(0)) else null
        }
    }

    @Suppress("DEPRECATION")
    private fun open(uri: Uri): BitmapRegionDecoder {
        val file = context.contentResolver.openFileDescriptor(uri, "r")!!
        return BitmapRegionDecoder.newInstance(file.fileDescriptor, false)!!
    }

    /** Tiles of [tile] px at [sample] around the centre, covering about a 3x zoomed screen plus one ring. */
    private fun block(w: Int, h: Int, tile: Int, sample: Int, columns: Int, rows: Int): List<Rect> {
        val size = tile * sample
        val c0 = (w / 2 / size - columns / 2).coerceAtLeast(0)
        val r0 = (h / 2 / size - rows / 2).coerceAtLeast(0)
        return (r0 until r0 + rows).flatMap { r -> (c0 until c0 + columns).map { c -> Rect(c * size, r * size, minOf((c + 1) * size, w), minOf((r + 1) * size, h)) } }
            .filter { it.left < w && it.top < h }
    }

    private fun run(label: String, uri: Uri, rects: List<Rect>, sample: Int, threads: Int) {
        val decoders = List(threads) { open(uri) }
        // A decoder's first call sets it up (HEIC: hundreds of ms); time warm decoders only.
        decoders.forEach { it.decodeRegion(Rect(0, 0, 16, 16), BitmapFactory.Options()) }
        val pool = Executors.newFixedThreadPool(threads)
        val next = AtomicInteger()
        val first = AtomicInteger(-1)
        val times = java.util.Collections.synchronizedList(ArrayList<String>())
        val start = SystemClock.elapsedRealtime()
        val jobs = decoders.map { decoder ->
            pool.submit {
                val options = BitmapFactory.Options().apply { inSampleSize = sample }
                while (true) {
                    val i = next.getAndIncrement()
                    if (i >= rects.size) break
                    val t = SystemClock.elapsedRealtime()
                    decoder.decodeRegion(rects[i], options)
                    if (rects.size <= 40) times.add("${rects[i].left / 512},${rects[i].top / 512}:${SystemClock.elapsedRealtime() - t}")
                    first.compareAndSet(-1, (SystemClock.elapsedRealtime() - start).toInt())
                }
            }
        }
        jobs.forEach { it.get() }
        val total = SystemClock.elapsedRealtime() - start
        pool.shutdown()
        decoders.forEach { it.recycle() }
        Log.i(TAG, "$label: ${rects.size} tiles sample $sample on $threads thread(s): first ${first.get()} ms, all $total ms ${times.joinToString(" ")}")
    }

    private fun bench(name: String, uri: Uri) {
        val t0 = SystemClock.elapsedRealtime()
        val probe = open(uri)
        val opened = SystemClock.elapsedRealtime() - t0
        val w = probe.width
        val h = probe.height
        probe.recycle()
        Log.i(TAG, "$name ${w}x$h: newInstance $opened ms")
        // Warm up file cache and code.
        run("$name warmup", uri, block(w, h, 512, 1, 2, 2), 1, 1)
        val fit = minOf(1080f / w, 2340f / h)
        var baseSample = 1
        while (baseSample * 2 * fit <= 1f) baseSample *= 2
        val base = block(w, h, 512, baseSample, 64, 64)
        run("$name base level tiles", uri, base, baseSample, 1)
        run("$name base level one call", uri, listOf(Rect(0, 0, w, h)), baseSample, 1)
        val tiles = block(w, h, 512, 1, 5, 7)
        val cx = tiles.sumOf { it.centerX() } / tiles.size.toFloat()
        val cy = tiles.sumOf { it.centerY() } / tiles.size.toFloat()
        run("$name 512 row by row", uri, tiles, 1, 1)
        run("$name 512 bottom up", uri, tiles.reversed(), 1, 1)
        run("$name 512 centre first", uri, tiles.sortedBy { (it.centerX() - cx) * (it.centerX() - cx) + (it.centerY() - cy) * (it.centerY() - cy) }, 1, 1)
        run("$name 512 column by column", uri, tiles.sortedWith(compareBy({ it.left }, { it.top })), 1, 1)
        val bands = tiles.groupBy { it.top }.values.map { row -> Rect(row.minOf { it.left }, row[0].top, row.maxOf { it.right }, row[0].bottom) }
        run("$name 512 bands", uri, bands, 1, 1)
    }

    @Test
    fun timeRegionDecoding() {
        biggest("${MediaStore.MediaColumns.MIME_TYPE} = 'image/jpeg'")?.let { bench("JPEG", it) }
        biggest("${MediaStore.MediaColumns.MIME_TYPE} IN ('image/heic', 'image/heif')")?.let { bench("HEIC", it) }
    }

    private companion object {
        const val TAG = "TileBench"
    }
}
