package com.example.galleryakio.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.util.Locale
import kotlin.math.roundToInt

/** Export options for a picture. Nothing is saved until Export. */
@Composable
internal fun ImageExportSheet(
    sourceSize: Pair<Int, Int>?,
    sourceMime: String?,
    recipe: EditRecipe,
    defaultName: String,
    initial: ImageExportSettings,
    onDismiss: () -> Unit,
    onExport: (String, ImageExportSettings) -> Unit,
) {
    var s by remember { mutableStateOf(initial) }
    var name by remember { mutableStateOf(defaultName) }
    val rendered = sourceSize?.let { renderedSize(it, recipe) }
    val format = s.resolvedFormat(sourceMime)

    val summary = buildString {
        if (rendered != null) {
            val (w, h) = s.outputSize(rendered.first, rendered.second)
            append("$w × $h · ${megapixels(w, h)} MP")
        } else {
            append("Original size")
        }
        append(" · ${format.label}")
        if (format.hasQuality) append(" ${s.quality}")
    }

    ExportScaffold(
        title = "Export photo",
        summary = summary,
        note = if (format == ImageFormat.JPEG && s.quality >= 95) "JPEG always stores colour at half resolution. For no loss at all pick PNG or WebP lossless." else null,
        onDismiss = onDismiss,
        onReset = { s = ImageExportSettings() },
        onExport = { onExport(name, s) },
    ) {
        Section("File name") { NameField(name, ".${format.extension}") { name = it } }

        Section("Format") {
            ChipRow {
                Chip("Same as original", s.format == null) { s = s.copy(format = null) }
                ImageFormat.entries.forEach { f -> Chip(f.label, s.format == f) { s = s.copy(format = f) } }
            }
        }

        if (format.hasQuality) {
            Section("Quality", "${s.quality}") {
                ChipRow {
                    listOf(100 to "Maximum", 95 to "Very high", 90 to "High", 80 to "Medium", 70 to "Small").forEach { (q, label) ->
                        Chip(label, s.quality == q) { s = s.copy(quality = q) }
                    }
                }
                ValueSlider(s.quality.toFloat(), 1f..100f, steps = 98) { s = s.copy(quality = it.roundToInt()) }
            }
        }

        Section("Resolution") {
            ChipRow {
                Chip("Original", s.sizeMode == ImageSizeMode.ORIGINAL) { s = s.copy(sizeMode = ImageSizeMode.ORIGINAL) }
                Chip("Long side", s.sizeMode == ImageSizeMode.LONG_SIDE) { s = s.copy(sizeMode = ImageSizeMode.LONG_SIDE) }
                Chip("Percent", s.sizeMode == ImageSizeMode.PERCENT) { s = s.copy(sizeMode = ImageSizeMode.PERCENT) }
            }
            when (s.sizeMode) {
                ImageSizeMode.ORIGINAL -> Hint("Every pixel of the edited photo, nothing scaled.")
                ImageSizeMode.LONG_SIDE -> {
                    val longest = rendered?.let { maxOf(it.first, it.second) }
                    ChipRow {
                        LONG_SIDE_PRESETS.filter { longest == null || it < longest }.forEach { px ->
                            Chip("$px px", s.longSide == px) { s = s.copy(longSide = px) }
                        }
                    }
                    ValueSlider(s.longSide.toFloat(), 256f..(longest ?: 8192).toFloat().coerceAtLeast(257f)) {
                        s = s.copy(longSide = it.roundToInt())
                    }
                    Hint("Longest side ${s.longSide} px. Never enlarges.")
                }
                ImageSizeMode.PERCENT -> {
                    ChipRow { listOf(75, 50, 33, 25).forEach { p -> Chip("$p %", s.percent == p) { s = s.copy(percent = p) } } }
                    ValueSlider(s.percent.toFloat(), 5f..100f, steps = 94) { s = s.copy(percent = it.roundToInt()) }
                    Hint("${s.percent} % of each side.")
                }
            }
        }

        Section("Colour") {
            ToggleRow("Keep wide colour (Display P3)", "Off converts to sRGB for apps that ignore colour profiles.", s.keepWideColor) {
                s = s.copy(keepWideColor = it)
            }
        }

        Section("Metadata") {
            ChipRow { MetadataMode.entries.forEach { m -> Chip(m.label, s.metadata == m) { s = s.copy(metadata = m) } } }
            Hint(
                when (s.metadata) {
                    MetadataMode.ALL -> "Date, camera, lens, exposure and location are copied."
                    MetadataMode.NO_LOCATION -> "Date and camera details are kept, GPS is dropped."
                    MetadataMode.NONE -> "No EXIF at all."
                },
            )
        }

        Section("Save to") {
            ChipRow { SaveFolder.entries.forEach { f -> Chip(f.label, s.folder == f) { s = s.copy(folder = f) } } }
            Hint(if (s.folder == SaveFolder.APP) "Pictures/Gallery" else "Same album as the original (Pictures or DCIM only).")
        }
    }
}

