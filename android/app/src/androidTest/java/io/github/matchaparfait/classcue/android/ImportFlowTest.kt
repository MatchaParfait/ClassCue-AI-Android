package io.github.matchaparfait.classcue.android

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.google.gson.JsonParser
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ImportFlowTest {
    companion object {
    fun makeSyntheticVideo(file: File) {
        val software = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.firstOrNull {
            it.isEncoder && it.isSoftwareOnly && it.supportedTypes.any { type -> type.equals("video/avc", true) }
        }
        val codec = software?.let { MediaCodec.createByCodecName(it.name) } ?: MediaCodec.createEncoderByType("video/avc")
        val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var muxing = false
        try {
            val format = MediaFormat.createVideoFormat("video/avc", 320, 240).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
                setInteger(MediaFormat.KEY_BIT_RATE, 128000)
                setInteger(MediaFormat.KEY_FRAME_RATE, 10)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            var frame = 0
            var track = -1
            var finished = false
            val info = MediaCodec.BufferInfo()
            val deadline = System.currentTimeMillis() + 30000
            while (!finished) {
                check(System.currentTimeMillis() < deadline) { "Synthetic encoder timed out" }
                if (frame <= 20) {
                    val index = codec.dequeueInputBuffer(10000)
                    if (index >= 0) {
                        val buffer = codec.getInputBuffer(index)!!
                        buffer.clear()
                        if (frame == 20) codec.queueInputBuffer(index, 0, 0, frame * 100000L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        else {
                            val bytes = ByteArray(320 * 240 * 3 / 2) { if (it < 320 * 240) (30 + frame * 5).toByte() else 128.toByte() }
                            buffer.put(bytes)
                            codec.queueInputBuffer(index, 0, bytes.size, frame * 100000L, 0)
                        }
                        frame++
                    }
                }
                val index = codec.dequeueOutputBuffer(info, 10000)
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = muxer.addTrack(codec.outputFormat); muxer.start(); muxing = true
                } else if (index >= 0) {
                    val buffer = codec.getOutputBuffer(index)!!
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0) {
                        check(muxing)
                        buffer.position(info.offset); buffer.limit(info.offset + info.size)
                        muxer.writeSampleData(track, buffer, info)
                    }
                    finished = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    codec.releaseOutputBuffer(index, false)
                }
            }
        } finally {
            codec.stop(); codec.release()
            if (muxing) muxer.stop()
            muxer.release()
        }
    }
    }

    @Test fun syntheticVideoImportDuplicateConflictCancellationAndLowSpace() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val dao = LibraryDatabase.get(context).dao()
        val source = File(context.cacheDir, "synthetic-${UUID.randomUUID()}.mp4")
        val share = File(context.cacheDir, "synthetic-${UUID.randomUUID()}.studyshare")
        val cancelled = AtomicBoolean(false)
        val media = MediaAccess(context, { _, _, _ -> }, cancelled)
        var registered: VideoRow? = null
        try {
            makeSyntheticVideo(source)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", source)
            val before = dao.videos().size
            val noSpace = MediaAccess(context, { _, _, _ -> }, cancelled, { 0 })
            assertThrows(IllegalArgumentException::class.java) { noSpace.register(uri, true, 0, null) }
            assertEquals(before, dao.videos().size)
            val video = media.register(uri, true, 0, null)
            registered = video
            assertTrue(media.exists(video))
            val root = instrumentation.context.assets.open("basic-v1.studyshare").use { JsonParser.parseString(String(it.readBytes())).asJsonObject }
            root["video"].asJsonObject.apply {
                addProperty("sha256", video.hash); addProperty("size", video.size); addProperty("duration_ms", video.durationMs)
            }
            root["subtitles"].asJsonArray[0].asJsonObject.apply {
                addProperty("start_ms", 0); addProperty("end_ms", 800); add("words", com.google.gson.JsonArray())
            }
            root["markers"].asJsonArray[0].asJsonObject.apply {
                addProperty("start_ms", 300); addProperty("end_ms", 600); addProperty("user_start_ms", 0)
            }
            root["analysis_runs"].asJsonArray.add(JsonParser.parseString("""{"analysis_mode":"custom_empty","name":"Empty synthetic scheme","scheme_revision":0}"""))
            share.writeText(root.toString())
            val importer = StudyImport(context, media)
            val preview = importer.preview(Uri.fromFile(share), video.id)
            assertTrue(preview.getBoolean("canImport"))
            assertEquals(0, dao.video(video.id)!!.subtitleCount)
            assertNull(dao.receipt(video.id))
            importer.confirm(preview.getString("token"))
            assertEquals(1, dao.subtitles(video.id, 0, 10).size)
            assertEquals(2, dao.schemes(video.id).size)
            assertTrue(dao.schemes(video.id).any { it.mode.startsWith("custom_") && it.mode != "custom_empty" })
            val marker = dao.markers(video.id).single()
            val adjusted = JSONObject(marker.payload).put("importance", "critical").put("user_start_ms", 123)
            dao.updateMarker(marker.copy(payload = adjusted.toString()))
            val duplicate = importer.preview(Uri.fromFile(share), video.id)
            assertTrue(duplicate.getBoolean("alreadyImported"))
            importer.confirm(duplicate.getString("token"))
            assertEquals(1, dao.markers(video.id).size)
            assertEquals(123L, JSONObject(dao.marker(marker.id)!!.payload).getLong("user_start_ms"))
            assertEquals("critical", JSONObject(dao.marker(marker.id)!!.payload).getString("importance"))
            assertTrue(dao.receipt(video.id)!!.durationDiagnostics.contains("toleranceMs"))
            root["markers"].asJsonArray[0].asJsonObject.addProperty("note", "Changed package")
            share.writeText(root.toString())
            val conflict = importer.preview(Uri.fromFile(share), video.id)
            assertFalse(conflict.getBoolean("canImport"))
            assertThrows(IllegalArgumentException::class.java) { importer.confirm(conflict.getString("token")) }
            LinkJournal(context).use { journal ->
                val store = LinkStudyStore(context, media, journal)
                val task = UUID.randomUUID().toString()
                val backupKey = "backup:$task:${video.id}"
                val item = JsonParser.parseString("""{"id":"${video.hash}","name":"Synthetic","size":${video.size},"duration_ms":${video.durationMs}}""").asJsonObject
                val digest = store.stateDigest(dao.video(video.id)!!)
                dao.updateVideo(dao.video(video.id)!!.copy(positionMs = 456))
                try {
                    val semanticBefore = store.digest(dao.video(video.id)!!)
                    val question = marker.copy(id = UUID.randomUUID().toString(), payload = JSONObject(marker.payload)
                        .put("analysis_mode", "question_extraction").put("title", "Synthetic new question").toString(), origin = "manual")
                    dao.addSchemes(listOf(SchemeRow(video.id, "question_extraction", "考题", 0)))
                    dao.addMarkers(listOf(question))
                    assertEquals(semanticBefore, store.digest(dao.video(video.id)!!))
                    assertThrows(IllegalArgumentException::class.java) {
                        store.import(task, item, ShareValidator.parse(share.readBytes()), null, null, "overwrite", digest)
                    }
                    assertNotNull(dao.marker(question.id))
                    LibraryDatabase.get(context).openHelper.writableDatabase.execSQL("DELETE FROM markers WHERE id=?", arrayOf(question.id))
                    LibraryDatabase.get(context).openHelper.writableDatabase.execSQL(
                        "DELETE FROM schemes WHERE videoId=? AND mode='question_extraction'", arrayOf(video.id))
                    val removed = dao.marker(marker.id)!!.copy(excluded = true)
                    dao.updateMarker(removed)
                    val removedDigest = store.stateDigest(dao.video(video.id)!!)
                    val removedSemantic = store.digest(dao.video(video.id)!!)
                    dao.updateMarker(removed.copy(payload = JSONObject(removed.payload).put("note", "New removed note").toString()))
                    assertEquals(removedSemantic, store.digest(dao.video(video.id)!!))
                    assertThrows(IllegalArgumentException::class.java) {
                        store.import(task, item, ShareValidator.parse(share.readBytes()), null, null, "overwrite", removedDigest)
                    }
                    dao.updateMarker(marker.copy(payload = adjusted.toString()))
                    assertThrows(IllegalArgumentException::class.java) {
                        store.import(task, item, ShareValidator.parse(share.readBytes()), null, null, "overwrite", "outdated")
                    }
                    assertNull(journal.get(backupKey))
                    store.import(task, item, ShareValidator.parse(share.readBytes()), null, null, "overwrite", digest)
                    assertNotNull(journal.get(backupKey))
                    assertNotNull(dao.transferCommit(task, video.hash))
                    assertEquals("Changed package", JSONObject(dao.markers(video.id).single().payload).getString("note"))
                    val received = dao.markers(video.id).single()
                    dao.updateMarker(received.copy(payload = JSONObject(received.payload).put("importance", "critical").toString()))
                    // Replaying a committed task must not overwrite a later personal edit.
                    store.import(task, item, ShareValidator.parse(share.readBytes()), null, null, "overwrite", digest)
                    assertEquals("critical", JSONObject(dao.markers(video.id).single().payload).getString("importance"))
                    val pendingKey = "sync:${UUID.randomUUID()}"
                    journal.put(pendingKey, JsonParser.parseString("""{"video_id":"${video.id}","state":"awaiting_confirmation"}""").asJsonObject)
                    try {
                        assertThrows(IllegalArgumentException::class.java) { store.restore(backupKey) }
                        assertThrows(IllegalArgumentException::class.java) {
                            store.import(UUID.randomUUID().toString(), item, ShareValidator.parse(share.readBytes()), null, null,
                                "overwrite", store.stateDigest(dao.video(video.id)!!))
                        }
                        assertNotNull(journal.get(backupKey))
                        assertEquals("critical", JSONObject(dao.markers(video.id).single().payload).getString("importance"))
                    } finally { journal.remove(pendingKey) }
                    store.restore(backupKey)
                    assertNull(journal.get(backupKey))
                    assertEquals(456L, dao.video(video.id)!!.positionMs)
                    assertEquals(123L, JSONObject(dao.markers(video.id).single().payload).getLong("user_start_ms"))
                    assertEquals("critical", JSONObject(dao.markers(video.id).single().payload).getString("importance"))
                    assertEquals(2, dao.schemes(video.id).size)
                } finally {
                    journal.remove(backupKey)
                    LibraryDatabase.get(context).openHelper.writableDatabase.execSQL(
                        "DELETE FROM transfer_commits WHERE taskId=?", arrayOf(task))
                }
            }
            root["video"].asJsonObject.addProperty("sha256", "0".repeat(64))
            share.writeText(root.toString())
            assertThrows(IllegalArgumentException::class.java) { importer.preview(Uri.fromFile(share), video.id) }
            cancelled.set(true)
            assertThrows(java.io.InterruptedIOException::class.java) { importer.preview(Uri.fromFile(share), video.id) }
            assertEquals(1, dao.video(video.id)!!.subtitleCount)
            assertEquals(123L, JSONObject(dao.marker(marker.id)!!.payload).getLong("user_start_ms"))
        } finally {
            cancelled.set(false)
            registered?.let { LibraryRepository(context, media).execute("removeVideo", JSONObject().put("id", it.id)) }
            source.delete(); share.delete()
        }
    }
}
