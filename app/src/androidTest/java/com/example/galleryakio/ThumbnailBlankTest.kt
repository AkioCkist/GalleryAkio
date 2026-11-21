package com.example.galleryakio

import android.util.Log
import android.util.Size
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import coil3.BitmapImage
import coil3.SingletonImageLoader
import coil3.executeBlocking
import coil3.request.CachePolicy
import coil3.request.ErrorResult
import coil3.size.Scale
import com.example.galleryakio.data.MediaRepository
import com.example.galleryakio.ui.components.thumbnailRequest
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Loads the grid thumbnail of every item in the library, the way the grid does, and logs
 * each one that comes back empty, with why. Needs media permission already granted.
 * Instrumentation argument `days` limits it to the newest days (default 60).
 */
@RunWith(AndroidJUnit4::class)
class ThumbnailBlankTest {
    @Test
    fun logBlankThumbnails() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val days = InstrumentationRegistry.getArguments().getString("days")?.toLongOrNull() ?: 60
        val since = System.currentTimeMillis() - days * 86_400_000L
        val loader = SingletonImageLoader.get(context)
        val items = runBlocking { MediaRepository(context).loadAll() }.filter { it.dateTaken >= since }
        var blank = 0
        for (item in items) {
            val request = thumbnailRequest(context, item, 512).scale(Scale.FILL)
                .memoryCachePolicy(CachePolicy.DISABLED).build()
            val result = loader.executeBlocking(request)
            val bitmap = (result.image as? BitmapImage)?.bitmap
            val empty = bitmap != null && looksEmpty(bitmap)
            if (bitmap == null || empty) {
                blank++
                val error = (result as? ErrorResult)?.throwable
                val direct = runCatching { context.contentResolver.loadThumbnail(item.uri, Size(512, 512), null) }
                    .fold({ "${it.width}x${it.height}" }, { "${it.javaClass.simpleName}: ${it.message}" })
                Log.w(
                    "ThumbBlank",
                    "id=${item.id} ${item.mimeType} ${item.width}x${item.height} name=${item.displayName} " +
                        "bitmap=${bitmap?.let { "${it.width}x${it.height} ${it.config} empty=$empty" }} " +
                        "error=$error loadThumbnail=$direct",
                    error,
                )
            }
        }
        Log.i("ThumbBlank", "checked ${items.size}, blank $blank")
    }

    /** True when every sampled pixel is transparent or all the same color. */
    private fun looksEmpty(source: android.graphics.Bitmap): Boolean {
        val bitmap = if (source.config == android.graphics.Bitmap.Config.HARDWARE) source.copy(android.graphics.Bitmap.Config.ARGB_8888, false) else source
        val first = bitmap.getPixel(0, 0)
        var transparent = true
        var uniform = true
        for (y in 0 until bitmap.height step maxOf(1, bitmap.height / 24)) {
            for (x in 0 until bitmap.width step maxOf(1, bitmap.width / 24)) {
                val p = bitmap.getPixel(x, y)
                if (android.graphics.Color.alpha(p) != 0) transparent = false
                if (p != first) uniform = false
            }
        }
        return transparent || uniform
    }

    /** Like a fling: every tile asked for at once, most cancelled soon after, a few kept. */
    @Test
    fun logBlankThumbnailsUnderLoad() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val days = InstrumentationRegistry.getArguments().getString("days")?.toLongOrNull() ?: 60
        val since = System.currentTimeMillis() - days * 86_400_000L
        val loader = SingletonImageLoader.get(context)
        loader.memoryCache?.clear()
        val items = runBlocking { MediaRepository(context).loadAll() }.filter { it.dateTaken >= since }
        val errors = java.util.concurrent.ConcurrentLinkedQueue<String>()
        val done = java.util.concurrent.CountDownLatch(items.size)
        val disposables = items.mapIndexed { i, item ->
            val request = thumbnailRequest(context, item, 512)
                .listener(
                    onError = { _, e ->
                        errors += "id=${item.id} ${item.mimeType} ${item.displayName}: ${e.throwable}"
                        Log.w("ThumbBlank", "load error id=${item.id}", e.throwable)
                        done.countDown()
                    },
                    onSuccess = { _, _ -> done.countDown() },
                    onCancel = { done.countDown() },
                )
                .build()
            loader.enqueue(request).also { if (i % 4 != 0) Thread.sleep(2) }
        }
        disposables.forEachIndexed { i, d -> if (i % 4 != 0) d.dispose() }
        done.await(120, java.util.concurrent.TimeUnit.SECONDS)
        errors.forEach { Log.w("ThumbBlank", it) }
        Log.i("ThumbBlank", "under load: ${items.size} items, ${errors.size} errors")
    }
}
