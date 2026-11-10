package io.github.matchaparfait.classcue.android

import android.content.Context
import com.google.gson.*
import java.io.File
import java.time.Instant
import java.util.UUID

class LinkStudyStore(private val context: Context, private val media: MediaAccess, private val journal: LinkJournal) {
    private val db = LibraryDatabase.get(context)
    private val dao = db.dao()
    private val gson = LinkProtocol.gson
    fun export(video: VideoRow): JsonObject? {
        val schemes = dao.schemes(video.id).filter { it.mode != "question_extraction" }
        if (video.subtitleCount == 0 || schemes.isEmpty()) return null
        val root = JsonObject().apply {
            addProperty("format", "classroom-study-share"); addProperty("version", 1)
            addProperty("exported_at", Instant.now().toString()); addProperty("transcription_model", video.transcriptionModel)
            add("video", JsonObject().apply {
                addProperty("sha256", video.hash); addProperty("name", video.name)
                addProperty("size", video.size); addProperty("duration_ms", video.durationMs)
            })
            add("subtitles", JsonArray().apply {
                dao.subtitles(video.id, 0, 100000).forEach { s -> add(JsonObject().apply {
                    addProperty("id", s.segmentId); addProperty("start_ms", s.startMs); addProperty("end_ms", s.endMs)
                    addProperty("text", s.text); add("words", JsonParser.parseString(s.wordsJson))
                }) }
            })
            add("markers", JsonArray().apply { dao.markers(video.id).filter {
                !it.excluded && JsonParser.parseString(it.payload).asJsonObject["analysis_mode"].asString != "question_extraction"
            }.forEach { add(JsonParser.parseString(it.payload)) } })
            add("analysis_runs", JsonArray().apply { schemes.forEach { s -> add(JsonObject().apply {
                addProperty("analysis_mode", s.mode); addProperty("name", s.name); addProperty("scheme_revision", s.revision)
            }) } })
        }
        return ShareValidator.parse(gson.toJson(root).toByteArray(Charsets.UTF_8))
    }
    fun digest(video: VideoRow): String? = export(video)?.let { LinkProtocol.semanticDigest(it) }
    fun stateDigest(video: VideoRow): String = db.runInTransaction<String> {
        val current = requireNotNull(dao.video(video.id)) { "视频已移除" }
        val state = JsonObject().apply {
            addProperty("hash", current.hash); addProperty("size", current.size)
            addProperty("duration_ms", current.durationMs); addProperty("transcription_model", current.transcriptionModel)
            addProperty("subtitle_count", current.subtitleCount); addProperty("marker_count", current.markerCount)
            add("subtitles", gson.toJsonTree(dao.subtitles(video.id, 0, 100000).sortedBy { it.segmentId }))
            add("markers", gson.toJsonTree(dao.markers(video.id).sortedBy { it.id }))
            add("schemes", gson.toJsonTree(dao.schemes(video.id).sortedBy { it.mode }))
            add("receipt", gson.toJsonTree(dao.receipt(video.id)))
        }
        StudySyncProtocol.digest(state)
    }
    private fun snapshot(v: VideoRow): JsonObject = JsonObject().apply {
        addProperty("created_at", System.currentTimeMillis())
        add("video", gson.toJsonTree(v)); add("subtitles", gson.toJsonTree(dao.subtitles(v.id, 0, 100000)))
        add("markers", gson.toJsonTree(dao.markers(v.id))); add("schemes", gson.toJsonTree(dao.schemes(v.id)))
        add("receipt", gson.toJsonTree(dao.receipt(v.id)))
    }
    private fun clear(id: String) { dao.deleteReceipt(id); dao.deleteSubtitles(id); dao.deleteMarkers(id); dao.deleteSchemes(id) }
    private fun requireUnlinked(videoId: String) {
        val pending = journal.entries("sync:").any { (_, task) ->
            task["video_id"]?.asString == videoId && task["state"]?.asString !in setOf("completed", "rejected")
        }
        require(!StudySyncStore(db).linked(videoId) && !pending) {
            "此视频已有学习修改同步关联或待处理任务，不能用旧课程覆盖"
        }
    }
    fun restore(key: String) {
        val backup = journal.get(key) ?: error("备份已失效")
        require(System.currentTimeMillis() - backup["created_at"].asLong <= 7L * 86400000) { "恢复期限为七天" }
        val old = gson.fromJson(backup["video"], VideoRow::class.java)
        val current = dao.video(old.id) ?: error("视频已移除")
        db.runInTransaction {
            requireUnlinked(current.id)
            clear(old.id)
            dao.addSubtitles(backup["subtitles"].asJsonArray.map { gson.fromJson(it, SubtitleRow::class.java) })
            dao.addMarkers(backup["markers"].asJsonArray.map { gson.fromJson(it, MarkerRow::class.java) })
            dao.addSchemes(backup["schemes"].asJsonArray.map { gson.fromJson(it, SchemeRow::class.java) })
            if (!backup["receipt"].isJsonNull) dao.addReceipt(gson.fromJson(backup["receipt"], ReceiptRow::class.java))
            dao.updateVideo(current.copy(subtitleCount = old.subtitleCount, markerCount = old.markerCount,
                durationMs = old.durationMs, transcriptionModel = old.transcriptionModel))
        }
        journal.remove(key)
    }
    fun import(taskId: String, item: JsonObject, packageRoot: JsonObject?, file: File?, folder: String?,
               action: String, expectedDigest: String?): VideoRow {
        val hash = item["id"].asString
        dao.transferCommit(taskId, hash)?.let { return dao.video(it.videoId) ?: error("已接收的视频已被移除") }
        val old = dao.byHash(hash)
        if (old != null && packageRoot != null) requireUnlinked(old.id)
        if (old != null) {
            require(stateDigest(old) == expectedDigest) { "接收确认后本机资料已改变，请重新确认" }
            media.verify(old)
        }
        val expectedDuration = packageRoot?.getAsJsonObject("video")?.get("duration_ms")?.asLong
            ?: item["duration_ms"].asLong
        val measuredDuration = if (old != null) media.duration(android.net.Uri.parse(old.uri)) else null
        if (measuredDuration != null) DurationMatch.difference(measuredDuration, expectedDuration)
        val id = old?.id ?: UUID.nameUUIDFromBytes("$taskId:$hash".toByteArray(Charsets.UTF_8)).toString()
        var prepared: VideoRow? = null
        if (old == null) prepared = media.adoptTransfer(file ?: error("视频尚未接收完整"), id,
            item["name"].asString, hash, item["size"].asLong, item["duration_ms"].asLong, folder)
        if (old != null && action == "overwrite") journal.put("backup:$taskId:$id", snapshot(old))
        try {
            db.runInTransaction {
                if (old != null && packageRoot != null) requireUnlinked(id)
                if (old != null) require(stateDigest(requireNotNull(dao.video(id))) == expectedDigest) { "接收确认后本机资料已改变，请重新确认" }
                if (old == null) dao.addVideo(prepared!!)
                if (packageRoot != null) {
                    val current = dao.video(id) ?: error("视频已移除")
                    val difference = DurationMatch.difference(media.duration(android.net.Uri.parse(current.uri)), expectedDuration)
                    if (old != null && old.subtitleCount > 0) require(action == "overwrite") { "已有资料，需要确认覆盖" }
                    clear(id)
                    val modes = mutableMapOf<String, String>()
                    val schemes = packageRoot["analysis_runs"].asJsonArray.map {
                        val run = it.asJsonObject; val origin = run["analysis_mode"].asString
                        val mapped = if (origin.startsWith("custom_")) "custom_${UUID.randomUUID().toString().replace("-", "")}" else origin
                        modes[origin] = mapped
                        SchemeRow(id, mapped, run["name"].asString, run["scheme_revision"].asInt)
                    }
                    val subtitles = packageRoot["subtitles"].asJsonArray.map {
                        val s = it.asJsonObject
                        SubtitleRow(id, s["id"].asInt, s["start_ms"].asLong, s["end_ms"].asLong, s["text"].asString, s["words"].toString())
                    }
                    val markers = packageRoot["markers"].asJsonArray.map {
                        val m = it.asJsonObject.deepCopy()
                        m.addProperty("analysis_mode", modes.getValue(m["analysis_mode"].asString))
                        MarkerRow(UUID.randomUUID().toString(), id, m.toString())
                    }
                    dao.addSchemes(schemes); dao.addSubtitles(subtitles); dao.addMarkers(markers)
                    dao.addReceipt(ReceiptRow(id, ShareValidator.digest(packageRoot),
                        """{"differenceMs":$difference,"toleranceMs":100}"""))
                    dao.updateVideo(current.copy(durationMs = expectedDuration, subtitleCount = subtitles.size,
                        markerCount = markers.size, transcriptionModel = packageRoot["transcription_model"].asString))
                }
                val saved = dao.video(id)!!
                dao.addTransferCommit(LinkCommitRow(taskId, hash, id, saved.subtitleCount, saved.markerCount))
            }
        } catch (e: Exception) { if (prepared != null) media.removeFiles(prepared!!); throw e }
        return dao.video(id)!!
    }
}
