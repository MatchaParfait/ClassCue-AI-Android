package io.github.matchaparfait.classcue.android

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import java.io.*

data class ByteRange(val start: Long, val end: Long) {
    val length get() = end - start + 1
    companion object {
        fun parse(value: String?, size: Long): ByteRange {
            require(size > 0)
            if (value == null) return ByteRange(0, size - 1)
            val m = Regex("^bytes=(\\d*)-(\\d*)$").matchEntire(value) ?: error("Invalid range")
            val a = m.groupValues[1]; val b = m.groupValues[2]
            require(a.isNotEmpty() || b.isNotEmpty())
            val start = if (a.isEmpty()) (size - b.toLong()).coerceAtLeast(0) else a.toLong()
            val end = if (a.isEmpty() || b.isEmpty()) size - 1 else b.toLong().coerceAtMost(size - 1)
            require(start in 0 until size && end >= start)
            return ByteRange(start, end)
        }
    }
}

class MediaResponse(private val context: Context) {
    private fun failure(status: Int, text: String, headers: Map<String, String> = emptyMap()) =
        WebResourceResponse("text/plain", "UTF-8", status, if (status == 416) "Range Not Satisfiable" else "Not Found", headers, ByteArrayInputStream(text.toByteArray()))
    fun intercept(request: WebResourceRequest): WebResourceResponse? {
        val url = request.url
        if (url.scheme != "https" || url.host != "localhost") return failure(404, "Offline application")
        val path = url.path ?: return failure(404, "Missing resource")
        if (path.startsWith("/_capacitor_file_") || path.startsWith("/_capacitor_content_") || path.startsWith("/api/")) return failure(404, "Unsupported resource")
        val thumbnail = path.startsWith("/__classcue_thumbnail/")
        if (!thumbnail && !path.startsWith("/__classcue_media/")) return null
        val id = path.substringAfterLast("/")
        if (!Regex("^[0-9a-f-]{36}$").matches(id)) return failure(404, "Unknown video")
        val video = LibraryDatabase.get(context).dao().video(id) ?: return failure(404, "Unknown video")
        try {
            if (thumbnail) {
                val file = File(context.filesDir, "thumbnails/$id.jpg")
                return WebResourceResponse("image/jpeg", null, 200, "OK", mapOf("Cache-Control" to "private, max-age=3600"), FileInputStream(file))
            }
            val descriptor = context.contentResolver.openAssetFileDescriptor(Uri.parse(video.uri), "r") ?: return failure(404, "Video unavailable")
            val size = if (descriptor.length >= 0) descriptor.length else video.size
            if (size != video.size) { descriptor.close(); return failure(404, "Video changed") }
            val rangeHeader = request.requestHeaders.entries.find { it.key.equals("Range", true) }?.value
            val range = try { ByteRange.parse(rangeHeader, size) } catch (_: Exception) {
                descriptor.close()
                return failure(416, "Invalid range", mapOf("Content-Range" to "bytes */$size"))
            }
            val input = ParcelFileDescriptor.AutoCloseInputStream(descriptor.parcelFileDescriptor)
            try { Os.lseek(descriptor.fileDescriptor, descriptor.startOffset, OsConstants.SEEK_SET) }
            catch (e: Exception) { input.close(); throw e }
            val bounded = BoundedMediaStream(input, range.end + 1)
            // Chromium's WebView adapter applies Range by calling skip() on this full
            // stream and derives Content-Length. Pre-seeking would apply it twice.
            // The stream itself must enforce the requested end position.
            val headers = mutableMapOf("Accept-Ranges" to "bytes", "Cache-Control" to "no-store", "X-Content-Type-Options" to "nosniff")
            if (rangeHeader != null) headers["Content-Range"] = "bytes ${range.start}-${range.end}/$size"
            return WebResourceResponse(video.mime, null, if (rangeHeader == null) 200 else 206, if (rangeHeader == null) "OK" else "Partial Content", headers, bounded)
        } catch (_: Exception) { return failure(404, "Video unavailable; reselect original file") }
    }
}
