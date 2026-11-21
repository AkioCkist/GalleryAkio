package com.example.galleryakio.editor

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Crop
import androidx.media3.effect.DefaultVideoFrameProcessor
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.RgbMatrix
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.transformer.AudioEncoderSettings
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import android.media.MediaCodecInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal data class VideoEdit(
    val recipe: EditRecipe = EditRecipe(),
    /** Null: to the end. */
    val startMs: Long = 0L,
    val endMs: Long? = null,
    val speed: Float = 1f,
    val muted: Boolean = false,
)

/** Transforms [source] (decoding and encoding in hardware where it can) to a cache file, then moves it to Movies/Gallery. */
@OptIn(UnstableApi::class)
internal suspend fun exportVideo(
    context: Context,
    source: Uri,
    fileName: String,
    edit: VideoEdit,
    settings: VideoExportSettings,
    onProgress: (Float) -> Unit,
): Uri {
    val output = File(context.cacheDir, "video_edit_${System.nanoTime()}.mp4")
    try {
        val info = withContext(Dispatchers.IO) { probeVideo(context, source) }
        transform(context, source, output, edit, settings, info, onProgress)
        return withContext(Dispatchers.IO) {
            publish(context, output, fileName, targetFolder(context, source, settings.folder, "Movies/Gallery"))
        }
    } finally {
        withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) { output.delete() }
    }
}

/** Whether the pictures have to be decoded and encoded again; if not, they're copied as they are. */
internal fun needsVideoEncode(edit: VideoEdit, settings: VideoExportSettings, info: VideoSourceInfo?, codec: VideoCodec): Boolean {
    val r = edit.recipe
    val trimmed = edit.startMs > 0L || edit.endMs != null
    return r.turns != 0 || r.flipped || !r.crop.isFull ||
        !r.colorMatrix().array.contentEquals(android.graphics.ColorMatrix().array) ||
        edit.speed != 1f ||
        (trimmed && !settings.fastTrim) ||
        (settings.shortSide != null && info != null && minOf(info.width, info.height) > settings.shortSide) ||
        (settings.frameRate != null && (info?.frameRate ?: Float.MAX_VALUE) > settings.frameRate + 0.5f) ||
        (settings.toneMapToSdr && info?.hdr == true) ||
        (info?.videoMime != null && codec.mime != info.videoMime &&
            !(codec == VideoCodec.H265 && info.videoMime == androidx.media3.common.MimeTypes.VIDEO_DOLBY_VISION)) ||
        settings.codec != null && info?.videoMime == null
}

@OptIn(UnstableApi::class)
private suspend fun transform(
    context: Context,
    source: Uri,
    output: File,
    edit: VideoEdit,
    settings: VideoExportSettings,
    info: VideoSourceInfo?,
    onProgress: (Float) -> Unit,
) = withContext(Dispatchers.Main) {
    val item = MediaItem.Builder()
        .setUri(source)
        .setClippingConfiguration(
            MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(edit.startMs)
                .apply { edit.endMs?.let { setEndPositionMs(it) } }
                .build(),
        )
        .build()
    val codec = settings.resolvedCodec(info, encodableCodecs())
    val encode = needsVideoEncode(edit, settings, info, codec)
    val edited = EditedMediaItem.Builder(item)
        .setRemoveAudio(edit.muted)
        .setEffects(Effects(emptyList(), videoEffects(edit.recipe, settings, info)))
        .apply { if (edit.speed != 1f) setSpeed(ConstantSpeed(edit.speed)) }
        .build()
    val composition = Composition.Builder(androidx.media3.transformer.EditedMediaItemSequence.Builder(edited).build())
        .apply { if (settings.toneMapToSdr) setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL) }
        .build()

    // Asking for any encoder setting makes Transformer re-encode, so only when it must anyway:
    // otherwise the pictures are copied bit for bit.
    val encoders = DefaultEncoderFactory.Builder(context).setEnableFallback(true)
    if (encode) {
        val bitrate = if (info != null) settings.videoBitrate(info, edit.recipe, codec)
        else settings.customMbps.takeIf { settings.quality == VideoQuality.CUSTOM }?.times(1_000_000)
        encoders.setRequestedVideoEncoderSettings(
            VideoEncoderSettings.Builder()
                .apply { if (bitrate != null) setBitrate(bitrate) }
                .setBitrateMode(if (settings.constantBitrate) MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR else MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR)
                .setiFrameIntervalSeconds(settings.keyframeSeconds)
                .build(),
        )
    }
    // Same for the sound: a chosen bitrate, or the original's when speed forces a new encode.
    val audioBitrate = when {
        edit.muted -> null
        settings.audioKbps != null -> settings.audioKbps * 1000
        edit.speed != 1f -> info?.audioBitrate?.coerceAtLeast(128_000) ?: 192_000
        else -> null
    }
    if (audioBitrate != null) encoders.setRequestedAudioEncoderSettings(AudioEncoderSettings.Builder().setBitrate(audioBitrate).build())

    // In the video's own gamma, not the linear default: that's where the preview's colour filter
    // works, and the same matrix would otherwise come out differently.
    val processor = DefaultVideoFrameProcessor.Factory.Builder()
        .setSdrWorkingColorSpace(DefaultVideoFrameProcessor.WORKING_COLOR_SPACE_ORIGINAL)
        .build()
    val done = CompletableDeferred<Unit>()
    val transformer = Transformer.Builder(context)
        .setVideoFrameProcessorFactory(processor)
        .setEncoderFactory(encoders.build())
        .setVideoMimeType(codec.mime)
        .apply { if (audioBitrate != null) setAudioMimeType(androidx.media3.common.MimeTypes.AUDIO_AAC) }
        .experimentalSetTrimOptimizationEnabled(settings.fastTrim && !encode)
        .addListener(object : Transformer.Listener {
            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                done.complete(Unit)
            }

            override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                done.completeExceptionally(exportException)
            }
        })
        .build()
    transformer.start(composition, output.absolutePath)
    val poller = launch {
        val holder = ProgressHolder()
        while (isActive) {
            if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(holder.progress / 100f)
            delay(200)
        }
    }
    try {
        done.await()
    } finally {
        poller.cancel()
        // Does nothing once it has finished.
        transformer.cancel()
    }
}

