package com.example.galleryakio.editor

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.exifinterface.media.ExifInterface
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.EncoderUtil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Where an export goes. */
internal enum class SaveFolder(val label: String) {
    APP("Gallery folder"),
    SAME("Next to the original"),
}

internal enum class MetadataMode(val label: String) {
    ALL("Keep all"),
    NO_LOCATION("Remove location"),
    NONE("Remove all"),
}

internal enum class ImageSizeMode { ORIGINAL, LONG_SIDE, PERCENT }

internal val LONG_SIDE_PRESETS = listOf(7680, 6000, 4096, 3840, 2560, 2048, 1920, 1280, 1080)

/** Everything a picture export can be told; remembered between exports. */
internal data class ImageExportSettings(
    /** Null: the original's format where we can write it, else JPEG. */
    val format: ImageFormat? = null,
    val quality: Int = 100,
    val sizeMode: ImageSizeMode = ImageSizeMode.ORIGINAL,
    val longSide: Int = 3840,
    val percent: Int = 100,
    /** Keeps Display P3 and other wide gamuts instead of squeezing into sRGB. */
    val keepWideColor: Boolean = true,
    val metadata: MetadataMode = MetadataMode.ALL,
    val folder: SaveFolder = SaveFolder.APP,
) {
    fun resolvedFormat(sourceMime: String?): ImageFormat = format ?: when (sourceMime) {
        "image/png" -> ImageFormat.PNG
        "image/webp" -> ImageFormat.WEBP
        else -> ImageFormat.JPEG
    }

    /** The output size for a rendered picture of [w] x [h], never larger than it. */
    fun outputSize(w: Int, h: Int): Pair<Int, Int> {
        val scale = when (sizeMode) {
            ImageSizeMode.ORIGINAL -> 1f
            ImageSizeMode.LONG_SIDE -> min(1f, longSide.toFloat() / max(w, h))
            ImageSizeMode.PERCENT -> percent.coerceIn(1, 100) / 100f
        }
        return (w * scale).roundToInt().coerceAtLeast(1) to (h * scale).roundToInt().coerceAtLeast(1)
    }
}

internal enum class VideoQuality(val label: String, val factor: Float) {
    MATCH("Match original", 1f),
    HIGHER("Higher (+50%)", 1.5f),
    MAXIMUM("Maximum (×2)", 2f),
    CUSTOM("Custom", 1f),
}

internal enum class VideoCodec(val label: String, val mime: String) {
    H264("H.264 (AVC)", MimeTypes.VIDEO_H264),
    H265("H.265 (HEVC)", MimeTypes.VIDEO_H265),
    AV1("AV1", MimeTypes.VIDEO_AV1),
}

internal val SHORT_SIDE_PRESETS = listOf(2160, 1440, 1080, 720, 480)
internal val FRAME_RATE_PRESETS = listOf(120, 60, 50, 30, 25, 24)
internal val AUDIO_KBPS_PRESETS = listOf(96, 128, 192, 256, 320)
internal val KEYFRAME_PRESETS = listOf(0.5f, 1f, 2f, 5f)

/** Everything a video export can be told; remembered between exports. */
internal data class VideoExportSettings(
    /** Null: the original's resolution (after the crop). */
    val shortSide: Int? = null,
    /** Null: the original's codec where this phone can encode it, else H.264. */
    val codec: VideoCodec? = null,
    val quality: VideoQuality = VideoQuality.HIGHER,
    val customMbps: Int = 30,
    val constantBitrate: Boolean = false,
    /** Null: the original's frame rate. Only lowers it. */
    val frameRate: Int? = null,
    val keyframeSeconds: Float = 1f,
    val toneMapToSdr: Boolean = false,
    /** Null: copy the original's audio untouched where possible, else at its bitrate. */
    val audioKbps: Int? = null,
    /** Cuts at keyframes and copies the rest untouched, when nothing else needs re-encoding. */
    val fastTrim: Boolean = false,
    val folder: SaveFolder = SaveFolder.APP,
)

