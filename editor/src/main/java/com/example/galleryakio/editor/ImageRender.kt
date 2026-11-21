package com.example.galleryakio.editor

import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.Manifest
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import coil3.BitmapImage
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.request.maxBitmapSize
import coil3.size.Precision
import coil3.size.Size
import android.util.Log
import com.google.android.gms.common.api.OptionalModuleApi
import com.google.android.gms.common.moduleinstall.InstallStatusListener
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate
import com.google.android.gms.tasks.Tasks
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import jp.co.cyberagent.android.gpuimage.GPUImage
import jp.co.cyberagent.android.gpuimage.filter.GPUImageFilter
import jp.co.cyberagent.android.gpuimage.filter.GPUImageFilterGroup
import jp.co.cyberagent.android.gpuimage.filter.GPUImageSharpenFilter
import jp.co.cyberagent.android.gpuimage.filter.GPUImageVignetteFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

/** Longer side of the copy that previews work on: sharp on a phone, ~1/5 of a 12 MP photo's pixels. */
internal const val PROXY_SIDE = 1600

internal enum class ImageFormat(val label: String, val mime: String, val extension: String, val hasQuality: Boolean) {
    JPEG("JPEG", "image/jpeg", "jpg", true),
    PNG("PNG", "image/png", "png", false),
    WEBP("WebP", "image/webp", "webp", true),
    WEBP_LOSSLESS("WebP lossless", "image/webp", "webp", false),
}

/** Software bitmap of the image the right way up (Coil applies EXIF), at most [maxSide] if given. */
internal suspend fun loadBitmap(context: Context, uri: Uri, maxSide: Int?): Bitmap {
    val request = ImageRequest.Builder(context)
        .data(uri)
        .allowHardware(false)
        .memoryCachePolicy(CachePolicy.DISABLED)
        .diskCachePolicy(CachePolicy.DISABLED)
        .apply {
            // Coil caps bitmaps at 4096 px unless told otherwise, which shrank 48 and 50 MP photos.
            if (maxSide != null) size(maxSide, maxSide).precision(Precision.INEXACT) else size(Size.ORIGINAL).maxBitmapSize(Size.ORIGINAL)
        }
        .build()
    val result = SingletonImageLoader.get(context).execute(request)
    return ((result as? SuccessResult)?.image as? BitmapImage)?.bitmap ?: throw IllegalStateException("Couldn't read the image")
}

/** Turn and flip only: what the crop tool shows. */
internal fun Bitmap.oriented(recipe: EditRecipe): Bitmap {
    if (recipe.turns == 0 && !recipe.flipped) return this
    val matrix = Matrix().apply {
        postRotate(90f * recipe.turns)
        if (recipe.flipped) postScale(-1f, 1f)
    }
    return Bitmap.createBitmap(this, 0, 0, width, height, matrix, true)
}

internal fun Bitmap.cropped(crop: CropFraction): Bitmap {
    if (crop.isFull) return this
    val x = (crop.left * width).roundToInt().coerceIn(0, width - 1)
    val y = (crop.top * height).roundToInt().coerceIn(0, height - 1)
    val w = (crop.width * width).roundToInt().coerceIn(1, width - x)
    val h = (crop.height * height).roundToInt().coerceIn(1, height - y)
    return Bitmap.createBitmap(this, x, y, w, h)
}

/** Straighten and skew: same size, zoomed in just enough to fill it. */
internal fun Bitmap.transformed(recipe: EditRecipe): Bitmap {
    val matrix = recipe.geometryMatrix(width, height) ?: return this
    val out = blankLike(this)
    Canvas(out).drawBitmap(this, matrix, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
    return out
}

/**
 * Faces as fractions of the picture, widened from the detector's box to take in the whole face.
 * Blocking. Empty when the face model can't be had from Google Play services (it's fetched on
 * first use, waiting at most [FACE_MODEL_WAIT_S]).
 */
internal fun detectFaces(context: Context, bitmap: Bitmap): List<RectF> {
    val detector = FaceDetection.getClient(
        FaceDetectorOptions.Builder().setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST).build(),
    )
    return try {
        if (!faceModelReady(context, detector)) return emptyList()
        Tasks.await(detector.process(InputImage.fromBitmap(bitmap, 0))).map { face ->
            val box = face.boundingBox
            val w = bitmap.width.toFloat()
            val h = bitmap.height.toFloat()
            RectF(box.left / w, box.top / h, box.right / w, box.bottom / h).apply { inset(-width() * 0.08f, -height() * 0.12f) }
        }
    } catch (e: Exception) {
        Log.w("ImageRender", "Face detection failed", e)
        emptyList()
    } finally {
        detector.close()
    }
}