/** Export options for a video. Nothing is saved until Export. */
@Composable
internal fun VideoExportSheet(
    info: VideoSourceInfo?,
    edit: VideoEdit,
    codecs: List<VideoCodec>,
    defaultName: String,
    initial: VideoExportSettings,
    onDismiss: () -> Unit,
    onExport: (String, VideoExportSettings) -> Unit,
) {
    var s by remember { mutableStateOf(initial) }
    var name by remember { mutableStateOf(defaultName) }
    val codec = s.resolvedCodec(info, codecs)
    val encode = needsVideoEncode(edit, s, info, codec)
    val fullSize = info?.let { s.copy(shortSide = null).outputSize(it, edit.recipe) }

    val summary = buildString {
        if (info == null) {
            append("Couldn't read this video's details")
            return@buildString
        }
        val (w, h) = s.outputSize(info, edit.recipe)
        append("$w × $h")
        s.outputFrameRate(info)?.let { append(" · ${it.roundToInt()} fps") }
        append(" · ${codec.label.substringBefore(' ')}")
        val lengthUs = ((edit.endMs?.times(1000) ?: info.durationUs) - edit.startMs * 1000).coerceAtLeast(0) / edit.speed.toDouble()
        val audio = if (edit.muted) 0 else (s.audioKbps?.times(1000) ?: info.audioBitrate ?: 128_000)
        if (encode) {
            val bitrate = s.videoBitrate(info, edit.recipe, codec)
            append(" · ${mbps(bitrate)} Mbps")
            append("\n≈ ${sizeLabel(estimatedVideoBytes(bitrate, audio, lengthUs.toLong()))}, re-encoded")
        } else {
            val bitrate = info.videoBitrate ?: 0
            append(" · ${mbps(bitrate)} Mbps")
            append("\n≈ ${sizeLabel(estimatedVideoBytes(bitrate, audio, lengthUs.toLong()))}, copied without re-encoding")
        }
    }

    ExportScaffold(
        title = "Export video",
        summary = summary,
        note = if (!encode) "Nothing here needs new pixels, so the picture is copied as is: no quality loss." else null,
        onDismiss = onDismiss,
        onReset = { s = VideoExportSettings() },
        onExport = { onExport(name, s) },
    ) {
        Section("File name") { NameField(name, ".mp4") { name = it } }

        Section("Resolution") {
            val shortest = fullSize?.let { minOf(it.first, it.second) }
            ChipRow {
                Chip(if (fullSize != null) "Original (${fullSize.first}×${fullSize.second})" else "Original", s.shortSide == null) { s = s.copy(shortSide = null) }
                SHORT_SIDE_PRESETS.filter { shortest == null || it < shortest }.forEach { side ->
                    Chip(resolutionLabel(side), s.shortSide == side) { s = s.copy(shortSide = side) }
                }
            }
        }

        Section("Codec") {
            ChipRow {
                Chip("Same as original", s.codec == null) { s = s.copy(codec = null) }
                VideoCodec.entries.forEach { c ->
                    if (c in codecs) Chip(c.label, s.codec == c) { s = s.copy(codec = c) }
                }
            }
            Hint("H.265 keeps more detail per Mbps; H.264 plays everywhere. Only codecs this phone can encode are listed.")
        }

        Section("Quality (bitrate)", if (info != null && encode) "${mbps(s.videoBitrate(info, edit.recipe, codec))} Mbps" else null) {
            ChipRow { VideoQuality.entries.forEach { q -> Chip(q.label, s.quality == q) { s = s.copy(quality = q) } } }
            if (s.quality == VideoQuality.CUSTOM) {
                ValueSlider(s.customMbps.toFloat(), 1f..200f, steps = 198) { s = s.copy(customMbps = it.roundToInt()) }
                Hint("${s.customMbps} Mbps. Phones record 1080p at ~17, 4K at ~48.")
            } else {
                Hint("From the original's ${info?.videoBitrate?.let { "${mbps(it)} Mbps" } ?: "bitrate"}, scaled to the new size and frame rate.")
            }
            ToggleRow("Constant bitrate (CBR)", "Steadier size, but wastes bits on easy scenes. Off: variable (VBR).", s.constantBitrate) {
                s = s.copy(constantBitrate = it)
            }
        }

        Section("Frame rate") {
            val source = info?.frameRate
            ChipRow {
                Chip(if (source != null) "Original (${source.roundToInt()})" else "Original", s.frameRate == null) { s = s.copy(frameRate = null) }
                FRAME_RATE_PRESETS.filter { source == null || it < source - 0.5f }.forEach { fps ->
                    Chip("$fps fps", s.frameRate == fps) { s = s.copy(frameRate = fps) }
                }
            }
        }

        Section("Keyframe interval") {
            ChipRow {
                KEYFRAME_PRESETS.forEach { sec ->
                    Chip(if (sec < 1f) "${(sec * 1000).roundToInt()} ms" else "${sec.roundToInt()} s", s.keyframeSeconds == sec) {
                        s = s.copy(keyframeSeconds = sec)
                    }
                }
            }
            Hint("Shorter seeks and edits more precisely later; longer leaves more bits for detail.")
        }

        if (info?.hdr == true) {
            Section("HDR") {
                ToggleRow("Convert to SDR", "Off keeps HDR (10-bit). On tone-maps for screens and apps without HDR.", s.toneMapToSdr) {
                    s = s.copy(toneMapToSdr = it)
                }
            }
        }

        Section("Audio") {
            if (edit.muted) {
                Hint("Sound is off in the editor, so the video is saved without audio.")
            } else {
                ChipRow {
                    Chip("Keep original", s.audioKbps == null) { s = s.copy(audioKbps = null) }
                    AUDIO_KBPS_PRESETS.forEach { k -> Chip("AAC $k kbps", s.audioKbps == k) { s = s.copy(audioKbps = k) } }
                }
                Hint(
                    if (s.audioKbps == null) "Copied untouched${info?.audioBitrate?.let { " (${it / 1000} kbps)" } ?: ""}, unless speed changes it."
                    else "Re-encoded to AAC at ${s.audioKbps} kbps.",
                )
            }
        }

        Section("Trim") {
            ToggleRow(
                "Fast lossless trim",
                "Cuts at the nearest keyframe and copies the rest untouched. Only when nothing else needs re-encoding.",
                s.fastTrim,
            ) { s = s.copy(fastTrim = it) }
        }

        Section("Save to") {
            ChipRow { SaveFolder.entries.forEach { f -> Chip(f.label, s.folder == f) { s = s.copy(folder = f) } } }
            Hint(if (s.folder == SaveFolder.APP) "Movies/Gallery" else "Same album as the original (Movies or DCIM only).")
        }
    }
}