/** What's known about a video before exporting it. Sizes are as shown, rotation applied. */
internal data class VideoSourceInfo(
    val width: Int,
    val height: Int,
    val frameRate: Float?,
    val videoBitrate: Int?,
    val videoMime: String?,
    val hdr: Boolean,
    val audioMime: String?,
    val audioBitrate: Int?,
    val durationUs: Long,
)

internal fun probeVideo(context: Context, uri: Uri): VideoSourceInfo? = runCatching {
    var width = 0
    var height = 0
    var frameRate: Float? = null
    var videoBitrate: Int? = null
    var videoMime: String? = null
    var hdr = false
    var audioMime: String? = null
    var audioBitrate: Int? = null
    var durationUs = 0L
    val extractor = MediaExtractor()
    try {
        extractor.setDataSource(context, uri, null)
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
            if (format.containsKey(MediaFormat.KEY_DURATION)) durationUs = max(durationUs, format.getLong(MediaFormat.KEY_DURATION))
            val bitrate = if (format.containsKey(MediaFormat.KEY_BIT_RATE)) format.getInteger(MediaFormat.KEY_BIT_RATE) else null
            if (mime.startsWith("video/") && videoMime == null) {
                videoMime = mime
                width = format.getInteger(MediaFormat.KEY_WIDTH)
                height = format.getInteger(MediaFormat.KEY_HEIGHT)
                frameRate = runCatching {
                    if (format.containsKey(MediaFormat.KEY_FRAME_RATE)) format.getNumber(MediaFormat.KEY_FRAME_RATE)?.toFloat() else null
                }.getOrNull()
                videoBitrate = bitrate
                if (format.containsKey(MediaFormat.KEY_COLOR_TRANSFER)) {
                    val transfer = format.getInteger(MediaFormat.KEY_COLOR_TRANSFER)
                    hdr = transfer == MediaFormat.COLOR_TRANSFER_ST2084 || transfer == MediaFormat.COLOR_TRANSFER_HLG
                }
            } else if (mime.startsWith("audio/") && audioMime == null) {
                audioMime = mime
                audioBitrate = bitrate
            }
        }
    } finally {
        extractor.release()
    }
    if (videoMime == null) return@runCatching null
    MediaMetadataRetriever().apply {
        try {
            setDataSource(context, uri)
            val rotation = extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rotation % 180 != 0) width = height.also { height = width }
            if (videoBitrate == null) {
                // The whole file's: take the audio out.
                extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull()?.let { total ->
                    videoBitrate = (total - (audioBitrate ?: if (audioMime != null) 128_000 else 0)).coerceAtLeast(total / 2)
                }
            }
            if (durationUs == 0L) durationUs = (extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) * 1000
        } finally {
            release()
        }
    }
    VideoSourceInfo(width, height, frameRate, videoBitrate, videoMime, hdr, audioMime, audioBitrate, durationUs)
}.getOrNull()

/** Codecs this phone has an encoder for, in [VideoCodec] order. */
@OptIn(UnstableApi::class)
internal fun encodableCodecs(): List<VideoCodec> =
    VideoCodec.entries.filter { runCatching { EncoderUtil.getSupportedEncoders(it.mime).isNotEmpty() }.getOrDefault(false) }

internal fun VideoExportSettings.resolvedCodec(info: VideoSourceInfo?, available: List<VideoCodec>): VideoCodec {
    codec?.let { if (it in available) return it }
    val source = when (info?.videoMime) {
        MimeTypes.VIDEO_H265, MimeTypes.VIDEO_DOLBY_VISION -> VideoCodec.H265
        MimeTypes.VIDEO_AV1 -> VideoCodec.AV1
        else -> VideoCodec.H264
    }
    return if (source in available) source else VideoCodec.H264
}

