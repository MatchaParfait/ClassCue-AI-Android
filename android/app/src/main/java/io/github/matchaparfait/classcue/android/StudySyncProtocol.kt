package io.github.matchaparfait.classcue.android

import com.google.gson.*

object StudySyncProtocol {
    private val hashPattern = Regex("[a-f0-9]{64}")
    val uuidPattern = Regex("[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}")
    private val fields = setOf("id", "anchor", "kind", "origin", "mode", "scheme_name", "scheme_revision",
        "start_ms", "end_ms", "title", "note", "source_quote", "trigger_phrase", "confidence",
        "user_start_ms", "importance", "removed")
    private val modes = Regex("(high_recall|medium_recall|low_recall|strict_exam_intent|question_extraction|custom_[a-zA-Z0-9_-]{1,80})")
    val builtinNames = mapOf("high_recall" to "高召回", "medium_recall" to "中召回", "low_recall" to "低召回",
        "strict_exam_intent" to "期末考点", "question_extraction" to "视频考题")
    data class Conflict(val id: String, val title: String, val fields: List<String>)
    data class Merge(val document: JsonObject, val conflicts: List<Conflict>)
    data class Alignment(val document: JsonObject, val aliases: Map<String, String>)

    fun digest(value: JsonElement): String = LinkProtocol.sha(LinkProtocol.canonical(value).toByteArray(Charsets.UTF_8))
    fun text(o: JsonObject, key: String, max: Int, min: Int = 0): String {
        val value = o[key]
        require(value?.isJsonPrimitive == true && value.asJsonPrimitive.isString) { "同步字段 $key 应为文字" }
        return value.asString.also { require(it.length in min..max && (min == 0 || it.isNotBlank())) { "同步字段 $key 长度无效" } }
    }
    fun integer(o: JsonObject, key: String, max: Long, min: Long = 0): Long {
        val value = o[key]
        require(value?.isJsonPrimitive == true && value.asJsonPrimitive.isNumber &&
            value.toString().matches(Regex("0|[1-9][0-9]*"))) { "同步字段 $key 应为整数" }
        return requireNotNull(value.asString.toLongOrNull()) { "同步数字过大" }.also {
            require(it in min..max) { "同步字段 $key 越界" }
        }
    }
    fun bool(o: JsonObject, key: String): Boolean {
        val value = o[key]
        require(value?.isJsonPrimitive == true && value.asJsonPrimitive.isBoolean) { "同步字段 $key 应为布尔值" }
        return value.asBoolean
    }
    fun anchor(record: JsonObject): String = digest(JsonObject().apply {
        for (key in listOf("kind", "start_ms", "end_ms", "trigger_phrase")) add(key, record[key].deepCopy())
        val mode = record["mode"].asString
        addProperty("scheme", if (mode.startsWith("custom_"))
            "custom:${record["scheme_name"].asString}:${record["scheme_revision"].asLong}" else mode)
    })
    fun validate(document: JsonObject): JsonObject {
        require(document.keySet() == setOf("format", "version", "video_sha256", "duration_ms", "transcript_digest", "records")) { "同步文档字段无效" }
        require(text(document, "format", 40) == "classcue-study-sync" && integer(document, "version", 1, 1) == 1L) { "不支持的学习同步版本" }
        require(hashPattern.matches(text(document, "video_sha256", 64)) &&
            hashPattern.matches(text(document, "transcript_digest", 64))) { "同步视频或字幕摘要无效" }
        val duration = integer(document, "duration_ms", 3600000, 1)
        val records = document["records"]
        require(records.isJsonArray && records.asJsonArray.size() <= 20000) { "同步条目数量无效" }
        val ids = mutableSetOf<String>()
        val schemes = mutableMapOf<String, Pair<String, Long>>()
        records.asJsonArray.forEach { element ->
            require(element.isJsonObject) { "同步条目类型无效" }
            val r = element.asJsonObject
            require(r.keySet() == fields) { "同步条目字段无效" }
            val id = text(r, "id", 36)
            require(uuidPattern.matches(id) && ids.add(id)) { "同步条目标识无效或重复" }
            val kind = text(r, "kind", 10)
            require(kind in setOf("point", "question") && text(r, "origin", 10) in setOf("analysis", "manual")) { "同步条目来源无效" }
            val mode = text(r, "mode", 100)
            require(modes.matches(mode) && (kind == "question") == (mode == "question_extraction")) { "同步条目模式无效" }
            text(r, "scheme_name", 200, 1); integer(r, "scheme_revision", Int.MAX_VALUE.toLong())
            val description = r["scheme_name"].asString to r["scheme_revision"].asLong
            require(schemes.put(mode, description)?.let { it == description } != false) { "同步方案定义不一致" }
            val start = integer(r, "start_ms", duration + 1)
            require(integer(r, "end_ms", duration + 1) > start) { "同步时间范围无效" }
            if (!r["user_start_ms"].isJsonNull) integer(r, "user_start_ms", duration)
            text(r, "title", 2000, 1); text(r, "note", 100000); text(r, "source_quote", 100000); text(r, "trigger_phrase", 2000)
            val confidence = r["confidence"]
            require(confidence.isJsonPrimitive && confidence.asJsonPrimitive.isNumber &&
                confidence.asDouble.isFinite() && confidence.asDouble in 0.0..1.0) { "同步置信度无效" }
            require(text(r, "importance", 20) in setOf("standard", "important", "critical")) { "同步重要程度无效" }
            bool(r, "removed")
            require(text(r, "anchor", 64).matches(hashPattern) && r["anchor"].asString == anchor(r)) { "同步条目原始身份无效" }
        }
        require(LinkProtocol.gson.toJson(document).toByteArray(Charsets.UTF_8).size <= LinkProtocol.CONTROL_LIMIT / 2) {
            "此视频学习修改超过同步大小限制"
        }
        return document
    }
    fun records(document: JsonObject): Map<String, JsonObject> =
        document["records"].asJsonArray.associate { it.asJsonObject["id"].asString to it.asJsonObject }