@OptIn(UnstableApi::class)
private fun videoEffects(recipe: EditRecipe, settings: VideoExportSettings, info: VideoSourceInfo?): List<Effect> = buildList {
    // Media3 turns counter-clockwise. A separate step, so the flip comes after as in the recipe.
    if (recipe.turns != 0) add(ScaleAndRotateTransformation.Builder().setRotationDegrees(360f - 90f * recipe.turns).build())
    if (recipe.flipped) add(ScaleAndRotateTransformation.Builder().setScale(-1f, 1f).build())
    if (!recipe.crop.isFull) {
        val c = recipe.crop
        add(Crop(c.left * 2f - 1f, c.right * 2f - 1f, 1f - c.bottom * 2f, 1f - c.top * 2f))
    }
    val matrix = recipe.colorMatrix().array
    if (!matrix.contentEquals(android.graphics.ColorMatrix().array)) {
        add(
            RgbMatrix { _, _ ->
                // Rows with 0..255 offsets to columns with 0..1 ones.
                floatArrayOf(
                    matrix[0], matrix[5], matrix[10], 0f,
                    matrix[1], matrix[6], matrix[11], 0f,
                    matrix[2], matrix[7], matrix[12], 0f,
                    matrix[4] / 255f, matrix[9] / 255f, matrix[14] / 255f, 1f,
                )
            },
        )
    }
    // Last, so it scales the cropped picture and never upscales.
    if (info != null) {
        val (w, h) = settings.outputSize(info, recipe)
        val (fullW, fullH) = settings.copy(shortSide = null).outputSize(info, recipe)
        if (w < fullW || h < fullH) add(Presentation.createForWidthAndHeight(w, h, Presentation.LAYOUT_SCALE_TO_FIT))
    } else {
        settings.shortSide?.let { add(Presentation.createForShortSide(it)) }
    }
    val fps = settings.frameRate
    if (fps != null && (info?.frameRate ?: Float.MAX_VALUE) > fps + 0.5f) add(FrameDropEffect.createDefaultFrameDropEffect(fps.toFloat()))
}

@OptIn(UnstableApi::class)
private class ConstantSpeed(private val speed: Float) : SpeedProvider {
    override fun getSpeed(timeUs: Long) = speed
    override fun getNextSpeedChangeTimeUs(timeUs: Long) = androidx.media3.common.C.TIME_UNSET
}

private fun publish(context: Context, file: File, fileName: String, folder: String): Uri {
    val resolver = context.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, "${cleanFileName(fileName)}.mp4")
        put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
        if (Build.VERSION.SDK_INT >= 29) {
            put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
    }
    val collection = if (Build.VERSION.SDK_INT >= 29) MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
    else MediaStore.Video.Media.EXTERNAL_CONTENT_URI
    val uri = resolver.insert(collection, values) ?: throw IllegalStateException("Couldn't create the file")
    try {
        resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
            ?: throw IllegalStateException("Couldn't write the file")
        if (Build.VERSION.SDK_INT >= 29) {
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        }
        return uri
    } catch (error: Exception) {
        runCatching { resolver.delete(uri, null, null) }
        throw error
    }
}

internal fun Throwable.exportMessage(): String? = when (this) {
    is CancellationException -> null
    else -> message ?: "Export failed"
}