/** The size frames come out at: the crop of the source, then scaled to [VideoExportSettings.shortSide] if smaller. */
internal fun VideoExportSettings.outputSize(info: VideoSourceInfo, recipe: EditRecipe): Pair<Int, Int> {
    var w = info.width.toFloat()
    var h = info.height.toFloat()
    if (recipe.turns % 2 != 0) w = h.also { h = w }
    w *= recipe.crop.width
    h *= recipe.crop.height
    val target = shortSide
    if (target != null && min(w, h) > target) {
        val scale = target / min(w, h)
        w *= scale
        h *= scale
    }
    // Encoders want even sizes.
    return ((w / 2).roundToInt() * 2).coerceAtLeast(2) to ((h / 2).roundToInt() * 2).coerceAtLeast(2)
}

internal fun VideoExportSettings.outputFrameRate(info: VideoSourceInfo?): Float? {
    val source = info?.frameRate
    val wanted = frameRate?.toFloat() ?: return source
    return if (source != null) min(source, wanted) else wanted
}

/** Bits per second for the picture, from the original's bits per pixel unless set by hand. */
internal fun VideoExportSettings.videoBitrate(info: VideoSourceInfo, recipe: EditRecipe, codec: VideoCodec): Int {
    if (quality == VideoQuality.CUSTOM) return customMbps * 1_000_000
    val (w, h) = outputSize(info, recipe)
    val sourceFps = info.frameRate ?: 30f
    val fps = outputFrameRate(info) ?: sourceFps
    // A camera's own rate is ~0.27 bits per pixel per frame at 1080p30 in H.264.
    val sourceBitrate = info.videoBitrate ?: (info.width * info.height * sourceFps * 0.25f).toInt()
    var bitrate = sourceBitrate.toFloat() * (w.toFloat() * h / (info.width.toFloat() * info.height)) * (fps / sourceFps)
    // Older codecs need more bits for the same picture.
    val sourceEfficient = info.videoMime == MimeTypes.VIDEO_H265 || info.videoMime == MimeTypes.VIDEO_AV1 || info.videoMime == MimeTypes.VIDEO_DOLBY_VISION
    if (sourceEfficient && codec == VideoCodec.H264) bitrate *= 1.6f
    bitrate *= quality.factor
    return bitrate.toInt().coerceIn(500_000, 400_000_000)
}

/** Rough final size in bytes, from the bitrates and the length after trimming and speed. */
internal fun estimatedVideoBytes(videoBitrate: Int, audioBitrate: Int, outputDurationUs: Long): Long =
    ((videoBitrate.toLong() + audioBitrate) * outputDurationUs / 8_000_000L)

/** Size of the picture as shown (EXIF orientation applied), when the platform can read it. */
internal fun probeImageSize(context: Context, uri: Uri): Pair<Int, Int>? = runCatching {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    if (options.outWidth <= 0 || options.outHeight <= 0) return@runCatching null
    val orientation = context.contentResolver.openInputStream(uri)?.use {
        ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    } ?: ExifInterface.ORIENTATION_NORMAL
    val sideways = orientation in listOf(
        ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_ROTATE_270,
        ExifInterface.ORIENTATION_TRANSPOSE, ExifInterface.ORIENTATION_TRANSVERSE,
    )
    if (sideways) options.outHeight to options.outWidth else options.outWidth to options.outHeight
}.getOrNull()

/** The picture's size after turning and cropping, before any scaling. */
internal fun renderedSize(source: Pair<Int, Int>, recipe: EditRecipe): Pair<Int, Int> {
    var (w, h) = source
    if (recipe.turns % 2 != 0) w = h.also { h = w }
    return (w * recipe.crop.width).roundToInt().coerceAtLeast(1) to (h * recipe.crop.height).roundToInt().coerceAtLeast(1)
}

/** The folder the original sits in, as MediaStore's RELATIVE_PATH, if it can tell. */
internal fun sourceFolder(context: Context, uri: Uri): String? {
    if (Build.VERSION.SDK_INT < 29) return null
    return runCatching {
        context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.RELATIVE_PATH), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()?.takeIf { it.isNotBlank() }
}