@Composable
private fun ExportScaffold(
    title: String,
    summary: String,
    note: String?,
    onDismiss: () -> Unit,
    onReset: () -> Unit,
    onExport: () -> Unit,
    content: @Composable () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Column(
            Modifier
                .fillMaxSize()
                .background(Color(0xFF101010))
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .imePadding(),
        ) {
            Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                SheetButton("Cancel", onDismiss)
                Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f).padding(start = 8.dp))
                SheetButton("Reset", onReset)
                SheetButton("Export", onExport, accent = true)
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.White.copy(alpha = 0.08f))
                    .padding(14.dp),
            ) {
                Text(summary, color = Color.White, fontSize = 14.sp, lineHeight = 20.sp)
                if (note != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(note, color = Muted, fontSize = 12.sp, lineHeight = 16.sp)
                }
            }
            Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
                content()
            }
        }
    }
}

@Composable
private fun SheetButton(label: String, onClick: () -> Unit, accent: Boolean = false) {
    Box(
        Modifier.height(48.dp).clip(RoundedCornerShape(50)).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (accent) Accent else Color.White, fontSize = 15.sp, fontWeight = if (accent) FontWeight.Bold else FontWeight.Medium)
    }
}

@Composable
private fun Section(title: String, value: String? = null, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 20.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (value != null) Text(value, color = Accent, fontSize = 14.sp)
        }
        Spacer(Modifier.height(8.dp))
        content()
    }
}

@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

@Composable
private fun Hint(text: String) {
    Text(text, color = Muted, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp))
}

@Composable
private fun ValueSlider(value: Float, range: ClosedFloatingPointRange<Float>, steps: Int = 0, onChange: (Float) -> Unit) {
    Slider(
        value = value.coerceIn(range),
        onValueChange = onChange,
        valueRange = range,
        steps = steps,
        colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Accent, inactiveTrackColor = Color.White.copy(alpha = 0.2f)),
        modifier = Modifier.padding(horizontal = 16.dp),
    )
}

@Composable
private fun ToggleRow(title: String, hint: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Switch) { onChange(!checked) }.padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 14.sp)
            Text(hint, color = Muted, fontSize = 12.sp, lineHeight = 16.sp)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = Accent, checkedThumbColor = Color.Black),
        )
    }
}

@Composable
private fun NameField(value: String, extension: String, onChange: (String) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White.copy(alpha = 0.1f))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = TextStyle(color = Color.White, fontSize = 15.sp),
            cursorBrush = SolidColor(Accent),
            modifier = Modifier.weight(1f),
        )
        Text(extension, color = Muted, fontSize = 15.sp)
    }
}

private fun megapixels(w: Int, h: Int) = String.format(Locale.US, "%.1f", w.toLong() * h / 1_000_000.0)

private fun mbps(bitrate: Int) = String.format(Locale.US, "%.1f", bitrate / 1_000_000.0)

private fun sizeLabel(bytes: Long): String = when {
    bytes >= 1L shl 30 -> String.format(Locale.US, "%.2f GB", bytes / (1L shl 30).toDouble())
    else -> String.format(Locale.US, "%.1f MB", bytes / (1L shl 20).toDouble())
}

private fun resolutionLabel(shortSide: Int) = when (shortSide) {
    2160 -> "4K (2160p)"
    1440 -> "2K (1440p)"
    else -> "${shortSide}p"
}
