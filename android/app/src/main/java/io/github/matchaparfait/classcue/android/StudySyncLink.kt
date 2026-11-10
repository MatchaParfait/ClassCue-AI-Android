package io.github.matchaparfait.classcue.android

import com.google.gson.*
import java.util.UUID

class StudySyncLink(
    private val db: LibraryDatabase,
    private val journal: LinkJournal,
    private val ownPeer: String,
    private val publish: (LinkTree, String, String, String, String, JsonObject) -> Unit,
    private val read: (LinkTree, String, String, String, String) -> LinkProtocol.Message?
) {
    private val store = StudySyncStore(db)
    private val dao = db.dao()
    private fun obj(vararg entries: Pair<String, Any?>) = JsonObject().apply {
        entries.forEach { (key, value) -> add(key, LinkProtocol.gson.toJsonTree(value)) }
    }
    private fun save(task: JsonObject) = journal.put("sync:${task["id"].asString}", task)
    private val terminal = setOf("completed", "rejected")
    fun snapshots(): List<JsonObject> = journal.entries("sync:").map { (_, task) ->
        task.deepCopy().apply { remove("request"); remove("receipt") }
    }
    fun peers(): List<JsonObject> = journal.entries("peer:").map { (_, peer) ->
        val videos = dao.videos()
        obj("peer_id" to peer["peer_id"], "linked" to videos.count { store.linked(peer["peer_id"].asString, it.id) },
            "unlinked" to videos.count { !store.linked(peer["peer_id"].asString, it.id) })
    }
    fun start(peerId: String) {
        val peer = requireNotNull(journal.get("peer:$peerId")) { "请先与电脑配对" }
        val existing = journal.entries("sync:").map { it.second }
        var started = 0
        for (video in dao.videos()) {
            if (!store.linked(peerId, video.id)) continue
            if (existing.any { it["peer_id"].asString == peerId && it["video_id"].asString == video.id &&
                    it["state"].asString !in terminal }) continue
            val request = store.request(peerId, video.id)
            val id = UUID.randomUUID().toString()
            save(obj("id" to id, "peer_id" to peerId, "peer_name" to peer["name"], "video_id" to video.id,
                "name" to video.name, "direction" to "outgoing", "state" to "waiting_peer",
                "request" to request, "request_digest" to StudySyncProtocol.digest(request),
                "created_at" to System.currentTimeMillis()))
            started++
        }
        require(started > 0) { "没有可发起的同步：请先在支持学习修改同步的电脑端关联视频，或处理当前任务" }
    }
    private fun plan(task: JsonObject, choices: Map<String, String> = emptyMap()): StudySyncStore.Plan {
        val request = task["request"].asJsonObject
        return if (task["direction"].asString == "incoming") store.preview(task["peer_id"].asString, request, choices)
        else store.previewReceipt(request["document"].asJsonObject, task["receipt"].asJsonObject, choices)
    }
    private fun preview(task: JsonObject) {
        val plan = plan(task)
        val records = StudySyncProtocol.records(plan.local)
        val aligned = records.mapKeys { plan.aliases[it.key] ?: it.key }
        val remote = StudySyncProtocol.records(if (task["direction"].asString == "incoming")
            task["request"].asJsonObject["document"].asJsonObject else task["receipt"].asJsonObject)
        var added = 0; var removed = 0; var edited = 0
        StudySyncProtocol.records(plan.merged.document).forEach { (id, record) ->
            val old = aligned[id]
            if (old == null) added++ else if (record["removed"] != old["removed"] && record["removed"].asBoolean) removed++
            else if (record != old.deepCopy().apply {
                addProperty("id", id)
                if (plan.aliases.isNotEmpty()) remote[id]?.let { add("mode", it["mode"].deepCopy()) }
            }) edited++
        }
        task.addProperty("local_digest", StudySyncProtocol.digest(plan.local))
        task.addProperty("state", "awaiting_confirmation")
        task.add("preview", obj("added" to added, "removed" to removed, "edited" to edited,
            "conflicts" to plan.merged.conflicts.map { conflict ->
                val fields = if (conflict.fields == listOf("removed")) listOf("removed", "title", "note", "user_start_ms", "importance") else conflict.fields
                fun selected(record: JsonObject?) = JsonObject().apply { fields.forEach { field -> add(field, record?.get(field)?.deepCopy() ?: JsonNull.INSTANCE) } }
                obj("id" to conflict.id, "title" to conflict.title, "fields" to fields,
                    "local" to selected(aligned[conflict.id]), "remote" to selected(remote[conflict.id]))
            },
            "bootstrap" to task["request"].asJsonObject["bootstrap"]))
        task.remove("error"); save(task)
    }
    fun refresh(id: String) {
        val task = requireNotNull(journal.get("sync:$id")) { "同步任务不存在" }
        require(task["state"].asString == "awaiting_confirmation") { "此任务无需刷新预览" }
        preview(task)
    }
    fun accept(id: String, choices: Map<String, String>, tree: LinkTree) {
        val task = requireNotNull(journal.get("sync:$id")) { "同步任务不存在" }
        require(task["state"].asString == "awaiting_confirmation") { "此同步已确认" }
        val expected = task["local_digest"].asString
        val peer = task["peer_id"].asString
        val request = task["request"].asJsonObject
        if (task["direction"].asString == "incoming") {
            val result = store.accept(peer, id, request, expected, choices)
            task.add("receipt", result); task.addProperty("state", "awaiting_ack"); task.remove("error"); save(task)
            publishReceipt(tree, task)
        } else {
            store.acceptReceipt(peer, id, request, task["receipt"].asJsonObject, expected, choices)
            task.addProperty("state", "completed"); task.remove("error"); save(task)
            publishAck(tree, task)
        }
    }
    fun reject(id: String, tree: LinkTree) {
        val task = requireNotNull(journal.get("sync:$id")) { "同步任务不存在" }
        require(task["direction"].asString == "incoming" && task["state"].asString == "awaiting_confirmation") { "已保存的同步不能拒绝" }
        task.addProperty("state", "rejected"); save(task); publishRejection(tree, task)
    }
    private fun publishReceipt(tree: LinkTree, task: JsonObject) {
        val id = task["id"].asString
        publish(tree, "sync/$id/receipt.json", "sync_receipt", id, task["peer_id"].asString,
            obj("request_digest" to task["request_digest"], "document" to task["receipt"]))
    }
    private fun publishAck(tree: LinkTree, task: JsonObject) {
        val id = task["id"].asString
        publish(tree, "sync/$id/ack.json", "sync_ack", id, task["peer_id"].asString,
            obj("request_digest" to task["request_digest"], "document_digest" to StudySyncProtocol.digest(task["receipt"])))
    }
    private fun publishRejection(tree: LinkTree, task: JsonObject) {
        val id = task["id"].asString
        publish(tree, "sync/$id/rejected.json", "sync_rejected", id, task["peer_id"].asString,
            obj("request_digest" to task["request_digest"],
                "message" to (task["rejection_message"]?.asString ?: "用户未接收此次学习修改")))
    }
    fun forget(peer: String) {
        journal.entries("sync:").filter { it.second["peer_id"].asString == peer }.forEach { (id, _) -> journal.remove(id) }
    }
    fun tick(tree: LinkTree) {
        for (directory in tree.listPath("sync").filter { it.directory }) {
            val id = directory.name
            if (!StudySyncProtocol.uuidPattern.matches(id) || journal.get("sync:$id") != null) continue
            var validatedTask: JsonObject? = null
            try {
                val bytes = tree.read("sync/$id/request.json") ?: continue
                val envelope = LinkProtocol.verify(bytes)
                val peer = journal.get("peer:${envelope.sender}") ?: continue
                val message = read(tree, "sync/$id/request.json", "sync_request", id, peer["public_key"].asString) ?: continue
                require(message.body["recipient"].asString == ownPeer)
                val task = obj("id" to id, "peer_id" to message.sender, "peer_name" to peer["name"],
                    "video_id" to "", "name" to "学习修改", "direction" to "incoming",
                    "state" to "awaiting_confirmation", "request" to message.data,
                    "request_digest" to StudySyncProtocol.digest(message.data), "created_at" to System.currentTimeMillis())
                validatedTask = task
                val document = store.validateRequest(message.data)
                val video = store.videoFor(document)
                task.addProperty("video_id", video.id); task.addProperty("name", video.name)
                val pending = journal.entries("sync:").map { it.second }.find {
                    it["peer_id"].asString == message.sender && it["video_id"].asString == video.id &&
                        it["state"].asString !in terminal
                }
                if (pending != null) {
                    // Simultaneous requests use one deterministic winner on both peers.
                    if (pending["direction"].asString != "outgoing" || pending["state"].asString != "waiting_peer" ||
                        pending["id"].asString < id) continue
                    pending.addProperty("state", "rejected")
                    pending.addProperty("error", "已合并到对端同时发起的同步"); save(pending)
                }
                val replay = store.replay(message.sender, id, message.data)
                if (replay != null) {
                    task.add("receipt", replay); task.addProperty("state", "awaiting_ack"); save(task)
                } else { preview(task) }
            } catch (e: Exception) {
                // Malformed untrusted files must not starve other videos or course transfers.
                // A transient provider/database error remains discoverable on the next tick.
                if (e is IllegalArgumentException || e is JsonParseException || e is IllegalStateException) validatedTask?.let {
                    val message = e.message ?: "同步请求无效"
                    it.addProperty("state", "rejected"); it.addProperty("error", message)
                    it.addProperty("rejection_message", message); save(it)
                }
            }
        }
        for ((_, task) in journal.entries("sync:")) {
            val peer = journal.get("peer:${task["peer_id"].asString}") ?: continue
            val id = task["id"].asString
            val key = peer["public_key"].asString
            try {
                val incoming = task["direction"].asString == "incoming"
                var state = task["state"].asString
                if (state == "awaiting_confirmation") {
                    store.replay(task["peer_id"].asString, id, task["request"].asJsonObject)?.let { saved ->
                        task.add("receipt", saved)
                        state = if (incoming) "awaiting_ack" else "completed"
                        task.addProperty("state", state); task.addProperty("published_at", 0); save(task)
                    }
                }
                if (incoming) {
                    val message = read(tree, "sync/$id/request.json", "sync_request", id, key) ?: continue
                    require(StudySyncProtocol.digest(message.data) == task["request_digest"].asString) { "同步请求在确认后被改变" }
                    if (state == "awaiting_ack") {
                        val ack = read(tree, "sync/$id/ack.json", "sync_ack", id, key)
                        if (ack != null) {
                            require(ack.data.keySet() == setOf("request_digest", "document_digest") &&
                                ack.data["request_digest"] == task["request_digest"] &&
                                ack.data["document_digest"].asString == StudySyncProtocol.digest(task["receipt"])) { "同步确认回执不匹配" }
                            task.addProperty("state", "completed"); task.remove("error"); save(task); continue
                        }
                    }
                } else if (state == "waiting_peer") {
                    val rejection = read(tree, "sync/$id/rejected.json", "sync_rejected", id, key)
                    if (rejection != null) {
                        require(rejection.data.keySet() == setOf("request_digest", "message") &&
                            rejection.data["request_digest"] == task["request_digest"]) { "同步拒绝回执不匹配" }
                        task.addProperty("state", "rejected")
                        task.addProperty("error", StudySyncProtocol.text(rejection.data, "message", 2000)); save(task); continue
                    }
                    val receipt = read(tree, "sync/$id/receipt.json", "sync_receipt", id, key)
                    if (receipt != null) {
                        require(receipt.data.keySet() == setOf("request_digest", "document") &&
                            receipt.data["request_digest"] == task["request_digest"]) { "同步回执不匹配" }
                        task.add("receipt", StudySyncProtocol.validate(receipt.data["document"].asJsonObject))
                        preview(task)
                        if (task["preview"].asJsonObject["conflicts"].asJsonArray.isEmpty())
                            accept(id, emptyMap(), tree)
                        continue
                    }
                }
                if (System.currentTimeMillis() - (task["published_at"]?.asLong ?: 0L) < 10000) continue
                when {
                    incoming && state == "awaiting_ack" -> publishReceipt(tree, task)
                    incoming && state == "rejected" -> publishRejection(tree, task)
                    !incoming && state == "completed" -> publishAck(tree, task)
                    !incoming && state == "waiting_peer" ->
                        publish(tree, "sync/$id/request.json", "sync_request", id, task["peer_id"].asString, task["request"].asJsonObject)
                    else -> continue
                }
                task.addProperty("published_at", System.currentTimeMillis()); task.remove("error"); save(task)
            } catch (e: Exception) {
                task.addProperty("error", e.message ?: "同步连接暂不可用"); save(task)
            }
        }
    }
}
