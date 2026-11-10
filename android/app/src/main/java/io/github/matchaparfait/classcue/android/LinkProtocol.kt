package io.github.matchaparfait.classcue.android

import com.google.gson.*
import java.math.BigDecimal
import java.nio.ByteBuffer
import java.security.*
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

object LinkProtocol {
    const val CHUNK_SIZE = 32 * 1024 * 1024
    const val CONTROL_LIMIT = 8 * 1024 * 1024
    val gson: Gson = GsonBuilder().disableHtmlEscaping().serializeNulls().create()
    fun sha(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    fun b64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)
    fun unb64(value: String): ByteArray = Base64.getDecoder().decode(value)
    fun publicKey(value: String): PublicKey {
        require(value.length in 80..512) { "配对公钥无效" }
        val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(unb64(value)))
        require((key as java.security.interfaces.ECPublicKey).params.order.toString(16) ==
            "ffffffff00000000ffffffffffffffffbce6faada7179e84f3b9cac2fc632551") { "不支持的公钥曲线" }
        return key
    }
    fun peerId(publicKey: String) = sha(unb64(publicKey))
    fun pairingCode(first: String, second: String, nonce: String): String {
        require(nonce.length in 16..200) { "配对请求无效" }
        val bytes = MessageDigest.getInstance("SHA-256")
            .digest((listOf(first, second).sorted().joinToString("\n") + "\n" + nonce).toByteArray(Charsets.UTF_8))
        return ((ByteBuffer.wrap(bytes).int.toLong() and 0xffffffffL) % 1000000).toString().padStart(6, '0')
    }
    fun sign(payload: JsonObject, key: PrivateKey, publicKey: String): ByteArray {
        val bytes = gson.toJson(payload).toByteArray(Charsets.UTF_8)
        val signature = Signature.getInstance("SHA256withECDSA").run { initSign(key); update(bytes); sign() }
        return gson.toJson(JsonObject().apply {
            addProperty("format", "classcue-link"); addProperty("version", 1)
            addProperty("payload", b64(bytes)); addProperty("public_key", publicKey); addProperty("signature", b64(signature))
        }).toByteArray(Charsets.UTF_8)
    }
    data class Message(val publicKey: String, val body: JsonObject) {
        val data: JsonObject get() = body["data"].asJsonObject
        val sender: String get() = body["sender"].asString
        val id: String get() = body["id"].asString
    }
    fun verify(bytes: ByteArray, expectedKey: String? = null): Message {
        require(bytes.size in 1..CONTROL_LIMIT) { "控制文件大小无效" }
        val envelope = JsonParser.parseString(String(bytes, Charsets.UTF_8)).asJsonObject
        require(envelope.keySet() == setOf("format", "version", "payload", "public_key", "signature")) { "控制文件字段无效" }
        fun text(source: JsonObject, key: String): String {
            val value = source[key]
            require(value?.isJsonPrimitive == true && value.asJsonPrimitive.isString) { "控制字段类型无效" }
            return value.asString
        }
        require(text(envelope, "format") == "classcue-link" &&
            envelope["version"].isJsonPrimitive && envelope["version"].asJsonPrimitive.isNumber &&
            envelope["version"].toString() == "1") { "不支持的传输协议" }
        listOf("payload", "public_key", "signature").forEach { text(envelope, it) }
        val public = envelope["public_key"].asString
        require(expectedKey == null || public == expectedKey) { "设备身份已改变，请重新配对" }
        val raw = unb64(envelope["payload"].asString)
        require(raw.size <= CONTROL_LIMIT) { "控制内容过大" }
        val signature = unb64(envelope["signature"].asString)
        require(Signature.getInstance("SHA256withECDSA").run { initVerify(publicKey(public)); update(raw); verify(signature) }) { "传输签名无效" }
        val body = JsonParser.parseString(String(raw, Charsets.UTF_8)).asJsonObject
        require(body.keySet() == setOf("type", "id", "sender", "recipient", "sequence", "created_at", "data")) { "控制内容字段无效" }
        listOf("type", "id", "sender", "recipient", "created_at").forEach { require(text(body, it).length in 1..200) { "控制字段长度无效" } }
        require(body["sender"].asString == peerId(public)) { "传输身份不匹配" }
        val sequence = body["sequence"]
        require(sequence.isJsonPrimitive && sequence.asJsonPrimitive.isNumber &&
            sequence.toString().matches(Regex("0|[1-9][0-9]{0,18}")) &&
            sequence.asString.toLongOrNull() != null && body["data"].isJsonObject) { "控制状态无效" }
        return Message(public, body)
    }
    fun canonical(element: JsonElement): String = when {
        element.isJsonObject -> element.asJsonObject.keySet().sorted().joinToString(",", "{", "}") {
            gson.toJson(it) + ":" + canonical(element.asJsonObject[it])
        }
        element.isJsonArray -> element.asJsonArray.joinToString(",", "[", "]") { canonical(it) }
        element.isJsonPrimitive && element.asJsonPrimitive.isNumber -> {
            val n = BigDecimal(element.asString).stripTrailingZeros()
            if (n.signum() == 0) "0" else n.toPlainString()
        }
        else -> element.toString().replace("\u2028", "\\u2028").replace("\u2029", "\\u2029")
    }
    fun validateOffer(offer: JsonObject) {
        require(offer["title"].isJsonPrimitive && offer["title"].asString.length in 1..200) { "课程名称无效" }
        require(offer["course_id"].isJsonPrimitive && offer["course_id"].asJsonPrimitive.isString &&
            offer["course_id"].asString.length in 1..200) { "课程标识无效" }
        val folders = offer["folders"].asJsonArray
        val items = offer["items"].asJsonArray
        require(folders.size() <= 10000 && items.size() in 1..1000) { "课程规模超过限制" }
        val folderIds = folders.map { it.asJsonObject["id"].asString }.toSet()
        require(folderIds.size == folders.size()) { "分组编号重复" }
        val parentMap = folders.associate {
            val f = it.asJsonObject
            require(f["name"].asString.length in 1..200) { "分组名称无效" }
            require(f["id"].asString.matches(Regex("[a-zA-Z0-9_-]{1,200}"))) { "分组标识无效" }
            f["id"].asString to f["parent_id"].takeUnless { p -> p.isJsonNull }?.asString
        }
        parentMap.keys.forEach { id ->
            val visited = mutableSetOf<String>(); var cursor: String? = id
            while (cursor != null) {
                require(visited.add(cursor) && visited.size <= 100 && parentMap.containsKey(cursor)) { "分组层级无效" }
                cursor = parentMap[cursor]
            }
        }
        val ids = mutableSetOf<String>()
        fun integer(e: JsonElement): Long {
            require(e.isJsonPrimitive && e.asJsonPrimitive.isNumber && Regex("(0|[1-9][0-9]*)").matches(e.toString())) { "数字类型无效" }
            return requireNotNull(e.asString.toLongOrNull()) { "数字超过限制" }
        }
        fun hash(e: JsonElement): String = e.asString.also { require(it.matches(Regex("[a-f0-9]{64}"))) { "文件摘要无效" } }
        items.forEach {
            val item = it.asJsonObject
            require(ids.add(hash(item["id"]))) { "视频重复" }
            require(item["name"].asString.length in 1..200) { "视频名称无效" }
            val size = integer(item["size"]); require(size in 1..1073741824) { "视频超过 1 GiB" }
            require(integer(item["duration_ms"]) in 1..3600000) { "视频时长超过 60 分钟" }
            require(item["folder_id"].isJsonNull || item["folder_id"].asString in folderIds) { "视频分组无效" }
            val blocks = item["blocks"].asJsonArray
            require(blocks.size() == ((size + CHUNK_SIZE - 1) / CHUNK_SIZE).toInt()) { "视频分块数无效" }
            blocks.forEachIndexed { index, b ->
                val block = b.asJsonObject
                require(integer(block["index"]) == index.toLong()) { "视频分块序号无效" }
                require(integer(block["size"]) == minOf(CHUNK_SIZE.toLong(), size - index.toLong() * CHUNK_SIZE)) { "视频分块长度无效" }
                hash(block["sha256"])
            }
            if (!item["study"].isJsonNull) {
                val study = item["study"].asJsonObject
                require(integer(study["size"]) in 1..ShareValidator.MAX_BYTES) { "学习包大小无效" }
                hash(study["sha256"]); hash(study["semantic_digest"])
            }
        }
        require(integer(offer["total_bytes"]) == items.sumOf { integer(it.asJsonObject["size"]) }) { "课程总大小无效" }
    }
    private fun sorted(values: List<JsonObject>): JsonArray = JsonArray().apply {
        values.sortedBy { sha(canonical(it).toByteArray(Charsets.UTF_8)) }.forEach { add(it) }
    }
    fun semanticDigest(root: JsonObject): String {
        val subtitles = root["subtitles"].asJsonArray.map { it.asJsonObject }
            .sortedWith(compareBy({ it["start_ms"].asLong }, { it["id"].asLong }))
        val projection = JsonObject().apply {
            add("subtitles", JsonArray().apply {
                subtitles.forEach { s -> add(JsonObject().apply {
                    for (key in listOf("id", "start_ms", "end_ms", "text")) add(key, s[key].deepCopy())
                    add("words", JsonArray().apply {
                        (s["words"]?.asJsonArray ?: JsonArray()).forEach { element ->
                            val word = element.asJsonObject
                            add(JsonObject().apply {
                                for (key in listOf("word", "start", "end")) add(key, word[key].deepCopy())
                                add("probability", word["probability"]?.deepCopy() ?: JsonNull.INSTANCE)
                            })
                        }
                    })
                }) }
            })
            add("runs", sorted(root["analysis_runs"].asJsonArray.map { element ->
                val run = element.asJsonObject
                JsonObject().apply {
                    val mode = run["analysis_mode"].asString
                    addProperty("mode", if (mode.startsWith("custom_")) "custom" else mode)
                    add("name", run["name"].deepCopy())
                    add("markers", sorted(root["markers"].asJsonArray.filter { it.asJsonObject["analysis_mode"].asString == mode }.map {
                        it.asJsonObject.deepCopy().apply {
                            remove("analysis_mode")
                            if (!has("importance")) addProperty("importance", "standard")
                            if (!has("user_start_ms")) add("user_start_ms", JsonNull.INSTANCE)
                        }
                    }))
                }
            }))
        }
        return sha(canonical(projection).toByteArray(Charsets.UTF_8))
    }
}
