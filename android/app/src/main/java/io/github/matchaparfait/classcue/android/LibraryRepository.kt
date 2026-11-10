package io.github.matchaparfait.classcue.android

import android.content.Context
import com.google.gson.JsonObject
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

class LibraryRepository(private val context: Context, private val media: MediaAccess) {
    private val db = LibraryDatabase.get(context)
    private val dao = db.dao()
    private val preferences = Preferences(context)
    fun video(id: String) = dao.video(id) ?: error("视频不存在")
    fun videoJson(v: VideoRow) = JSONObject().put("id", v.id).put("name", v.name).put("hash", v.hash)
        .put("size", v.size).put("durationMs", v.durationMs).put("addedAt", v.addedAt)
        .put("folderId", v.folderId ?: JSONObject.NULL).put("copied", v.copied)
        .put("subtitleCount", v.subtitleCount).put("markerCount", dao.markers(v.id).count { !it.excluded })
        .put("positionMs", v.positionMs).put("available", media.exists(v))
        .put("thumbnailUrl", if (v.thumbnail) "/__classcue_thumbnail/${v.id}" else JSONObject.NULL)
    private fun folderJson(f: FolderRow) = JSONObject().put("id", f.id).put("name", f.name).put("parentId", f.parentId ?: JSONObject.NULL)
    private fun markerJson(m: MarkerRow) = JSONObject(m.payload).put("id", m.id).put("excluded", m.excluded).put("origin", m.origin)
    fun nullable(data: JSONObject, key: String): String? = if (!data.has(key) || data.isNull(key)) null else data.getString(key)
    private fun title(data: JSONObject) = data.getString("name").trim().also { require(it.isNotEmpty() && it.length <= 200) { "名称应为 1 至 200 字" } }
    private fun requireFolder(id: String?) { if (id != null) require(dao.folder(id) != null) { "文件夹不存在" } }
    fun execute(action: String, data: JSONObject): JSONObject = when (action) {
        "listLibrary" -> {
            val folderId = nullable(data, "folderId")
            requireFolder(folderId)
            val sort = data.optString("sort", "time")
            val rows = dao.videos().filter { it.folderId == folderId }.let { rows ->
                when (sort) { "name" -> rows.sortedBy { it.name.lowercase() }; "progress" -> rows.sortedByDescending { it.positionMs.toDouble() / it.durationMs }; else -> rows.sortedByDescending { it.addedAt } }
            }
            val crumbs = mutableListOf<FolderRow>()
            var current = folderId
            while (current != null) { val f = dao.folder(current) ?: break; crumbs.add(0, f); current = f.parentId }
            JSONObject().put("videos", JSONArray(rows.map { videoJson(it) }))
                .put("folders", JSONArray(dao.folders().filter { it.parentId == folderId }.map { folderJson(it) }))
                .put("breadcrumbs", JSONArray(crumbs.map { folderJson(it) }))
        }
        "createFolder" -> {
            val parent = nullable(data, "parentId"); requireFolder(parent)
            val row = FolderRow(UUID.randomUUID().toString(), title(data), parent)
            dao.addFolder(row); folderJson(row)
        }
        "renameFolder" -> {
            val row = dao.folder(data.getString("id")) ?: error("文件夹不存在")
            dao.updateFolder(row.copy(name = title(data))); JSONObject()
        }
        "deleteFolder" -> {
            val row = dao.folder(data.getString("id")) ?: error("文件夹不存在")
            db.runInTransaction { dao.ungroupVideos(row.id, null); dao.ungroupFolders(row.id, null); dao.deleteFolder(row.id) }
            JSONObject()
        }
        "renameVideo" -> { val v = video(data.getString("id")); dao.updateVideo(v.copy(name = title(data))); JSONObject() }
        "moveVideo" -> {
            val v = video(data.getString("id")); val folder = nullable(data, "folderId"); requireFolder(folder)
            dao.updateVideo(v.copy(folderId = folder)); JSONObject()
        }
        "removeVideo" -> {
            val v = video(data.getString("id"))
            db.runInTransaction {
                dao.deleteSyncBases(v.id); dao.deleteSyncReceipts(v.id)
                dao.deleteReceipt(v.id); dao.deleteSubtitles(v.id); dao.deleteMarkers(v.id); dao.deleteSchemes(v.id); dao.deleteVideo(v.id)
            }
            media.removeFiles(v)
            JSONObject()
        }
        "getStudy" -> {
            val v = video(data.getString("videoId"))
            val markers = dao.markers(v.id)
            JSONObject().put("video", videoJson(v)).put("markers", JSONArray(markers.map { markerJson(it) }))
                .put("runs", JSONArray(dao.schemes(v.id).map { s ->
                    JSONObject().put("mode", s.mode).put("name", s.name).put("count", markers.count { !it.excluded && JSONObject(it.payload).getString("analysis_mode") == s.mode })
                }))
        }
        "getSubtitles" -> {
            val v = video(data.getString("videoId"))
            val rows = dao.subtitles(v.id, data.optInt("offset", 0).coerceAtLeast(0), data.optInt("limit", 500).coerceIn(1, 1000))
            JSONObject().put("total", v.subtitleCount).put("subtitles", JSONArray(rows.map {
                JSONObject().put("id", it.segmentId).put("start_ms", it.startMs).put("end_ms", it.endMs).put("text", it.text)
            }))
        }
        "createMarker" -> db.runInTransaction<JSONObject> {
            val v = video(data.getString("videoId"))
            val kind = data.getString("kind")
            require(kind in setOf("point", "question")) { "新增条目类型无效" }
            require(dao.markers(v.id).size < 20000) { "此视频的学习条目已达上限" }
            val inputTime = data.getLong("timeMs")
            require(inputTime in 0..v.durationMs && v.durationMs > 0) { "定位时间越界" }
            val time = inputTime.coerceAtMost(v.durationMs - 1)
            val name = title(data)
            val note = data.optString("note", "")
            require(note.length <= 100000) { "备注过长" }
            val mode = if (kind == "question") "question_extraction" else "custom_manual_points"
            if (dao.schemes(v.id).none { it.mode == mode })
                dao.addSchemes(listOf(SchemeRow(v.id, mode, if (kind == "question") "考题" else "手动考点", 0)))
            val id = UUID.randomUUID().toString()
            val payload = JSONObject().put("start_ms", time).put("end_ms", time + 1).put("title", name)
                .put("note", note).put("source_quote", dao.subtitleAt(v.id, time)?.text ?: "")
                .put("trigger_phrase", "MANUAL-$kind:$id").put("confidence", 1.0).put("analysis_mode", mode)
                .put("user_start_ms", JSONObject.NULL).put("importance", "standard")
            val saved = MarkerRow(id, v.id, payload.toString(), syncId = UUID.randomUUID().toString(), origin = "manual")
            dao.addMarkers(listOf(saved))
            dao.updateVideo(v.copy(markerCount = dao.markers(v.id).count { !it.excluded }))
            markerJson(saved)
        }
        "updateMarker" -> db.runInTransaction<JSONObject> {
            val m = dao.marker(data.getString("id")) ?: error("考点不存在")
            val payload = JSONObject(m.payload)
            if (data.has("title")) {
                val name = data.getString("title").trim()
                require(name.isNotEmpty() && name.length <= 2000) { "标题应为 1 至 2000 字" }
                payload.put("title", name)
            }
            if (data.has("note")) {
                val note = data.getString("note")
                require(note.length <= 100000) { "备注过长" }
                payload.put("note", note)
            }
            if (data.has("importance")) {
                val level = data.getString("importance")
                require(level in setOf("standard", "important", "critical")) { "重要程度无效" }
                payload.put("importance", level)
            }
            if (data.has("userStartMs")) {
                if (data.isNull("userStartMs")) payload.put("user_start_ms", JSONObject.NULL) else {
                    val time = data.getLong("userStartMs")
                    require(time in 0..video(m.videoId).durationMs) { "跳转时间越界" }
                    payload.put("user_start_ms", time)
                }
            }
            val saved = m.copy(payload = payload.toString(), excluded = if (data.has("excluded")) data.getBoolean("excluded") else m.excluded)
            dao.updateMarker(saved)
            val v = video(m.videoId)
            dao.updateVideo(v.copy(markerCount = dao.markers(v.id).count { !it.excluded }))
            markerJson(saved)
        }
        "saveProgress" -> {
            val v = video(data.getString("videoId"))
            dao.savePosition(v.id, data.getLong("positionMs")); JSONObject()
        }
        "getPreferences" -> preferences.get()
        "savePreferences" -> { preferences.save(data); preferences.get() }
        "search" -> search(data.getString("query"), data.optInt("offset", 0).coerceAtLeast(0))
        else -> error("不支持的本地操作")
    }
    private fun search(query: String, offset: Int): JSONObject {
        val q = query.trim().take(200)
        if (q.isEmpty()) return JSONObject().put("hits", JSONArray()).put("more", false)
        val videos = dao.videos().associateBy { it.id }
        val hits = mutableListOf<JSONObject>()
        fun add(v: VideoRow, kind: String, text: String, time: Long) {
            hits.add(JSONObject().put("videoId", v.id).put("videoName", v.name).put("kind", kind).put("text", text).put("timeMs", time))
        }
        videos.values.filter { it.name.contains(q, true) }.forEach { add(it, "video", it.name, 0) }
        dao.allMarkers().filter { !it.excluded }.forEach { m ->
            val p = JSONObject(m.payload)
            if (listOf("title", "note", "source_quote").any { p.optString(it).contains(q, true) }) videos[m.videoId]?.let {
                add(it, "marker", p.getString("title"), if (p.isNull("user_start_ms")) p.getLong("start_ms") else p.getLong("user_start_ms"))
            }
        }
        val escaped = q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
        // Pull only the prefix needed to serve this page, not all subtitle text.
        dao.searchSubtitles("%$escaped%", 0, offset + 51).forEach { s -> videos[s.videoId]?.let { add(it, "subtitle", s.text, s.startMs) } }
        return JSONObject().put("hits", JSONArray(hits.drop(offset).take(50))).put("more", hits.size > offset + 50)
    }
}
