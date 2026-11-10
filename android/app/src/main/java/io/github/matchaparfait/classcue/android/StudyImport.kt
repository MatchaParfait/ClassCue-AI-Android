package io.github.matchaparfait.classcue.android

import android.content.Context
import android.net.Uri
import com.google.gson.JsonObject
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

class StudyImport(private val context: Context, private val media: MediaAccess) {
    private val db = LibraryDatabase.get(context)
    private val dao = db.dao()
    private data class Preview(val root: JsonObject, val hash: String, val videoId: String, val created: Long)
    private val previews = HashMap<String, Preview>()
    fun preview(uri: Uri, requestedVideoId: String?): JSONObject {
        val bytes = context.contentResolver.openInputStream(uri)?.use {
            val data = it.readNBytes(ShareValidator.MAX_BYTES + 1)
            require(data.size <= ShareValidator.MAX_BYTES) { "学习包超过 32 MiB" }
            data
        } ?: error("无法读取学习包")
        media.checkCancelled()
        val root = ShareValidator.parse(bytes)
        val metadata = root["video"].asJsonObject
        val v = if (requestedVideoId != null) dao.video(requestedVideoId) else dao.byHash(metadata["sha256"].asString)
        requireNotNull(v) { "请先导入对应的同一份视频，再选择学习包" }
        require(v.hash == metadata["sha256"].asString && v.size == metadata["size"].asLong) { "分享包与所选视频不匹配" }
        media.verify(v)
        val measured = media.duration(Uri.parse(v.uri))
        val difference = DurationMatch.difference(measured, metadata["duration_ms"].asLong)
        val hash = ShareValidator.digest(root)
        val receipt = dao.receipt(v.id)
        val duplicate = receipt?.packageHash == hash
        val blocked = !duplicate && (receipt != null || v.subtitleCount > 0 || dao.schemes(v.id).isNotEmpty())
        val token = UUID.randomUUID().toString()
        previews.entries.removeAll { System.currentTimeMillis() - it.value.created > 10 * 60 * 1000 }
        previews.clear()
        previews[token] = Preview(root, hash, v.id, System.currentTimeMillis())
        return JSONObject().put("token", token).put("videoId", v.id).put("name", v.name)
            .put("durationMs", metadata["duration_ms"].asLong)
            .put("durationWarning", DurationMatch.warning(difference) ?: JSONObject.NULL)
            .put("subtitleCount", root["subtitles"].asJsonArray.size())
            .put("markerCount", root["markers"].asJsonArray.size())
            .put("runs", JSONArray(root["analysis_runs"].asJsonArray.map { r ->
                val run = r.asJsonObject
                JSONObject().put("mode", run["analysis_mode"].asString).put("name", run["name"].asString)
                    .put("count", root["markers"].asJsonArray.count { it.asJsonObject["analysis_mode"] == run["analysis_mode"] })
            }))
            .put("alreadyImported", duplicate).put("canImport", !blocked)
            .put("blockReason", if (blocked) "此视频已有字幕或考点，不能覆盖" else JSONObject.NULL)
    }
    fun confirm(token: String): JSONObject {
        val p = previews[token] ?: error("预览已失效，请重新选择学习包")
        require(System.currentTimeMillis() - p.created <= 10 * 60 * 1000) { "预览已过期，请重新校验" }
        val v = dao.video(p.videoId) ?: error("视频已移除，请重新校验")
        media.verify(v)
        val measured = media.duration(Uri.parse(v.uri))
        val expected = p.root["video"].asJsonObject["duration_ms"].asLong
        val difference = DurationMatch.difference(measured, expected)
        media.checkCancelled()
        db.runInTransaction {
            val receipt = dao.receipt(v.id)
            if (receipt?.packageHash == p.hash) return@runInTransaction
            require(receipt == null && dao.video(v.id)?.subtitleCount == 0 && dao.schemes(v.id).isEmpty()) { "此视频已有资料，未覆盖任何记录" }
            val mapping = HashMap<String, String>()
            val schemes = p.root["analysis_runs"].asJsonArray.map {
                val run = it.asJsonObject
                val old = run["analysis_mode"].asString
                val mode = if (old.startsWith("custom_")) "custom_" + UUID.randomUUID().toString().replace("-", "") else old
                mapping[old] = mode
                SchemeRow(v.id, mode, run["name"].asString, run["scheme_revision"].asInt)
            }
            val subtitles = p.root["subtitles"].asJsonArray.map {
                val s = it.asJsonObject
                SubtitleRow(v.id, s["id"].asInt, s["start_ms"].asLong, s["end_ms"].asLong, s["text"].asString, s["words"].toString())
            }
            val markers = p.root["markers"].asJsonArray.map {
                val m = it.asJsonObject.deepCopy()
                m.addProperty("analysis_mode", mapping.getValue(m["analysis_mode"].asString))
                MarkerRow(UUID.randomUUID().toString(), v.id, m.toString())
            }
            dao.addSchemes(schemes)
            dao.addSubtitles(subtitles)
            dao.addMarkers(markers)
            val diagnostics = JSONObject().put("measuredDurationMs", measured).put("packageDurationMs", expected)
                .put("differenceMs", difference).put("toleranceMs", DurationMatch.TOLERANCE_MS).toString()
            dao.addReceipt(ReceiptRow(v.id, p.hash, diagnostics))
            dao.updateVideo(v.copy(durationMs = expected, subtitleCount = subtitles.size, markerCount = markers.size,
                transcriptionModel = p.root["transcription_model"].asString))
        }
        previews.remove(token)
        return JSONObject().put("videoId", v.id)
    }
}
