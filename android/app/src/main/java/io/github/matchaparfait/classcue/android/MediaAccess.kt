package io.github.matchaparfait.classcue.android

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.provider.OpenableColumns
import android.system.Os
import android.system.OsConstants
import java.io.*
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

class MediaAccess(
    private val context: Context,
    private val progress: (String, String, Double) -> Unit,
    val cancelled: AtomicBoolean,
    private val availableBytes: (File) -> Long = { it.usableSpace }
) {
    private val dao = LibraryDatabase.get(context).dao()
    private val thumbnails = File(context.filesDir, "thumbnails").apply { mkdirs() }
    private val copies = File(context.filesDir, "videos").apply { mkdirs() }
    fun checkCancelled() { if (cancelled.get()) throw InterruptedIOException("操作已取消") }
    fun exists(video: VideoRow): Boolean = try {
        context.contentResolver.openAssetFileDescriptor(Uri.parse(video.uri), "r")?.use { true } ?: false
    } catch (_: Exception) { false }
    fun persist(uri: Uri, flags: Int) {
        require(uri.scheme == "content") { "请通过系统文件选择器选择文件" }
        require(flags and Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION != 0) { "此来源不能长期引用，请选择复制到应用内" }
        context.contentResolver.takePersistableUriPermission(uri, flags and Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    private fun releaseUnused(uri: Uri) {
        if (uri.scheme != "content" || dao.videos().any { it.uri == uri.toString() }) return
        if (LinkJournal(context).use { it.get("settings")?.get("tree_uri")?.asString == uri.toString() }) return
        try { context.contentResolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
    }
    fun name(uri: Uri): String {
        var name = "课程视频"
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) name = it.getString(0) ?: name
        }
        return name.take(200)
    }
    fun hash(uri: Uri, title: String): Pair<String, Long> {
        val digest = MessageDigest.getInstance("SHA-256")
        var count = 0L
        val expected = context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
        context.contentResolver.openInputStream(uri)?.use { stream ->
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                checkCancelled()
                val read = stream.read(buffer)
                if (read < 0) break
                count += read
                require(count <= 1073741824) { "视频超过首版支持的 1 GiB" }
                digest.update(buffer, 0, read)
                progress("hash", title, if (expected > 0) count.toDouble() / expected else 0.0)
            }
        } ?: error("无法读取所选视频")
        require(count > 0) { "视频为空" }
        return digest.digest().joinToString("") { "%02x".format(it) } to count
    }
    fun duration(uri: Uri): Long {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            var longestUs = 0L
            for (index in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(index)
                if (format.containsKey(MediaFormat.KEY_DURATION)) longestUs = maxOf(longestUs, format.getLong(MediaFormat.KEY_DURATION))
            }
            if (longestUs > 0) return (longestUs + 500) / 1000
        } finally { extractor.release() }
        return MediaMetadataRetriever().use {
            it.setDataSource(context, uri)
            it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: error("无法读取视频时长")
        }
    }
    private fun mime(uri: Uri): String =
        context.contentResolver.getType(uri)?.takeIf { it.startsWith("video/") }
            ?: MediaMetadataRetriever().use {
                it.setDataSource(context, uri)
                it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)?.takeIf { value -> value.startsWith("video/") }
            } ?: "video/mp4"
    fun seekable(uri: Uri): Boolean = try {
        context.contentResolver.openAssetFileDescriptor(uri, "r")?.use {
            Os.lseek(it.fileDescriptor, it.startOffset, OsConstants.SEEK_SET)
            true
        } ?: false
    } catch (_: Exception) { false }
    fun register(uri: Uri, copy: Boolean, flags: Int, folderId: String?): VideoRow {
        val title = name(uri)
        if (!copy) require(flags and Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION != 0) { "此来源不能长期引用，请选择复制到应用内" }
        val (hash, size) = hash(uri, title)
        dao.byHash(hash)?.let { return it }
        val id = UUID.randomUUID().toString()
        val finalFile = File(copies, "$id.media")
        var source = uri
        try {
            if (copy) {
                require(availableBytes(copies) >= size + 32 * 1024 * 1024) { "应用存储空间不足" }
                val temporary = File(copies, "$id.partial")
                try {
                    val digest = MessageDigest.getInstance("SHA-256")
                    var count = 0L
                    context.contentResolver.openInputStream(uri)!!.use { input ->
                        FileOutputStream(temporary).use { output ->
                            val buffer = ByteArray(1024 * 1024)
                            while (true) {
                                checkCancelled()
                                val n = input.read(buffer)
                                if (n < 0) break
                                output.write(buffer, 0, n); digest.update(buffer, 0, n); count += n
                                progress("copy", title, count.toDouble() / size)
                            }
                            output.fd.sync()
                        }
                    }
                    require(count == size && digest.digest().joinToString("") { "%02x".format(it) } == hash) { "复制校验失败，文件可能已变化" }
                    checkCancelled()
                    require(temporary.renameTo(finalFile)) { "无法完成视频复制" }
                    source = Uri.fromFile(finalFile)
                } finally { temporary.delete() }
            } else {
                require(seekable(uri)) { "此文件来源不支持随机跳转，请选择复制到应用内" }
            }
            checkCancelled()
            val duration = duration(source)
            val mime = context.contentResolver.getType(uri)?.takeIf { it.startsWith("video/") } ?: mime(source)
            require(duration in 1..3600000) { "视频超过首版支持的 60 分钟，或时长无效" }
            val thumbnail = thumbnail(source, id)
            checkCancelled()
            if (!copy) persist(uri, flags)
            checkCancelled()
            val row = VideoRow(id, title, source.toString(), hash, size, duration, System.currentTimeMillis(), folderId, copy, thumbnail = thumbnail, mime = mime)
            dao.addVideo(row)
            return row
        } catch (e: Exception) { finalFile.delete(); File(thumbnails, "$id.jpg").delete(); releaseUnused(uri); throw e }
    }
    private fun thumbnail(uri: Uri, id: String): Boolean = try {
        MediaMetadataRetriever().use { retriever ->
            retriever.setDataSource(context, uri)
            retriever.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 480, 270)?.let {
                FileOutputStream(File(thumbnails, "$id.jpg")).use { output -> it.compress(Bitmap.CompressFormat.JPEG, 80, output) }
                it.recycle()
                true
            } ?: false
        }
    } catch (_: Exception) { false }
    fun verify(video: VideoRow) {
        val uri = Uri.parse(video.uri)
        val (hash, size) = hash(uri, video.name)
        require(hash == video.hash && size == video.size) { "视频内容已变化，请重新选择同一份原视频" }
    }
    fun reassociate(video: VideoRow, uri: Uri, flags: Int) {
        val (hash, size) = hash(uri, video.name)
        require(hash == video.hash && size == video.size) { "所选文件不是同一份视频，原资料未更改" }
        DurationMatch.difference(duration(uri), video.durationMs)
        require(seekable(uri)) { "文件来源不支持跳转" }
        val mime = mime(uri)
        checkCancelled()
        persist(uri, flags)
        try {
            checkCancelled()
            dao.updateVideo(video.copy(uri = uri.toString(), copied = false, mime = mime))
        } catch (e: Exception) { releaseUnused(uri); throw e }
        if (video.copied) File(copies, "${video.id}.media").delete()
        releaseUnused(Uri.parse(video.uri))
    }
    fun removeFiles(video: VideoRow) {
        File(thumbnails, "${video.id}.jpg").delete()
        if (video.copied) File(copies, "${video.id}.media").delete()
        releaseUnused(Uri.parse(video.uri))
    }
    fun adoptTransfer(file: File, id: String, title: String, hash: String, size: Long, expectedDuration: Long, folder: String?): VideoRow {
        val staging = File(context.filesDir, "link-staging").canonicalFile
        require(file.canonicalFile.parentFile == staging) { "无效的传输暂存文件" }
        val destination = File(copies, "$id.media")
        val source = if (file.exists()) file else destination
        val (actualHash, actualSize) = hash(Uri.fromFile(source), title)
        require(actualHash == hash && actualSize == size) { "接收视频校验失败" }
        val measured = duration(Uri.fromFile(source))
        DurationMatch.difference(measured, expectedDuration)
        if (source != destination) {
            require(!destination.exists()) { "视频副本已存在，未覆盖文件" }
            require(file.renameTo(destination)) { "无法保存接收视频" }
        }
        return VideoRow(id, title, Uri.fromFile(destination).toString(), hash, size, expectedDuration,
            System.currentTimeMillis(), folder, true, thumbnail = thumbnail(Uri.fromFile(destination), id),
            mime = mime(Uri.fromFile(destination)))
    }
    fun cleanTemporary() {
        copies.listFiles { file -> file.name.endsWith(".partial") }?.forEach { it.delete() }
        val active = dao.videos()
        val link = LinkJournal(context)
        val pending = try {
            link.entries("task:").filter { it.second["state"]?.asString !in setOf("completed", "cancelled", "failed", "partial") }
                .flatMap { (_, task) -> task["offer"]?.asJsonObject?.get("items")?.asJsonArray?.map {
                    UUID.nameUUIDFromBytes("${task["id"].asString}:${it.asJsonObject["id"].asString}".toByteArray(Charsets.UTF_8)).toString() + ".media"
                } ?: emptyList() }.toSet()
        } finally { link.close() }
        copies.listFiles { file -> Regex("^[0-9a-f-]{36}\\.media$").matches(file.name) }?.filter { file ->
            file.name !in pending && active.none { it.copied && it.id + ".media" == file.name }
        }?.forEach { it.delete() }
        context.contentResolver.persistedUriPermissions.forEach { releaseUnused(it.uri) }
    }
}