private const val FACE_MODEL_WAIT_S = 30L

/** True once Play services has the face model, asking for it first when it's missing. */
private fun faceModelReady(context: Context, detector: OptionalModuleApi): Boolean {
    val client = ModuleInstall.getClient(context.applicationContext)
    if (Tasks.await(client.areModulesAvailable(detector)).areModulesAvailable()) return true
    val done = CountDownLatch(1)
    var installed = false
    val listener = InstallStatusListener { update ->
        when (update.installState) {
            ModuleInstallStatusUpdate.InstallState.STATE_COMPLETED -> { installed = true; done.countDown() }
            ModuleInstallStatusUpdate.InstallState.STATE_FAILED,
            ModuleInstallStatusUpdate.InstallState.STATE_CANCELED -> done.countDown()
        }
    }
    return try {
        val response = Tasks.await(client.installModules(ModuleInstallRequest.newBuilder().addApi(detector).setListener(listener).build()))
        response.areModulesAlreadyInstalled() || (done.await(FACE_MODEL_WAIT_S, TimeUnit.SECONDS) && installed)
    } finally {
        client.unregisterListener(listener)
    }
}

/** Shadows, highlights, Spot color, Face effects, sharpness and vignette, on the GPU. */
internal fun Bitmap.withPixelEffects(context: Context, recipe: EditRecipe, faces: List<RectF>): Bitmap {
    if (!recipe.hasPixelEffects) return this
    val adjust = recipe.adjust
    val filters = buildList<GPUImageFilter> {
        if (adjust.shadows != 0f || adjust.highlights != 0f || recipe.spot.values.any { !it.isZero } || !recipe.face.isZero) {
            add(ToneFilter(adjust.shadows, adjust.highlights, recipe.spot, recipe.face, faces))
        }
        if (adjust.sharpen != 0f) add(GPUImageSharpenFilter(adjust.sharpen * 2f))
        if (adjust.vignette != 0f) {
            add(GPUImageVignetteFilter(PointF(0.5f, 0.5f), floatArrayOf(0f, 0f, 0f), 0.75f - adjust.vignette * 0.55f, 1.05f - adjust.vignette * 0.2f))
        }
    }
    val gpu = GPUImage(context)
    gpu.setFilter(if (filters.size == 1) filters[0] else GPUImageFilterGroup(filters))
    val out = gpu.getBitmapWithFilterApplied(this)
    // Read back from GL as sRGB-tagged, though the numbers are still in the picture's own space.
    if (Build.VERSION.SDK_INT >= 29) {
        val space = colorSpace
        if (space is android.graphics.ColorSpace.Rgb && out.colorSpace != space) runCatching { out.setColorSpace(space) }
    }
    return out
}

/** An empty bitmap of the same size and colour space, so wide-gamut pictures keep their colours. */
private fun blankLike(source: Bitmap, w: Int = source.width, h: Int = source.height): Bitmap {
    val space = if (Build.VERSION.SDK_INT >= 26) source.colorSpace else null
    return if (Build.VERSION.SDK_INT >= 26 && space != null) Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888, true, space)
    else Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
}

/** Shrinks by halves first, then once more to the size: a single bilinear step from far bigger aliases. */
internal fun Bitmap.resizedTo(w: Int, h: Int): Bitmap {
    if (w >= width && h >= height) return this
    var current = this
    while (current.width / 2 >= w && current.height / 2 >= h) {
        val half = Bitmap.createScaledBitmap(current, current.width / 2, current.height / 2, true)
        if (current !== this) current.recycle()
        current = half
    }
    if (current.width == w && current.height == h) return current
    val out = Bitmap.createScaledBitmap(current, w, h, true)
    if (current !== this && current !== out) current.recycle()
    return out
}

