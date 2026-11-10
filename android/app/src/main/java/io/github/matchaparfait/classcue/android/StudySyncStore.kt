package io.github.matchaparfait.classcue.android

import com.google.gson.*
import java.util.UUID

class StudySyncStore(private val db: LibraryDatabase) {
    private val dao = db.dao()
    private fun json(text: String) = JsonParser.parseString(text).asJsonObject
    private fun encode(value: JsonObject) = LinkProtocol.gson.toJson(value)
    fun linked(peer: String, video: String) = dao.syncBase(peer, video) != null
    fun linked(video: String) = dao.syncBases(video).isNotEmpty()
    fun export(videoId: String): JsonObject = db.runInTransaction<JsonObject> {
        val video = requireNotNull(dao.video(videoId)) { "同步视频不存在" }
        val subtitles = dao.subtitles(videoId, 0, 100000)
        require(subtitles.size == video.subtitleCount) { "字幕读取不完整" }
        val transcript = JsonArray().apply {
            subtitles.forEach { s -> add(JsonObject().apply {
                addProperty("id", s.segmentId); addProperty("start_ms", s.startMs)
                addProperty("end_ms", s.endMs); addProperty("text", s.text)
            }) }
        }
        val schemes = dao.schemes(videoId).associateBy { it.mode }
        val records = dao.markers(videoId).map { original ->
            val row = if (original.syncId.isBlank()) original.copy(syncId = UUID.randomUUID().toString()).also { dao.updateMarker(it) } else original
            val payload = json(row.payload)
            val scheme = requireNotNull(schemes[payload["analysis_mode"].asString]) { "考点缺少方案记录" }
            JsonObject().apply {
                addProperty("id", row.syncId)
                addProperty("kind", if (scheme.mode == "question_extraction") "question" else "point")
                addProperty("origin", row.origin)
                addProperty("mode", scheme.syncMode.ifBlank { scheme.mode })
                addProperty("scheme_name", StudySyncProtocol.builtinNames[scheme.mode] ?: scheme.name)
                addProperty("scheme_revision", if (scheme.mode in StudySyncProtocol.builtinNames) 0 else scheme.revision)
                for (field in listOf("start_ms", "end_ms", "title", "note", "source_quote", "trigger_phrase", "confidence"))
                    add(field, payload[field].deepCopy())
                add("user_start_ms", payload["user_start_ms"]?.deepCopy() ?: JsonNull.INSTANCE)
                addProperty("importance", payload["importance"]?.asString ?: "standard")
                addProperty("removed", row.excluded)
                addProperty("anchor", StudySyncProtocol.anchor(this))
            }
        }
        val document = JsonObject().apply {
            addProperty("format", "classcue-study-sync"); addProperty("version", 1)
            addProperty("video_sha256", video.hash); addProperty("duration_ms", video.durationMs)
            addProperty("transcript_digest", StudySyncProtocol.digest(transcript))
            add("records", JsonArray().apply { records.sortedBy { it["id"].asString }.forEach { add(it) } })
        }
        StudySyncProtocol.validate(document)
    }
    fun request(peer: String, videoId: String): JsonObject {
        val base = requireNotNull(dao.syncBase(peer, videoId)) { "此视频尚未与电脑建立同步基线，请先在电脑端关联" }
        return JsonObject().apply {
            addProperty("bootstrap", false)
            addProperty("base_digest", StudySyncProtocol.digest(json(base.document)))
            add("document", export(videoId))
        }
    }
    data class Plan(val local: JsonObject, val merged: StudySyncProtocol.Merge, val aliases: Map<String, String>)
    fun validateRequest(request: JsonObject): JsonObject {
        require(request.keySet() == setOf("bootstrap", "base_digest", "document")) { "同步请求字段无效" }
        val bootstrap = StudySyncProtocol.bool(request, "bootstrap")
        if (bootstrap) require(request["base_digest"].isJsonNull) { "首次关联不能携带旧基线" }
        else require(StudySyncProtocol.text(request, "base_digest", 64).matches(Regex("[a-f0-9]{64}"))) { "同步基线无效" }
        require(request["document"].isJsonObject) { "同步文档无效" }
        return StudySyncProtocol.validate(request["document"].asJsonObject)
    }
    fun videoFor(document: JsonObject): VideoRow =
        requireNotNull(dao.byHash(document["video_sha256"].asString)) { "请先传输此视频与字幕，再同步学习修改" }
    fun preview(peer: String, request: JsonObject, choices: Map<String, String> = emptyMap()): Plan {
        val remote = validateRequest(request)
        val video = videoFor(remote)
        val local = export(video.id)
        val base = dao.syncBase(peer, video.id)
        val bootstrap = request["bootstrap"].asBoolean
        require((base == null) == bootstrap) { "同步关联状态不同，请在电脑端重新核对基线" }
        require(!bootstrap || dao.syncBases(video.id).isEmpty()) { "此视频已关联另一台电脑，当前版本同一视频只能关联一台电脑" }
        if (base != null) require(StudySyncProtocol.digest(json(base.document)) == request["base_digest"].asString) {
            "上次同步尚未确认或基线不一致，请重试原同步任务"
        }
        val aligned = if (bootstrap) StudySyncProtocol.alignBootstrap(local, remote)
            else StudySyncProtocol.Alignment(local, emptyMap())
        return Plan(local, StudySyncProtocol.merge(base?.let { json(it.document) }, aligned.document, remote, choices), aligned.aliases)
    }
    fun previewReceipt(sent: JsonObject, remote: JsonObject, choices: Map<String, String> = emptyMap()): Plan {
        StudySyncProtocol.validate(remote)
        val video = videoFor(sent)
        val local = export(video.id)
        return Plan(local, StudySyncProtocol.merge(sent, local, remote, choices), emptyMap())
    }
    private fun apply(videoId: String, document: JsonObject, aliases: Map<String, String>) {
        val existing = dao.markers(videoId).associateBy { aliases[it.syncId] ?: it.syncId }
        val schemes = dao.schemes(videoId).toMutableList()
        StudySyncProtocol.records(document).values.forEach { record ->
            val id = record["id"].asString
            val old = existing[id]
            val wireMode = record["mode"].asString
            var scheme = schemes.find { (it.syncMode.ifBlank { it.mode }) == wireMode }
            if (scheme == null && old != null) {
                scheme = schemes.find { it.mode == json(old.payload)["analysis_mode"].asString }
                if (scheme != null) {
                    val updated = scheme.copy(syncMode = wireMode)
                    dao.updateScheme(updated); schemes[schemes.indexOf(scheme)] = updated; scheme = updated
                }
            }
            if (scheme == null) {
                val mode = if (wireMode.startsWith("custom_")) "custom_${UUID.randomUUID().toString().replace("-", "")}" else wireMode
                scheme = SchemeRow(videoId, mode, record["scheme_name"].asString, record["scheme_revision"].asInt, wireMode)
                dao.addSchemes(listOf(scheme)); schemes.add(scheme)
            }
            if (wireMode !in StudySyncProtocol.builtinNames &&
                (scheme.name != record["scheme_name"].asString || scheme.revision != record["scheme_revision"].asInt)) {
                val updated = scheme.copy(name = record["scheme_name"].asString, revision = record["scheme_revision"].asInt)
                dao.updateScheme(updated); schemes[schemes.indexOf(scheme)] = updated; scheme = updated
            }
            val payload = JsonObject().apply {
                for (key in listOf("start_ms", "end_ms", "title", "note", "source_quote", "trigger_phrase", "confidence", "user_start_ms", "importance"))
                    add(key, record[key].deepCopy())
                addProperty("analysis_mode", scheme!!.mode)
            }
            val row = MarkerRow(old?.id ?: UUID.randomUUID().toString(), videoId, encode(payload),
                record["removed"].asBoolean, id, record["origin"].asString)
            if (old == null) dao.addMarkers(listOf(row)) else dao.updateMarker(row)
        }
        val video = requireNotNull(dao.video(videoId))
        dao.updateVideo(video.copy(markerCount = dao.markers(videoId).count { !it.excluded }))
    }
    fun replay(peer: String, id: String, request: JsonObject): JsonObject? {
        val saved = dao.syncReceipt(id) ?: return null
        require(saved.peerId == peer && saved.requestDigest == StudySyncProtocol.digest(request)) { "同步任务编号被不同内容复用" }
        return json(saved.document)
    }
    fun accept(peer: String, id: String, request: JsonObject, expectedLocal: String, choices: Map<String, String>): JsonObject =
        db.runInTransaction<JsonObject> {
            replay(peer, id, request)?.let { return@runInTransaction it }
            val plan = preview(peer, request, choices)
            require(StudySyncProtocol.digest(plan.local) == expectedLocal) { "预览后本机资料已改变，请刷新同步预览" }
            require(plan.merged.conflicts.isEmpty()) { "请先处理全部同步冲突" }
            val video = videoFor(plan.local)
            apply(video.id, plan.merged.document, plan.aliases)
            // The baseline must describe exactly what both peers will acknowledge.
            require(export(video.id) == plan.merged.document) { "同步方案映射不一致，未保存修改" }
            dao.saveSyncBase(SyncBaseRow(peer, video.id, encode(plan.merged.document)))
            dao.addSyncReceipt(SyncReceiptRow(id, peer, video.id, StudySyncProtocol.digest(request), encode(plan.merged.document)))
            plan.merged.document
        }
    fun acceptReceipt(peer: String, id: String, request: JsonObject, remote: JsonObject,
                      expectedLocal: String, choices: Map<String, String>) {
        db.runInTransaction {
            replay(peer, id, request)?.let {
                require(it == remote) { "同步回执内容已改变" }
                return@runInTransaction
            }
            val plan = previewReceipt(request["document"].asJsonObject, remote, choices)
            require(StudySyncProtocol.digest(plan.local) == expectedLocal) { "预览后本机资料已改变，请刷新同步预览" }
            require(plan.merged.conflicts.isEmpty()) { "请处理回执与新编辑的冲突" }
            val video = videoFor(plan.local)
            apply(video.id, plan.merged.document, emptyMap())
            require(export(video.id) == plan.merged.document) { "同步结果校验失败，未保存修改" }
            dao.saveSyncBase(SyncBaseRow(peer, video.id, encode(remote)))
            dao.addSyncReceipt(SyncReceiptRow(id, peer, video.id, StudySyncProtocol.digest(request), encode(remote)))
        }
    }
}
