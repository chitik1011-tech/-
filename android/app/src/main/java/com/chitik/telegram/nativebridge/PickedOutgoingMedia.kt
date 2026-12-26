package com.chitik.telegram.nativebridge

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import java.io.File
import java.io.IOException
import java.util.UUID

internal const val MAX_PICKED_MEDIA_BYTES: Long = 2L * 1024L * 1024L * 1024L

internal const val PICKED_MEDIA_COPY_BUFFER_BYTES = 64 * 1024

/**
 * Copies one picked attachment while checking coroutine cancellation between I/O chunks.
 * A caller may use [cancellationCheck] to stop an abandoned import promptly.
 */
internal fun copyPickedMediaBounded(
    source: java.io.InputStream,
    destination: java.io.OutputStream,
    cancellationCheck: () -> Unit = {},
): Long {
    var copied = 0L
    val buffer = ByteArray(PICKED_MEDIA_COPY_BUFFER_BYTES)
    while (true) {
        cancellationCheck()
        val count = source.read(buffer)
        if (count < 0) break
        if (count == 0) continue
        cancellationCheck()
        val nextCopied = copied + count
        if (nextCopied > MAX_PICKED_MEDIA_BYTES) {
            throw IOException("Selected media exceeds the 2 GiB upload limit")
        }
        destination.write(buffer, 0, count)
        copied = nextCopied
    }
    if (copied <= 0L) throw IOException("Selected media is empty")
    return copied
}

data class PickedOutgoingMedia(
    val kind: String,
    val path: String,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val videoDurationMs: Long? = null,
    val videoWidth: Int? = null,
    val videoHeight: Int? = null,
    val voiceDurationMs: Long? = null,
    val voiceWaveform: List<Int>? = null,
)

/**
 * Copies a Photo Picker or SAF content URI into app-private durable storage.
 * The Telegram core accepts only the resulting private path, never a content URI.
 */
internal fun importPickedMedia(
    context: Context,
    uri: Uri,
    cancellationCheck: () -> Unit = {},
): PickedOutgoingMedia {
    val resolver = context.contentResolver
    val suppliedName = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        ?.use { cursor ->
            if (cursor.moveToFirst()) {
                cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    .takeIf { it >= 0 }
                    ?.let(cursor::getString)
            } else {
                null
            }
        }
        ?.takeIf(String::isNotBlank)
        ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf(String::isNotBlank)
        ?: "attachment"

    val suppliedFileName = File(suppliedName).name
        .filterNot(Char::isISOControl)
        .take(255)
        .ifBlank { "attachment" }
    val suppliedExtension = suppliedFileName.substringAfterLast('.', "")
        .takeIf { it.isNotBlank() && it.length <= 12 && it.all(Char::isLetterOrDigit) }
    val extensionMimeType = suppliedExtension?.let {
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(it.lowercase())
    }
    val resolvedMimeType = resolver.getType(uri)?.takeIf(String::isNotBlank)
    val mimeType = resolvedMimeType
        ?.takeUnless {
            it.equals("application/octet-stream", ignoreCase = true) ||
                it.equals("binary/octet-stream", ignoreCase = true)
        }
        ?: extensionMimeType
        ?: resolvedMimeType
        ?: "application/octet-stream"
    val mimeExtension = MimeTypeMap.getSingleton()
        .getExtensionFromMimeType(mimeType)
        ?.takeIf { it.isNotBlank() && it.length <= 12 && it.all(Char::isLetterOrDigit) }
        ?.lowercase()
    val extension = suppliedExtension ?: mimeExtension
    val fileName = if (suppliedExtension == null && mimeExtension != null) {
        "${suppliedFileName.take((255 - mimeExtension.length - 1).coerceAtLeast(1))}.$mimeExtension"
    } else {
        suppliedFileName
    }
    val storageName = UUID.randomUUID().toString() + extension?.let { ".$it" }.orEmpty()
    val directory = File(context.applicationContext.filesDir, "outgoing-media")
    if (!directory.exists() && !directory.mkdirs()) {
        throw IOException("Could not prepare private media storage")
    }
    val destination = File(directory, storageName)
    val kind = when {
        mimeType.startsWith("video/", ignoreCase = true) -> "video"
        mimeType.startsWith("image/", ignoreCase = true) &&
            mimeType.lowercase() !in setOf("image/gif", "image/svg+xml") -> "photo"
        else -> "document"
    }
    val videoMetadata = if (kind == "video") readPickedVideoMetadata(context, uri)
        else PickedVideoMetadata(null, null, null)

    val copied = try {
        val input = resolver.openInputStream(uri)
            ?: throw IOException("Could not read the selected media")
        input.use { source ->
            destination.outputStream().buffered().use { output ->
                copyPickedMediaBounded(source, output, cancellationCheck)
            }
        }
    } catch (error: Throwable) {
        destination.delete()
        throw error
    }

    return PickedOutgoingMedia(
        kind = kind,
        path = destination.absolutePath,
        fileName = fileName,
        mimeType = mimeType,
        sizeBytes = copied,
        videoDurationMs = videoMetadata.durationMs,
        videoWidth = videoMetadata.width,
        videoHeight = videoMetadata.height,
    )
}

private data class PickedVideoMetadata(
    val durationMs: Long?,
    val width: Int?,
    val height: Int?,
)

private fun readPickedVideoMetadata(context: Context, uri: Uri): PickedVideoMetadata {
    val retriever = android.media.MediaMetadataRetriever()
    return try {
        retriever.setDataSource(context, uri)
        val duration = retriever
            .extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)
            ?.toLongOrNull()
            ?.takeIf { it in 1..172_800_000L }
        var width = retriever
            .extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
            ?.toIntOrNull()
        var height = retriever
            .extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            ?.toIntOrNull()
        val rotation = retriever
            .extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
            ?.toIntOrNull()
        if (rotation == 90 || rotation == 270) {
            val previousWidth = width
            width = height
            height = previousWidth
        }
        if (width == null || height == null || width !in 1..32768 || height !in 1..32768) {
            width = null
            height = null
        }
        PickedVideoMetadata(duration, width, height)
    } catch (_: Exception) {
        PickedVideoMetadata(null, null, null)
    } finally {
        runCatching { retriever.release() }
    }
}

/** Deletes only an app-private picked file or voice recording after its send reaches a terminal state. */
internal fun deletePickedMedia(context: Context, path: String) {
    runCatching {
        val directories = listOf("outgoing-media", "voice-recordings")
            .map { directory -> File(context.applicationContext.filesDir, directory).canonicalFile }
        val candidate = File(path).canonicalFile
        if (candidate.parentFile?.let { it in directories } == true && candidate.isFile) {
            candidate.delete()
        }
    }
}