/** Into sRGB, for apps and sites that ignore colour profiles. */
private fun Bitmap.inSrgb(): Bitmap {
    if (Build.VERSION.SDK_INT < 26) return this
    val srgb = android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB)
    if (colorSpace == null || colorSpace == srgb) return this
    val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888, true, srgb)
    Canvas(out).drawBitmap(this, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
    return out
}

/** The colours the preview gets from its colour filter, and the marks it draws on top. */
internal fun Bitmap.finished(recipe: EditRecipe): Bitmap {
    val matrix = recipe.colorMatrix()
    val plain = matrix == android.graphics.ColorMatrix()
    if (plain && recipe.marks.isEmpty()) return this
    val out = blankLike(this)
    val canvas = Canvas(out)
    canvas.drawBitmap(this, 0f, 0f, Paint().apply { if (!plain) colorFilter = ColorMatrixColorFilter(matrix) })
    recipe.marks.drawOn(canvas, width.toFloat(), height.toFloat())
    return out
}

/** Renders [recipe] on the original and saves it as a new file, leaving the original alone. */
internal suspend fun exportImage(
    context: Context,
    source: Uri,
    fileName: String,
    recipe: EditRecipe,
    settings: ImageExportSettings,
): Uri = withContext(Dispatchers.Default) {
    val format = settings.resolvedFormat(context.contentResolver.getType(source))
    val rendered = runCatching {
        var bitmap = loadBitmap(context, source, null)
        fun step(next: Bitmap) {
            if (next !== bitmap) bitmap.recycle()
            bitmap = next
        }
        coroutineContext.ensureActive()
        step(bitmap.oriented(recipe))
        step(bitmap.transformed(recipe))
        step(bitmap.cropped(recipe.crop))
        coroutineContext.ensureActive()
        val faces = if (recipe.face.isZero) emptyList() else detectFaces(context, bitmap)
        step(bitmap.withPixelEffects(context, recipe, faces))
        coroutineContext.ensureActive()
        // After the effects, so they work on every pixel there is; before the marks, so those stay crisp.
        val (w, h) = settings.outputSize(bitmap.width, bitmap.height)
        step(bitmap.resizedTo(w, h))
        step(bitmap.finished(recipe))
        if (!settings.keepWideColor) step(bitmap.inSrgb())
        bitmap
    }.getOrElse { error ->
        if (error is OutOfMemoryError) throw IllegalStateException("This image is too large to edit on this phone")
        throw error
    }
    coroutineContext.ensureActive()
    withContext(Dispatchers.IO) {
        try {
            val folder = targetFolder(context, source, settings.folder, "Pictures/Gallery")
            writeImage(context, source, fileName, folder, rendered, format, settings.quality, settings.metadata)
        } finally {
            rendered.recycle()
        }
    }
}

private fun writeImage(
    context: Context,
    source: Uri,
    fileName: String,
    folder: String,
    bitmap: Bitmap,
    format: ImageFormat,
    quality: Int,
    metadata: MetadataMode,
): Uri {
    val resolver = context.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, "${cleanFileName(fileName)}.${format.extension}")
        put(MediaStore.MediaColumns.MIME_TYPE, format.mime)
        if (Build.VERSION.SDK_INT >= 29) {
            put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
    }
    val collection = if (Build.VERSION.SDK_INT >= 29) MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
    else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    val uri = resolver.insert(collection, values) ?: throw IllegalStateException("Couldn't create the file")
    try {
        val compress = when (format) {
            ImageFormat.JPEG -> Bitmap.CompressFormat.JPEG
            ImageFormat.PNG -> Bitmap.CompressFormat.PNG
            ImageFormat.WEBP -> if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
            ImageFormat.WEBP_LOSSLESS -> if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSLESS else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
        }
        // Old WebP is lossless only at 100; the new lossless one reads quality as effort.
        val q = if (format.hasQuality) quality.coerceIn(0, 100) else 100
        val written = resolver.openOutputStream(uri)?.use { bitmap.compress(compress, q, it) } == true
        check(written) { "Couldn't write the file" }
        // Not worth failing the export over.
        if (metadata != MetadataMode.NONE) runCatching { copyExif(context, source, uri, bitmap, keepLocation = metadata == MetadataMode.ALL) }
        if (Build.VERSION.SDK_INT >= 29) {
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        }
        return uri
    } catch (error: Exception) {
        runCatching { resolver.delete(uri, null, null) }
        throw error
    }
}