/** Folder to write into: [settings folder][SaveFolder], falling back to [fallback] where MediaStore won't allow it. */
internal fun targetFolder(context: Context, source: Uri, folder: SaveFolder, fallback: String): String {
    if (folder == SaveFolder.APP) return fallback
    val path = sourceFolder(context, source) ?: return fallback
    val top = path.substringBefore('/')
    // Images may only go under Pictures or DCIM, videos under Movies or DCIM.
    val allowed = if (fallback.startsWith("Pictures")) listOf("Pictures", "DCIM") else listOf("Movies", "DCIM")
    return if (top in allowed) path else fallback
}

/** A file name without characters MediaStore rejects. */
internal fun cleanFileName(name: String): String =
    name.replace(Regex("[\\\\/:*?\"<>|\\x00-\\x1F]"), "_").trim().trim('.').ifBlank { "edit" }

private const val PREFS = "editor_export"

internal object ExportPrefs {
    fun image(context: Context): ImageExportSettings {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val d = ImageExportSettings()
        return ImageExportSettings(
            format = p.getString("img_format", null)?.let { name -> ImageFormat.entries.firstOrNull { it.name == name } },
            quality = p.getInt("img_quality", d.quality),
            sizeMode = p.getString("img_size_mode", null)?.let { name -> ImageSizeMode.entries.firstOrNull { it.name == name } } ?: d.sizeMode,
            longSide = p.getInt("img_long_side", d.longSide),
            percent = p.getInt("img_percent", d.percent),
            keepWideColor = p.getBoolean("img_wide_color", d.keepWideColor),
            metadata = p.getString("img_metadata", null)?.let { name -> MetadataMode.entries.firstOrNull { it.name == name } } ?: d.metadata,
            folder = p.getString("img_folder", null)?.let { name -> SaveFolder.entries.firstOrNull { it.name == name } } ?: d.folder,
        )
    }

    fun save(context: Context, s: ImageExportSettings) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("img_format", s.format?.name)
            .putInt("img_quality", s.quality)
            .putString("img_size_mode", s.sizeMode.name)
            .putInt("img_long_side", s.longSide)
            .putInt("img_percent", s.percent)
            .putBoolean("img_wide_color", s.keepWideColor)
            .putString("img_metadata", s.metadata.name)
            .putString("img_folder", s.folder.name)
            .apply()
    }

    fun video(context: Context): VideoExportSettings {
        val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val d = VideoExportSettings()
        return VideoExportSettings(
            shortSide = p.getInt("vid_short_side", 0).takeIf { it > 0 },
            codec = p.getString("vid_codec", null)?.let { name -> VideoCodec.entries.firstOrNull { it.name == name } },
            quality = p.getString("vid_quality", null)?.let { name -> VideoQuality.entries.firstOrNull { it.name == name } } ?: d.quality,
            customMbps = p.getInt("vid_custom_mbps", d.customMbps),
            constantBitrate = p.getBoolean("vid_cbr", d.constantBitrate),
            frameRate = p.getInt("vid_fps", 0).takeIf { it > 0 },
            keyframeSeconds = p.getFloat("vid_keyframe", d.keyframeSeconds),
            toneMapToSdr = p.getBoolean("vid_tonemap", d.toneMapToSdr),
            audioKbps = p.getInt("vid_audio_kbps", 0).takeIf { it > 0 },
            fastTrim = p.getBoolean("vid_fast_trim", d.fastTrim),
            folder = p.getString("vid_folder", null)?.let { name -> SaveFolder.entries.firstOrNull { it.name == name } } ?: d.folder,
        )
    }

    fun save(context: Context, s: VideoExportSettings) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt("vid_short_side", s.shortSide ?: 0)
            .putString("vid_codec", s.codec?.name)
            .putString("vid_quality", s.quality.name)
            .putInt("vid_custom_mbps", s.customMbps)
            .putBoolean("vid_cbr", s.constantBitrate)
            .putInt("vid_fps", s.frameRate ?: 0)
            .putFloat("vid_keyframe", s.keyframeSeconds)
            .putBoolean("vid_tonemap", s.toneMapToSdr)
            .putInt("vid_audio_kbps", s.audioKbps ?: 0)
            .putBoolean("vid_fast_trim", s.fastTrim)
            .putString("vid_folder", s.folder.name)
            .apply()
    }
}