    private fun normalizeBuiltinSchemes(document: JsonObject): JsonObject = document.deepCopy().apply {
        records(this).values.forEach { row ->
            builtinNames[row["mode"].asString]?.let { name ->
                row.addProperty("scheme_name", name); row.addProperty("scheme_revision", 0)
            }
        }
    }

    fun alignBootstrap(local: JsonObject, remote: JsonObject): Alignment {
        val ours = records(local).values.groupBy { it["anchor"].asString }
        val theirs = records(remote).values.groupBy { it["anchor"].asString }
        val aliases = mutableMapOf<String, String>()
        val schemeModes = mutableMapOf<String, String>()
        val result = local.deepCopy()
        result["records"].asJsonArray.forEach { element ->
            val r = element.asJsonObject
            val matches = theirs[r["anchor"].asString] ?: return@forEach
            require(matches.size == 1 && ours.getValue(r["anchor"].asString).size == 1) { "旧资料存在相同定位，无法自动建立同步身份" }
            val match = matches.single()
            aliases[r["id"].asString] = match["id"].asString
            val mode = r["mode"].asString; val wireMode = match["mode"].asString
            require(schemeModes.put(mode, wireMode)?.let { it == wireMode } != false) { "旧资料的方案对应关系不唯一" }
        }
        require(schemeModes.values.toSet().size == schemeModes.size) { "旧资料的多个方案不能合并为同一个方案" }
        result["records"].asJsonArray.forEach { element ->
            val r = element.asJsonObject
            aliases[r["id"].asString]?.let { r.addProperty("id", it) }
            schemeModes[r["mode"].asString]?.let { r.addProperty("mode", it) }
        }
        require(records(result).size == result["records"].asJsonArray.size()) { "同步身份映射重复" }
        return Alignment(result, aliases)
    }

    fun merge(baseDocument: JsonObject?, localDocument: JsonObject, remoteDocument: JsonObject,
              choices: Map<String, String> = emptyMap()): Merge {
        listOfNotNull(baseDocument, localDocument, remoteDocument).forEach { validate(it) }
        val base = baseDocument?.let { normalizeBuiltinSchemes(it) }
        val local = normalizeBuiltinSchemes(localDocument); val remote = normalizeBuiltinSchemes(remoteDocument)
        for (key in listOf("video_sha256", "transcript_digest", "duration_ms")) {
            require(local[key] == remote[key] && (base == null || base[key] == local[key])) { "同步视频、时间轴或字幕已改变，请重新建立基线" }
        }
        val before = base?.let { records(it) } ?: emptyMap()
        val ours = records(local); val theirs = records(remote)
        require(before.keys.all { it in ours && it in theirs }) { "同步记录缺失，不能将缺失推断为删除" }
        val result = JsonArray(); val conflicts = mutableListOf<Conflict>()
        (ours.keys + theirs.keys).sorted().forEach { id ->
            val l = ours[id]; val r = theirs[id]; val b = before[id]
            if (l == null || r == null) { result.add((l ?: r)!!.deepCopy()); return@forEach }
            require(l["anchor"] == r["anchor"] && (b == null || b["anchor"] == l["anchor"])) { "同步条目的原始身份改变" }
            val choice = choices[id]
            require(choice == null || choice in setOf("local", "remote")) { "同步冲突选项无效" }
            val changed = fields - setOf("id", "anchor", "removed")
            val deleteEdit = b != null && (
                (l["removed"] != b["removed"] && changed.any { r[it] != b[it] }) ||
                (r["removed"] != b["removed"] && changed.any { l[it] != b[it] }))
            val unresolved = mutableListOf<String>()
            val merged = l.deepCopy()
            if (deleteEdit && l != r) {
                unresolved.add("removed")
                if (choice == "remote") { result.add(r.deepCopy()) } else result.add(l.deepCopy())
            } else {
                for (field in fields - setOf("id", "anchor")) {
                    merged.add(field, when {
                        l[field] == r[field] -> l[field]
                        b != null && l[field] == b[field] -> r[field]
                        b != null && r[field] == b[field] -> l[field]
                        else -> { unresolved.add(field); if (choice == "remote") r[field] else l[field] }
                    }.deepCopy())
                }
                result.add(merged)
            }
            if (unresolved.isNotEmpty() && choice == null) conflicts.add(Conflict(id, l["title"].asString, unresolved.sorted()))
        }
        val document = local.deepCopy().apply { add("records", result) }
        validate(document)
        return Merge(document, conflicts)
    }
}