private val KEPT_EXIF_TAGS = listOf(
    ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED,
    ExifInterface.TAG_OFFSET_TIME, ExifInterface.TAG_OFFSET_TIME_ORIGINAL, ExifInterface.TAG_OFFSET_TIME_DIGITIZED,
    ExifInterface.TAG_SUBSEC_TIME, ExifInterface.TAG_SUBSEC_TIME_ORIGINAL, ExifInterface.TAG_SUBSEC_TIME_DIGITIZED,
    ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_LENS_MODEL, ExifInterface.TAG_LENS_MAKE,
    ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
    ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, ExifInterface.TAG_FLASH,
    ExifInterface.TAG_WHITE_BALANCE, ExifInterface.TAG_METERING_MODE, ExifInterface.TAG_EXPOSURE_PROGRAM,
    ExifInterface.TAG_EXPOSURE_BIAS_VALUE, ExifInterface.TAG_ARTIST, ExifInterface.TAG_COPYRIGHT,
    ExifInterface.TAG_IMAGE_DESCRIPTION, ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF,
    ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF, ExifInterface.TAG_GPS_ALTITUDE,
    ExifInterface.TAG_GPS_ALTITUDE_REF, ExifInterface.TAG_GPS_TIMESTAMP, ExifInterface.TAG_GPS_DATESTAMP,
    ExifInterface.TAG_GPS_IMG_DIRECTION, ExifInterface.TAG_GPS_IMG_DIRECTION_REF, ExifInterface.TAG_GPS_PROCESSING_METHOD,
    ExifInterface.TAG_SOFTWARE, ExifInterface.TAG_USER_COMMENT, ExifInterface.TAG_LIGHT_SOURCE, ExifInterface.TAG_SCENE_CAPTURE_TYPE,
    ExifInterface.TAG_DIGITAL_ZOOM_RATIO, ExifInterface.TAG_APERTURE_VALUE, ExifInterface.TAG_MAX_APERTURE_VALUE,
    ExifInterface.TAG_SHUTTER_SPEED_VALUE, ExifInterface.TAG_BRIGHTNESS_VALUE, ExifInterface.TAG_CAMERA_OWNER_NAME,
    ExifInterface.TAG_BODY_SERIAL_NUMBER, ExifInterface.TAG_LENS_SPECIFICATION, ExifInterface.TAG_LENS_SERIAL_NUMBER,
)

/** Keeps when and where it was taken. The pixels are already upright, so orientation is reset. */
private fun copyExif(context: Context, source: Uri, target: Uri, bitmap: Bitmap, keepLocation: Boolean) {
    val resolver = context.contentResolver
    // Android blanks GPS tags unless the file is opened this way, which needs the permission.
    val original = if (Build.VERSION.SDK_INT >= 29 &&
        context.checkSelfPermission(Manifest.permission.ACCESS_MEDIA_LOCATION) == PackageManager.PERMISSION_GRANTED
    ) MediaStore.setRequireOriginal(source) else source
    val from = resolver.openInputStream(original)?.use { ExifInterface(it) } ?: return
    resolver.openFileDescriptor(target, "rw")?.use { descriptor ->
        val to = ExifInterface(descriptor.fileDescriptor)
        KEPT_EXIF_TAGS.forEach { tag ->
            if (!keepLocation && tag.startsWith("GPS")) return@forEach
            from.getAttribute(tag)?.let { to.setAttribute(tag, it) }
        }
        to.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
        to.setAttribute(ExifInterface.TAG_IMAGE_WIDTH, bitmap.width.toString())
        to.setAttribute(ExifInterface.TAG_IMAGE_LENGTH, bitmap.height.toString())
        to.saveAttributes()
    }
}
