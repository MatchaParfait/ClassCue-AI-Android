package io.github.matchaparfait.classcue.android

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.google.gson.*
import java.io.*
import java.security.*
import java.security.spec.ECGenParameterSpec
import java.time.Instant
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

class LinkEngine(private val context: Context) {
    val active = AtomicBoolean(false)
    private val journal = LinkJournal(context)
    private val cancelled = AtomicBoolean(false)
    private val media = MediaAccess(context, { _, _, _ -> }, cancelled)
    private val study = LinkStudyStore(context, media, journal)
    private val dao = LibraryDatabase.get(context).dao()
    private val staging = File(context.filesDir, "link-staging").apply { mkdirs() }
    private val keyAlias = "classcue-link-p256"
    private val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private val key: PrivateKey
    private val publicKey: String
    private val peerId: String
    private val sync: StudySyncLink by lazy { StudySyncLink(LibraryDatabase.get(context), journal, peerId, ::publish, ::read) }
    private var lastPublished = 0L
    private var failure = ""
    init {
        if (!keyStore.containsAlias(keyAlias)) {
            KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").apply {
                initialize(KeyGenParameterSpec.Builder(keyAlias, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1")).setDigests(KeyProperties.DIGEST_SHA256).build())
            }.generateKeyPair()
        }
        key = keyStore.getKey(keyAlias, null) as PrivateKey
        publicKey = LinkProtocol.b64(keyStore.getCertificate(keyAlias).publicKey.encoded)
        peerId = LinkProtocol.peerId(publicKey)
        journal.entries("backup:").filter { System.currentTimeMillis() - it.second["created_at"].asLong > 7L * 86400000 }
            .forEach { journal.remove(it.first) }
    }
    private fun now() = Instant.now().toString()
    private fun tree(): LinkTree = LinkTree(context, Uri.parse(journal.get("settings")?.get("tree_uri")?.asString
        ?: error("请先授权 Documents/ClassCue-Link 文件夹")))
    private fun obj(vararg pairs: Pair<String, Any?>): JsonObject = JsonObject().apply { pairs.forEach { (k, v) -> add(k, LinkProtocol.gson.toJsonTree(v)) } }
    private fun items(task: JsonObject) = task["offer"].asJsonObject["items"].asJsonArray.map { it.asJsonObject }
    private fun save(task: JsonObject) = journal.put("task:${task["id"].asString}", task)
    private fun publish(tree: LinkTree, path: String, type: String, id: String, recipient: String, data: JsonObject) {
        val sequence = maxOf(System.currentTimeMillis(), (journal.get("publish-sequence")?.get("value")?.asLong ?: 0L) + 1)
        journal.put("publish-sequence", obj("value" to sequence))
        tree.write(path, LinkProtocol.sign(obj("type" to type, "id" to id, "sender" to peerId,
            "recipient" to recipient, "sequence" to sequence, "created_at" to now(), "data" to data), key, publicKey))
    }
    private fun read(tree: LinkTree, path: String, type: String, id: String, expectedKey: String): LinkProtocol.Message? {
        val bytes = tree.read(path) ?: return null
        val message = LinkProtocol.verify(bytes, expectedKey)
        require(message.body["type"].asString == type && message.id == id && message.body["recipient"].asString == peerId) { "传输对象不匹配" }
        val stateKey = "sequence:$id:$path"
        val previous = journal.get(stateKey)?.get("value")?.asLong ?: -1L
        require(message.body["sequence"].asLong >= previous) { "过期的传输状态" }
        journal.put(stateKey, obj("value" to message.body["sequence"].asLong))
        return message
    }
    fun authorize(uri: Uri, flags: Int) {
        val needed = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        require(flags and needed == needed) { "目录必须允许读写" }
        val name = context.contentResolver.query(DocumentsUri.document(uri),
            arrayOf(android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else ""
        }
        require(name == BuildConfig.LINK_ROOT_NAME) { "请选择 Documents 下的 ${BuildConfig.LINK_ROOT_NAME} 文件夹，可在选择器中新建" }
        require(uri.authority == "com.android.externalstorage.documents" &&
            android.provider.DocumentsContract.getTreeDocumentId(uri) == "primary:Documents/${BuildConfig.LINK_ROOT_NAME}") {
            "请选择内部存储 Documents/${BuildConfig.LINK_ROOT_NAME}；其他位置无法被电脑端发现"
        }
        context.contentResolver.takePersistableUriPermission(uri, needed)
        journal.put("settings", obj("tree_uri" to uri.toString()))
        publishIdentity(tree())
    }
    private fun publishIdentity(t: LinkTree) {
        t.write("identity.json", LinkProtocol.gson.toJson(obj("format" to "classcue-link-device", "version" to 1,
            "peer_id" to peerId, "name" to Build.MODEL, "public_key" to publicKey,
            "foreground" to active.get(), "updated_at" to now(), "capabilities" to listOf("study-sync-v1"))).toByteArray(Charsets.UTF_8))
        lastPublished = System.currentTimeMillis()
    }
    fun snapshot(): JsonObject {
        val tasks = journal.entries("task:").sortedBy { it.second["created_at"]?.asString ?: "" }.map { (_, task) -> task.deepCopy().apply {
            if (has("offer")) {
                val offer = getAsJsonObject("offer")
                offer.getAsJsonArray("items")?.forEach { it.asJsonObject.remove("blocks") }
            }
            remove("sources")
        } }
        return obj("configured" to (journal.get("settings") != null), "peerId" to peerId, "name" to Build.MODEL,
            "active" to active.get(), "error" to failure, "peers" to journal.entries("peer:").map { it.second },
            "pairings" to journal.entries("pairing:").map { it.second }, "tasks" to tasks,
            "syncTasks" to sync.snapshots(), "syncPeers" to sync.peers(),
            "backups" to journal.entries("backup:").map { (id, value) -> obj("id" to id,
                "name" to value["video"].asJsonObject["name"].asString, "createdAt" to value["created_at"].asLong) })
    }
    fun execute(action: String, data: JsonObject): JsonObject {
        when (action) {
            "state" -> return snapshot()
            "pair" -> pair(data["id"].asString, data["accept"].asBoolean)
            "forgetPeer" -> {
                val forgotten = data["id"].asString
                journal.remove("peer:$forgotten")
                sync.forget(forgotten)
                journal.entries("task:").map { it.second }.filter {
                    it["peer_id"].asString == forgotten && it["state"].asString !in terminal
                }.forEach {
                    it.addProperty("state", "cancelled")
                    it.addProperty("error", "已解除配对"); save(it); cleanup(it)
                }
            }
            "send" -> createSend(data)
            "retry" -> retry(data["id"].asString)
            "accept" -> accept(data)
            "pause", "resume", "cancel" -> {
                val task = journal.get("task:${data["id"].asString}") ?: error("传输任务不存在")
                val state = when (action) { "pause" -> "paused"; "cancel" -> "cancelled"; else -> task["resume_state"]?.asString ?: if (task["direction"].asString == "incoming") "receiving" else "sending" }
                if (action == "pause" && task["state"].asString !in terminal) task.add("resume_state", task["state"].deepCopy())
                if (task["state"].asString !in terminal) {
                    task.addProperty("state", state); save(task)
                    if (action == "cancel") {
                        task.addProperty("cancel_pending", true); save(task)
                        try { publishCancellation(tree(), task) } finally { cleanup(task) }
                    }
                }
            }
            "restore" -> study.restore(data["id"].asString)
            "syncStudies" -> { tree(); sync.start(data["peer_id"].asString) }
            "refreshSync" -> sync.refresh(data["id"].asString)
            "acceptSync" -> sync.accept(data["id"].asString,
                data["choices"]?.asJsonObject?.entrySet()?.associate { it.key to it.value.asString } ?: emptyMap(), tree())
            "rejectSync" -> sync.reject(data["id"].asString, tree())
            else -> error("未知的传输操作")
        }
        return snapshot()
    }
    private val terminal = setOf("completed", "partial", "cancelled", "failed")
    private fun pair(id: String, accept: Boolean) {
        val request = journal.get("pairing:$id") ?: error("配对请求已失效")
        if (accept) journal.put("peer:${request["peer_id"].asString}", obj("peer_id" to request["peer_id"],
            "name" to request["name"], "public_key" to request["public_key"]))
        publish(tree(), "pairing/$id.response.json", "pair_response", id, request["peer_id"].asString,
            obj("request_id" to id, "accepted" to accept, "name" to Build.MODEL, "nonce" to request["nonce"]))
        journal.remove("pairing:$id"); journal.put("paired-request:$id", obj("done" to true))
    }
    fun tick() {
        if (journal.get("settings") == null) return
        try {
            val t = tree()
            if (System.currentTimeMillis() - lastPublished > 2000) publishIdentity(t)
            if (!active.get()) return
            failure = ""
            for (doc in t.listPath("pairing").take(100)) {
                if (!doc.name.endsWith(".request.json")) continue
                val id = doc.name.removeSuffix(".request.json")
                if (!id.matches(Regex("[a-f0-9-]{36}")) || journal.get("paired-request:$id") != null) continue
                if (journal.get("pairing:$id") != null) continue
                try {
                    val bytes = t.read("pairing/${doc.name}") ?: continue
                    val message = LinkProtocol.verify(bytes)
                    require(message.id == id && message.body["type"].asString == "pair_request" &&
                        message.body["recipient"].asString == peerId) { "配对请求目标无效" }
                    require(message.data["name"].asString.length in 1..200) { "设备名称无效" }
                    journal.put("pairing:$id", obj("id" to id, "peer_id" to message.sender, "public_key" to message.publicKey,
                        "name" to message.data["name"], "nonce" to message.data["nonce"],
                        "code" to LinkProtocol.pairingCode(publicKey, message.publicKey, message.data["nonce"].asString)))
                } catch (_: Exception) { failure = "已忽略未完成或无效的配对文件" }
            }
            discover(t)
            sync.tick(t)
            for ((_, task) in journal.entries("task:")) {
                if (!active.get()) break
                if (task["state"].asString in terminal && task["receipt_pending"]?.asBoolean != true) {
                    if (task["cancel_pending"]?.asBoolean == true) {
                        try { publishCancellation(t, task) } catch (_: Exception) { }
                    }
                    if (task["cleanup_pending"]?.asBoolean == true) cleanup(task)
                    continue
                }
                try {
                    val peer = journal.get("peer:${task["peer_id"].asString}") ?: continue
                    val id = task["id"].asString
                    if (read(t, "tasks/$id/cancel.json", "cancel", id, peer["public_key"].asString) != null) {
                        task.addProperty("state", "cancelled"); save(task); cleanup(task); continue
                    }
                    if (task["state"].asString == "paused") {
                        if (task["direction"].asString == "incoming") writeStatus(t, task, "paused")
                        continue
                    }
                    if (task["direction"].asString == "outgoing") sendStep(t, task, peer)
                    else receiveStep(t, task)
                } catch (e: Exception) {
                    val message = e.message ?: "连接中断"
                    if (task["direction"].asString == "outgoing" && e is IllegalArgumentException) {
                        task.addProperty("state", "failed")
                        task.addProperty("error", message)
                        task.addProperty("waiting", false); task.addProperty("cancel_pending", true); save(task)
                        try { publishCancellation(t, task) } catch (_: Exception) { }
                        cleanup(task); continue
                    }
                    if (task["direction"].asString == "incoming" && task["state"].asString == "receiving" &&
                        e is IllegalArgumentException && !message.contains("空间") && !message.contains("尚未传完")) {
                        val completed = task["completed"].asJsonArray.map { it.asString }.toSet()
                        val current = items(task).firstOrNull { it["id"].asString !in completed }
                        if (current != null) {
                            val hash = current["id"].asString
                            task["results"].asJsonArray.add(obj("id" to hash, "state" to "failed", "video_id" to null,
                                "subtitle_count" to 0, "marker_count" to 0, "message" to message))
                            task["completed"].asJsonArray.add(hash)
                            if (!task.has("errors")) task.add("errors", JsonArray())
                            task["errors"].asJsonArray.add(obj("id" to hash, "message" to message))
                        }
                    }
                    task.addProperty("error", message)
                    task.addProperty("waiting", true); save(task)
                }
            }
        } catch (e: Exception) { failure = e.message ?: "接收目录暂不可用" }
    }
    private fun discover(t: LinkTree) {
        for (directory in t.listPath("tasks").filter { it.directory }.take(1000)) {
            val id = directory.name
            if (!id.matches(Regex("[a-f0-9-]{36}")) || journal.get("task:$id") != null) continue
            try {
            val bytes = t.read("tasks/$id/offer.json") ?: continue
            val untrusted = LinkProtocol.verify(bytes)
            val peer = journal.get("peer:${untrusted.sender}") ?: continue
            val offer = read(t, "tasks/$id/offer.json", "offer", id, peer["public_key"].asString) ?: continue
            LinkProtocol.validateOffer(offer.data)
            val task = obj("id" to id, "peer_id" to offer.sender, "peer_name" to peer["name"],
                "direction" to "incoming", "state" to "awaiting_confirmation", "offer" to offer.data,
                "created_at" to offer.body["created_at"],
                "acks" to JsonArray(), "completed" to JsonArray(), "results" to JsonArray(), "bytes" to 0)
            task.add("preview", JsonArray().apply {
                items(task).forEach { item ->
                    val v = dao.byHash(item["id"].asString)
                    val digest = v?.let { study.digest(it) }
                    val same = v != null && (item["study"].isJsonNull || digest == item["study"].asJsonObject["semantic_digest"].asString)
                    add(obj("id" to item["id"], "name" to item["name"], "existing" to (v != null),
                        "conflict" to (v != null && (v.subtitleCount > 0 || dao.schemes(v.id).isNotEmpty()) && !same), "same" to same,
                        "local_digest" to v?.let { study.stateDigest(it) }, "available" to (v == null || media.exists(v))))
                }
            })
            save(task); writeStatus(t, task, "awaiting_confirmation")
            } catch (_: Exception) { failure = "已忽略未完成或无效的课程请求" }
        }
    }
    private fun accept(data: JsonObject) {
        val task = journal.get("task:${data["id"].asString}") ?: error("接收请求已失效")
        require(task["direction"].asString == "incoming" && task["state"].asString == "awaiting_confirmation") { "此任务已确认" }
        val accepted = data["accepted"].asBoolean
        val choices = data["items"]?.asJsonArray?.associate { it.asJsonObject["id"].asString to it.asJsonObject["action"].asString } ?: emptyMap()
        val preview = task["preview"].asJsonArray.associate { it.asJsonObject["id"].asString to it.asJsonObject }
        val decisions = JsonArray()
        var needed = 0L
        items(task).forEach { item ->
            val p = preview.getValue(item["id"].asString)
            val action = if (!accepted || p["same"].asBoolean) "skip" else choices[item["id"].asString] ?: if (p["conflict"].asBoolean) "skip" else "receive"
            require(action in setOf("receive", "overwrite", "skip")) { "接收选项无效" }
            require(!p["conflict"].asBoolean || action in setOf("overwrite", "skip")) { "请选择覆盖或跳过" }
            require(action == "skip" || p["available"].asBoolean) { "已有视频不可访问，请先重新关联" }
            val need = action != "skip" && !p["existing"].asBoolean
            if (need) needed += item["size"].asLong
            decisions.add(obj("id" to item["id"], "action" to action, "need_video" to need))
        }
        require(staging.usableSpace >= needed + 2L * LinkProtocol.CHUNK_SIZE) { "平板空间不足" }
        task.add("decision", obj("accepted" to accepted, "items" to decisions, "target_folder_id" to data["target_folder_id"]))
        task.addProperty("state", if (accepted) "receiving" else "cancelled")
        save(task)
        publish(tree(), "tasks/${task["id"].asString}/decision.json", "decision", task["id"].asString,
            task["peer_id"].asString, task["decision"].asJsonObject)
    }
    private fun writeStatus(t: LinkTree, task: JsonObject, state: String = task["state"].asString) {
        publish(t, "tasks/${task["id"].asString}/status.json", "status", task["id"].asString, task["peer_id"].asString,
            obj("state" to state, "acks" to task["acks"], "completed" to task["completed"],
                "errors" to (task["errors"] ?: JsonArray()), "updated_at" to now()))
    }
    private fun stageFile(task: String, item: String) = File(staging, "$task-$item.partial")
    private fun isAcked(task: JsonObject, item: String, index: Int): Boolean = task["acks"].asJsonArray.any {
        it.asJsonObject["id"].asString == item && it.asJsonObject["index"].asInt == index
    }
    private fun receiveStep(t: LinkTree, task: JsonObject) {
        if (task["state"].asString == "awaiting_confirmation") return
        val id = task["id"].asString
        publish(t, "tasks/$id/decision.json", "decision", id, task["peer_id"].asString, task["decision"].asJsonObject)
        if (task["receipt_pending"]?.asBoolean == true) { finishReceive(t, task); return }
        val completed = task["completed"].asJsonArray.map { it.asString }.toSet()
        val decisions = task["decision"].asJsonObject["items"].asJsonArray.associate { it.asJsonObject["id"].asString to it.asJsonObject }
        for (item in items(task)) {
            val hash = item["id"].asString
            if (hash in completed) continue
            val decision = decisions.getValue(hash)
            val action = decision["action"].asString
            if (action == "skip") {
                task["results"].asJsonArray.add(obj("id" to hash, "state" to "skipped", "video_id" to null,
                    "subtitle_count" to 0, "marker_count" to 0, "message" to "已跳过"))
                task["completed"].asJsonArray.add(hash); save(task); continue
            }
            var packageRoot: JsonObject? = null
            if (!item["study"].isJsonNull) {
                val spec = item["study"].asJsonObject
                val peer = journal.get("peer:${task["peer_id"].asString}") ?: error("设备已解除配对")
                val ready = read(t, "tasks/$id/studies/$hash.ready.json", "study", id, peer["public_key"].asString) ?: return
                require(ready.data["id"].asString == hash && ready.data["size"] == spec["size"] &&
                    ready.data["sha256"] == spec["sha256"]) { "学习包提交标记无效" }
                val bytes = t.read("tasks/$id/studies/$hash.studyshare", ShareValidator.MAX_BYTES) ?: return
                if (bytes.size.toLong() != spec["size"].asLong || LinkProtocol.sha(bytes) != spec["sha256"].asString) {
                    t.delete("tasks/$id/studies/$hash.ready.json"); t.delete("tasks/$id/studies/$hash.studyshare")
                    task.addProperty("error", "学习包校验失败，等待重传"); save(task); return
                }
                packageRoot = ShareValidator.parse(bytes)
                require(packageRoot["video"].asJsonObject["sha256"].asString == hash &&
                    packageRoot["video"].asJsonObject["size"].asLong == item["size"].asLong &&
                    LinkProtocol.semanticDigest(packageRoot) == spec["semantic_digest"].asString) { "学习包不匹配" }
            }
            val file = stageFile(id, hash)
            if (decision["need_video"].asBoolean) {
                for (element in item["blocks"].asJsonArray) {
                    val block = element.asJsonObject; val index = block["index"].asInt
                    if (isAcked(task, hash, index)) continue
                    val path = "tasks/$id/chunks/$hash.${index.toString().padStart(6, '0')}.bin"
                    val readyPath = path.removeSuffix(".bin") + ".ready.json"
                    val peer = journal.get("peer:${task["peer_id"].asString}") ?: error("设备已解除配对")
                    val ready = read(t, readyPath, "block", id, peer["public_key"].asString) ?: return
                    require(ready.data["id"].asString == hash && ready.data["index"].asInt == index &&
                        ready.data["size"].asLong == block["size"].asLong && ready.data["sha256"] == block["sha256"]) { "分块提交标记无效" }
                    val input = t.input(path) ?: return
                    require(staging.usableSpace >= block["size"].asLong + 32L * 1024 * 1024) { "平板存储空间不足" }
                    val digest = MessageDigest.getInstance("SHA-256")
                    var count = 0L
                    input.use { stream ->
                        RandomAccessFile(file, "rw").use { output ->
                            output.seek(index.toLong() * LinkProtocol.CHUNK_SIZE)
                            val buffer = ByteArray(1024 * 1024)
                            while (true) {
                                if (!active.get()) return
                                val n = stream.read(buffer); if (n < 0) break
                                count += n; require(count <= block["size"].asLong) { "数据块长度无效" }
                                output.write(buffer, 0, n); digest.update(buffer, 0, n)
                            }
                            if (count != block["size"].asLong ||
                                digest.digest().joinToString("") { "%02x".format(it) } != block["sha256"].asString) {
                                output.setLength(index.toLong() * LinkProtocol.CHUNK_SIZE)
                                t.delete(readyPath); t.delete(path)
                                task.addProperty("error", "数据块校验失败，等待重传"); save(task)
                                return
                            }
                            output.fd.sync()
                        }
                    }
                    task["acks"].asJsonArray.add(obj("id" to hash, "index" to index))
                    task.addProperty("bytes", task["bytes"].asLong + count)
                    task.remove("error"); task.addProperty("waiting", false); save(task); writeStatus(t, task)
                    return
                }
                val destinationId = UUID.nameUUIDFromBytes("$id:$hash".toByteArray(Charsets.UTF_8)).toString()
                require(file.length() == item["size"].asLong || File(context.filesDir, "videos/$destinationId.media").exists() ||
                    dao.transferCommit(id, hash) != null) { "视频接收长度无效" }
            }
            val local = task["preview"].asJsonArray.first { it.asJsonObject["id"].asString == hash }.asJsonObject
            val folder = dao.byHash(hash)?.folderId ?: if (!local["existing"].asBoolean) resolveFolder(task, item) else null
            val saved = study.import(id, item, packageRoot, if (decision["need_video"].asBoolean) file else null, folder,
                action, local["local_digest"].takeUnless { it.isJsonNull }?.asString)
            task["results"].asJsonArray.add(obj("id" to hash, "state" to if (local["existing"].asBoolean) "reused" else "imported",
                "video_id" to saved.id, "subtitle_count" to saved.subtitleCount, "marker_count" to saved.markerCount, "message" to ""))
            task["completed"].asJsonArray.add(hash); save(task); writeStatus(t, task); return
        }
        task.addProperty("state", if (task["results"].asJsonArray.any { it.asJsonObject["state"].asString == "failed" }) "partial" else "completed")
        task.remove("error"); task.addProperty("waiting", false); task.addProperty("receipt_pending", true); save(task)
        finishReceive(t, task)
    }
    private fun finishReceive(t: LinkTree, task: JsonObject) {
        val id = task["id"].asString
        publish(t, "tasks/$id/receipt.json", "receipt", id, task["peer_id"].asString,
            obj("state" to task["state"], "items" to task["results"], "completed_at" to now()))
        writeStatus(t, task); task.addProperty("receipt_pending", false); save(task); cleanup(task)
    }
    private fun resolveFolder(task: JsonObject, item: JsonObject): String? {
        val courseKey = "course:${task["peer_id"].asString}:${task["offer"].asJsonObject["course_id"].asString}"
        val mapping = journal.get(courseKey) ?: JsonObject()
        val target = task["decision"].asJsonObject["target_folder_id"]?.takeUnless { it.isJsonNull }?.asString
        val rootKey = "\$root"
        val mappedRoot = mapping[rootKey]?.takeUnless { it.isJsonNull }?.asString
        if (!mapping.has(rootKey) || (mappedRoot != null && dao.folder(mappedRoot) == null)) {
            if (target != null) {
                require(dao.folder(target) != null) { "目标分组已移除" }; mapping.addProperty(rootKey, target)
            } else if (task["offer"].asJsonObject["course_id"].asString.startsWith("folder-")) {
                val name = task["offer"].asJsonObject["title"].asString
                var title = name; var suffix = 1
                while (dao.folders().any { it.parentId == null && it.name == title }) title = "$name (${suffix++})"
                val root = FolderRow(UUID.randomUUID().toString(), title, null); dao.addFolder(root)
                mapping.addProperty(rootKey, root.id)
            } else mapping.add(rootKey, JsonNull.INSTANCE)
            journal.put(courseKey, mapping)
        }
        val definitions = task["offer"].asJsonObject["folders"].asJsonArray.associate { it.asJsonObject["id"].asString to it.asJsonObject }
        fun resolve(origin: String?): String? {
            if (origin == null) return mapping[rootKey].takeUnless { it.isJsonNull }?.asString
            if (mapping.has(origin) && dao.folder(mapping[origin].asString) != null) return mapping[origin].asString
            val folder = definitions.getValue(origin)
            val row = FolderRow(UUID.randomUUID().toString(), folder["name"].asString, resolve(folder["parent_id"].takeUnless { it.isJsonNull }?.asString))
            dao.addFolder(row); mapping.addProperty(origin, row.id); journal.put(courseKey, mapping); return row.id
        }
        // Preserve empty source groups as well as groups containing new videos.
        definitions.keys.forEach { resolve(it) }
        return resolve(item["folder_id"].takeUnless { it.isJsonNull }?.asString)
    }
    private fun createSend(data: JsonObject) {
        val peer = journal.get("peer:${data["peer_id"].asString}") ?: error("请先与电脑配对")
        val requested = data["video_id"]?.takeUnless { it.isJsonNull }?.asString
        val folder = data["folder_id"]?.takeUnless { it.isJsonNull }?.asString
        val videos = mutableListOf<VideoRow>()
        val folders = JsonArray()
        fun collect(parent: String?, destination: String?) {
            videos.addAll(dao.videos().filter { it.folderId == parent })
            dao.folders().filter { it.parentId == parent }.forEach {
                folders.add(obj("id" to it.id, "name" to it.name, "parent_id" to destination))
                collect(it.id, it.id)
            }
        }
        if (requested != null) videos.add(dao.video(requested) ?: error("视频不存在")) else collect(folder, null)
        require(videos.isNotEmpty()) { "所选分组没有视频" }
        val id = UUID.randomUUID().toString()
        val offer = obj("title" to (requested?.let { dao.video(it)?.name } ?: folder?.let { dao.folder(it)?.name } ?: "视频库"),
            "course_id" to (requested?.let { "video-$it" } ?: "folder-${folder ?: "library"}"), "folders" to folders, "items" to JsonArray(),
            "total_bytes" to videos.sumOf { it.size })
        val source = JsonArray().apply { videos.forEach { add(obj("video_id" to it.id,
            "folder_id" to if (it.folderId == folder || requested != null) null else it.folderId)) } }
        save(obj("id" to id, "peer_id" to peer["peer_id"], "peer_name" to peer["name"], "direction" to "outgoing",
            "state" to "preparing", "offer" to offer, "sources" to source, "bytes" to 0, "created_at" to now()))
    }
    private fun retry(id: String) {
        val previous = journal.get("task:$id") ?: error("传输任务不存在")
        require(previous["direction"].asString == "outgoing" && previous["state"].asString in setOf("partial", "failed")) { "此任务无需重试" }
        require(journal.get("peer:${previous["peer_id"].asString}") != null) { "请先重新配对" }
        val failed = previous["results"]?.asJsonArray?.filter {
            it.asJsonObject["state"].asString == "failed"
        }?.map { it.asJsonObject["id"].asString }?.toSet()
        val sources = previous["sources"].asJsonArray
        val selected = if (previous["state"].asString == "failed") sources.deepCopy() else JsonArray().apply {
            items(previous).forEachIndexed { index, item ->
                if (item["id"].asString in (failed ?: emptySet())) add(sources[index].deepCopy())
            }
        }
        require(selected.size() > 0) { "没有需要重试的项目" }
        val total = selected.sumOf {
            requireNotNull(dao.video(it.asJsonObject["video_id"].asString)) { "待发送视频已移除" }.size
        }
        val next = previous.deepCopy()
        next.addProperty("id", UUID.randomUUID().toString())
        next.addProperty("created_at", now())
        next.addProperty("state", "preparing"); next.addProperty("bytes", 0)
        next.addProperty("waiting", false); next.remove("error"); next.remove("results")
        next.add("sources", selected)
        next["offer"].asJsonObject.apply { add("items", JsonArray()); addProperty("total_bytes", total) }
        save(next)
    }
    private fun sendStep(t: LinkTree, task: JsonObject, peer: JsonObject) {
        val id = task["id"].asString
        val offer = task["offer"].asJsonObject
        if (task["state"].asString == "preparing") {
            val done = offer["items"].asJsonArray.size()
            val sources = task["sources"].asJsonArray
            if (done < sources.size()) {
                val origin = sources[done].asJsonObject
                val video = requireNotNull(dao.video(origin["video_id"].asString)) { "待发送视频已移除" }
                val blocks = JsonArray(); val fullDigest = MessageDigest.getInstance("SHA-256"); var size = 0L
                context.contentResolver.openInputStream(Uri.parse(video.uri))!!.use { stream ->
                    var index = 0
                    while (true) {
                        if (!active.get()) return
                        val bytes = stream.readNBytes(LinkProtocol.CHUNK_SIZE); if (bytes.isEmpty()) break
                        size += bytes.size; fullDigest.update(bytes)
                        blocks.add(obj("index" to index++, "size" to bytes.size, "sha256" to LinkProtocol.sha(bytes)))
                    }
                }
                require(size == video.size && fullDigest.digest().joinToString("") { "%02x".format(it) } == video.hash) { "视频源已改变" }
                val root = study.export(video)
                val spec = if (root == null) JsonNull.INSTANCE else {
                    val bytes = LinkProtocol.gson.toJson(root).toByteArray(Charsets.UTF_8)
                    File(staging, "$id-${video.hash}.studyshare").writeBytes(bytes)
                    obj("size" to bytes.size, "sha256" to LinkProtocol.sha(bytes), "semantic_digest" to LinkProtocol.semanticDigest(root),
                        "subtitle_count" to video.subtitleCount, "marker_count" to root["markers"].asJsonArray.size(),
                        "runs" to root["analysis_runs"].asJsonArray.map { run -> obj("mode" to run.asJsonObject["analysis_mode"],
                            "name" to run.asJsonObject["name"], "count" to root["markers"].asJsonArray.count {
                                it.asJsonObject["analysis_mode"] == run.asJsonObject["analysis_mode"] }) })
                }
                offer["items"].asJsonArray.add(obj("id" to video.hash, "name" to video.name, "size" to video.size,
                    "duration_ms" to video.durationMs, "mime" to video.mime, "folder_id" to origin["folder_id"],
                    "blocks" to blocks, "study" to spec))
                save(task); return
            }
            LinkProtocol.validateOffer(offer)
            publish(t, "tasks/$id/offer.json", "offer", id, peer["peer_id"].asString, offer)
            task.addProperty("state", "awaiting_confirmation"); save(task); return
        }
        val key = peer["public_key"].asString
        val receipt = read(t, "tasks/$id/receipt.json", "receipt", id, key)
        if (receipt != null) {
            val received = receipt.data["items"].asJsonArray.associate { it.asJsonObject["id"].asString to it.asJsonObject }
            require(items(task).all { it["id"].asString in received } &&
                received.values.all { it["state"].asString in setOf("imported", "reused", "skipped", "failed") }) { "完成回执不完整" }
            require(receipt.data["state"].asString in setOf("completed", "partial") &&
                (receipt.data["state"].asString == "partial") == received.values.any { it["state"].asString == "failed" }) { "完成回执状态无效" }
            task.add("results", receipt.data["items"]); task.addProperty("state", receipt.data["state"].asString)
            task.addProperty("bytes", offer["total_bytes"].asLong); save(task); cleanup(task); return
        }
        val decision = read(t, "tasks/$id/decision.json", "decision", id, key) ?: return
        if (!decision.data["accepted"].asBoolean) { task.addProperty("state", "cancelled"); save(task); cleanup(task); return }
        task.addProperty("state", "sending")
        val status = read(t, "tasks/$id/status.json", "status", id, key)?.data
        if (status?.get("state")?.asString == "paused") return
        val acks = status?.get("acks")?.asJsonArray ?: JsonArray()
        var sent = 0L
        val choices = decision.data["items"].asJsonArray.associate { it.asJsonObject["id"].asString to it.asJsonObject }
        require(choices.keys == items(task).map { it["id"].asString }.toSet()) { "接收决定不匹配" }
        for ((position, item) in items(task).withIndex()) {
            val hash = item["id"].asString; val choice = choices.getValue(hash)
            require(choice["action"].asString in setOf("receive", "overwrite", "skip")) { "接收选项无效" }
            if (choice["action"].asString == "skip") continue
            if (!item["study"].isJsonNull) {
                val path = "tasks/$id/studies/$hash.studyshare"
                val ready = "tasks/$id/studies/$hash.ready.json"
                if (t.find(ready) == null) {
                    t.write(path, File(staging, "$id-$hash.studyshare").readBytes())
                    publish(t, ready, "study", id, peer["peer_id"].asString, obj("id" to hash,
                        "size" to item["study"].asJsonObject["size"], "sha256" to item["study"].asJsonObject["sha256"]))
                }
            }
            if (!choice["need_video"].asBoolean) continue
            for (b in item["blocks"].asJsonArray) {
                val block = b.asJsonObject; val index = block["index"].asInt
                val path = "tasks/$id/chunks/$hash.${index.toString().padStart(6, '0')}.bin"
                val readyPath = path.removeSuffix(".bin") + ".ready.json"
                if (acks.any { it.asJsonObject["id"].asString == hash && it.asJsonObject["index"].asInt == index }) {
                    sent += block["size"].asLong
                    if (t.find(path) != null) t.delete(path)
                    if (t.find(readyPath) != null) t.delete(readyPath)
                    continue
                }
                if (t.find(readyPath) == null) {
                    val v = dao.video(task["sources"].asJsonArray[position].asJsonObject["video_id"].asString) ?: error("视频已移除")
                    context.contentResolver.openAssetFileDescriptor(Uri.parse(v.uri), "r")!!.use { descriptor ->
                        FileInputStream(descriptor.fileDescriptor).use { input ->
                            input.channel.position(descriptor.startOffset + index.toLong() * LinkProtocol.CHUNK_SIZE)
                            val bytes = input.readNBytes(block["size"].asInt)
                            require(LinkProtocol.sha(bytes) == block["sha256"].asString) { "发送期间视频发生变化" }
                            t.write(path, bytes)
                            publish(t, readyPath, "block", id, peer["peer_id"].asString,
                                obj("id" to hash, "index" to index, "size" to block["size"], "sha256" to block["sha256"]))
                        }
                    }
                }
                task.addProperty("bytes", sent); task.addProperty("waiting", false); task.remove("error"); save(task); return
            }
        }
        task.addProperty("bytes", sent); save(task)
    }
    private fun cleanup(task: JsonObject) {
        val id = task["id"].asString
        task.addProperty("cleanup_pending", true); save(task)
        staging.listFiles()?.filter { it.name.startsWith("$id-") }?.forEach { it.delete() }
        try {
            val t = tree()
            items(task).forEach { item ->
                val hash = item["id"].asString
                item["blocks"].asJsonArray.forEach { block ->
                    val prefix = "tasks/$id/chunks/$hash.${block.asJsonObject["index"].asInt.toString().padStart(6, '0')}"
                    t.delete("$prefix.ready.json"); t.delete("$prefix.bin")
                }
                t.delete("tasks/$id/studies/$hash.ready.json"); t.delete("tasks/$id/studies/$hash.studyshare")
            }
            task.addProperty("cleanup_pending", false); save(task)
        } catch (_: Exception) { /* Retry only this task's payload after reconnecting. */ }
    }
    private fun publishCancellation(t: LinkTree, task: JsonObject) {
        val id = task["id"].asString
        publish(t, "tasks/$id/cancel.json", "cancel", id, task["peer_id"].asString, JsonObject())
        task.addProperty("cancel_pending", false); save(task)
    }
    fun close() { active.set(false); journal.close() }
}

private object DocumentsUri {
    fun document(uri: Uri): Uri = android.provider.DocumentsContract.buildDocumentUriUsingTree(uri,
        android.provider.DocumentsContract.getTreeDocumentId(uri))
}
