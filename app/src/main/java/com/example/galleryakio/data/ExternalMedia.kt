package com.example.galleryakio.data

import android.content.ContentResolver
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.OpenableColumns

/** Where a file another app opened with this one sits in MediaStore: its id and its folder. */
data class StoreLocation(val id: Long, val relativePath: String)

/**
 * Finds the MediaStore row behind a file another app (a file manager, say) opened with this one,
 * so the viewer can page through the rest of its folder. Null when it isn't in MediaStore.
 */
fun locateInMediaStore(resolver: ContentResolver, uri: Uri): StoreLocation? {
    val files = MediaStore.Files.getContentUri("external")
    // A MediaStore uri already: content://media/external/images/media/123
    if (uri.authority == MediaStore.AUTHORITY) {
        val id = uri.lastPathSegment?.toLongOrNull()
        if (id != null) byId(resolver, files, id)?.let { return it }
    }
    // A file path: from the provider's _data column, or spelled out in the uri itself
    // (FileProviders like "content://…FileProvider/root/storage/emulated/0/DCIM/a.jpg").
    val path = dataColumn(resolver, uri) ?: pathInUri(uri)
    if (path != null) byPath(resolver, files, path)?.let { return it }
    // Last resort: one file with this name and size.
    return byNameAndSize(resolver, uri, files)
}

private fun byId(resolver: ContentResolver, files: Uri, id: Long): StoreLocation? =
    queryOne(resolver, files, "${MediaStore.MediaColumns._ID} = ?", arrayOf(id.toString()))

@Suppress("DEPRECATION")
private fun byPath(resolver: ContentResolver, files: Uri, path: String): StoreLocation? =
    queryOne(resolver, files, "${MediaStore.MediaColumns.DATA} = ?", arrayOf(path))

private fun byNameAndSize(resolver: ContentResolver, uri: Uri, files: Uri): StoreLocation? {
    val (name, size) = runCatching {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (!c.moveToFirst()) null
            else c.getString(0) to (if (c.isNull(1)) -1L else c.getLong(1))
        }
    }.getOrNull() ?: return null
    if (name.isNullOrEmpty() || size <= 0) return null
    return queryOne(
        resolver, files,
        "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.SIZE} = ?",
        arrayOf(name, size.toString()),
        unique = true,
    )
}

@Suppress("DEPRECATION")
private fun queryOne(
    resolver: ContentResolver,
    files: Uri,
    selection: String,
    args: Array<String>,
    unique: Boolean = false,
): StoreLocation? = runCatching {
    val projection = if (Build.VERSION.SDK_INT >= 29) {
        arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.RELATIVE_PATH)
    } else arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DATA)
    resolver.query(files, projection, selection, args, null)?.use { c ->
        if (!c.moveToFirst() || (unique && c.count != 1)) return@use null
        val rel = if (Build.VERSION.SDK_INT >= 29) c.getString(1).orEmpty() else relativeFromPath(c.getString(1))
        StoreLocation(c.getLong(0), rel).takeIf { rel.isNotEmpty() }
    }
}.getOrNull()

@Suppress("DEPRECATION")
private fun dataColumn(resolver: ContentResolver, uri: Uri): String? = runCatching {
    resolver.query(uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)?.use { c ->
        if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null
    }
}.getOrNull()?.takeIf { it.startsWith("/") }

private fun pathInUri(uri: Uri): String? {
    if (uri.scheme == ContentResolver.SCHEME_FILE) return uri.path
    val decoded = uri.path ?: return null
    val at = decoded.indexOf("/storage/")
    return if (at >= 0) decoded.substring(at) else null
}

/** "/storage/emulated/0/DCIM/Camera/a.jpg" -> "DCIM/Camera/". */
private fun relativeFromPath(path: String?): String {
    if (path.isNullOrEmpty()) return ""
    val parent = path.substringBeforeLast('/', "")
    return parent.replace(Regex("^/storage/[^/]+/(\\d+/)?"), "").trimEnd('/') + "/"
}
