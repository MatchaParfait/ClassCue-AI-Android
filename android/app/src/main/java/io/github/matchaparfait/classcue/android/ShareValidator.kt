package io.github.matchaparfait.classcue.android

import com.google.gson.*
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.StringReader
import java.math.BigDecimal
import java.security.MessageDigest

/** Independent v1 parser. No Windows implementation or service is loaded. */
object ShareValidator {
    const val MAX_BYTES = 32 * 1024 * 1024
    private val modePattern = Regex("^(high_recall|medium_recall|low_recall|strict_exam_intent|custom_[a-zA-Z0-9_-]{1,80})$")
    private fun fail(message: String): Nothing = throw IllegalArgumentException("学习包无效：$message")
    private fun obj(e: JsonElement): JsonObject = if (e.isJsonObject) e.asJsonObject else fail("应为对象")
    private fun fields(o: JsonObject, names: String) {
        val allowed = names.split(" ").toSet()
        if (o.keySet().any { it !in allowed }) fail("含未知字段")
    }
    private fun required(o: JsonObject, key: String): JsonElement = o.get(key) ?: fail("缺少 $key")
    private fun text(o: JsonObject, key: String, max: Int, min: Int = 0, nonblank: Boolean = false): String {
        val e = required(o, key)
        if (!e.isJsonPrimitive || !e.asJsonPrimitive.isString) fail("$key 应为字符串")
        val s = e.asString
        if (s.codePointCount(0, s.length) !in min..max || (nonblank && s.isBlank())) fail("$key 长度或内容无效")
        return s
    }
    private fun number(o: JsonObject, key: String, min: Double, max: Double, integer: Boolean = false): Double {
        val e = required(o, key)
        if (!e.isJsonPrimitive || !e.asJsonPrimitive.isNumber) fail("$key 应为数值")
        val n = try { e.asDouble } catch (_: Exception) { fail("$key 数值无效") }
        if (!n.isFinite() || n < min || n > max) fail("$key 数值越界")
        // Protocol integer fields reject fractional tokens as well as quoted coercions.
        if (integer && !e.toString().matches(Regex("-?(0|[1-9][0-9]*)"))) fail("$key 应为整数")
        return n
    }
    private fun array(o: JsonObject, key: String, min: Int, max: Int): List<JsonObject> {
        val e = required(o, key)
        if (!e.isJsonArray || e.asJsonArray.size() !in min..max) fail("$key 数组大小无效")
        return e.asJsonArray.map { obj(it) }
    }
    private fun mode(o: JsonObject): String = text(o, "analysis_mode", 100).also { if (!modePattern.matches(it)) fail("方案编号无效") }
    private fun ms(o: JsonObject, key: String) = number(o, key, 0.0, 3600001.0, true)
    private fun readJson(reader: JsonReader, depth: Int = 0): JsonElement {
        if (depth > 16) fail("JSON 嵌套过深")
        return when (reader.peek()) {
            JsonToken.BEGIN_OBJECT -> JsonObject().apply {
                reader.beginObject()
                while (reader.hasNext()) {
                    val key = reader.nextName()
                    if (has(key)) fail("JSON 字段重复")
                    add(key, readJson(reader, depth + 1))
                }
                reader.endObject()
            }
            JsonToken.BEGIN_ARRAY -> JsonArray().apply {
                reader.beginArray()
                while (reader.hasNext()) add(readJson(reader, depth + 1))
                reader.endArray()
            }
            JsonToken.STRING -> JsonPrimitive(reader.nextString())
            JsonToken.NUMBER -> JsonParser.parseString(reader.nextString())
            JsonToken.BOOLEAN -> JsonPrimitive(reader.nextBoolean())
            JsonToken.NULL -> { reader.nextNull(); JsonNull.INSTANCE }
            else -> fail("不是有效 JSON")
        }
    }
    fun parse(bytes: ByteArray): JsonObject {
        if (bytes.isEmpty() || bytes.size > MAX_BYTES) fail("文件为空或超过 32 MiB")
        val decoder = Charsets.UTF_8.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
        val source = try { decoder.decode(java.nio.ByteBuffer.wrap(bytes)).toString() } catch (_: Exception) { fail("不是有效 UTF-8") }
        val reader = JsonReader(StringReader(source)).apply { strictness = Strictness.STRICT }
        val root = try { obj(readJson(reader)).also { if (reader.peek() != JsonToken.END_DOCUMENT) fail("尾部有额外内容") } }
            catch (e: IllegalArgumentException) { throw e } catch (_: Exception) { fail("不是有效 JSON") }
        fields(root, "format version exported_at video transcription_model subtitles markers analysis_runs")
        if (text(root, "format", 100) != "classroom-study-share" || number(root, "version", 1.0, 1.0, true) != 1.0) fail("格式或版本不支持")
        text(root, "exported_at", 80)
        if (!root.has("transcription_model")) root.addProperty("transcription_model", "")
        text(root, "transcription_model", 200)
        val video = obj(required(root, "video"))
        fields(video, "sha256 name size duration_ms")
        if (!Regex("^[0-9a-f]{64}$").matches(text(video, "sha256", 64))) fail("视频哈希无效")
        text(video, "name", 200, 1)
        number(video, "size", 1.0, 1073741824.0, true)
        val duration = number(video, "duration_ms", 1.0, 3600000.0, true)
        val subtitles = array(root, "subtitles", 1, 100000)
        val ids = HashSet<Long>()
        for (s in subtitles) {
            fields(s, "id start_ms end_ms text words")
            if (!ids.add(number(s, "id", 0.0, 2147483647.0, true).toLong())) fail("字幕编号重复")
            if (ms(s, "end_ms") < ms(s, "start_ms") || ms(s, "end_ms") > duration + 1) fail("字幕时间无效")
            text(s, "text", 100000, 1, true)
            if (!s.has("words")) s.add("words", JsonArray())
            for (w in array(s, "words", 0, 20000)) {
                fields(w, "word start end probability")
                text(w, "word", 10000)
                val start = number(w, "start", 0.0, 3600.001)
                val end = number(w, "end", 0.0, 3600.001)
                if (end < start || end * 1000 > duration + 1 + 0.000001) fail("逐字时间无效")
                if (!w.has("probability")) w.add("probability", JsonNull.INSTANCE)
                if (!w["probability"].isJsonNull) number(w, "probability", 0.0, 1.0)
            }
        }
        val modes = HashSet<String>()
        for (run in array(root, "analysis_runs", 1, 64)) {
            fields(run, "analysis_mode name scheme_revision")
            if (!modes.add(mode(run))) fail("方案重复")
            text(run, "name", 200, 1)
            if (!run.has("scheme_revision")) run.addProperty("scheme_revision", 0)
            number(run, "scheme_revision", 0.0, 2147483647.0, true)
        }
        val markerKeys = HashSet<String>()
        for (m in array(root, "markers", 0, 20000)) {
            fields(m, "start_ms end_ms title note source_quote trigger_phrase confidence analysis_mode user_start_ms importance")
            val start = ms(m, "start_ms")
            val end = ms(m, "end_ms")
            if (end <= start || end > duration + 1) fail("考点时间无效")
            text(m, "title", 2000, 1, true)
            text(m, "note", 100000)
            text(m, "source_quote", 100000)
            text(m, "trigger_phrase", 2000)
            number(m, "confidence", 0.0, 1.0)
            if (mode(m) !in modes) fail("考点缺少方案归属")
            val key = JsonArray().apply { add(m["start_ms"]); add(m["end_ms"]); add(m["trigger_phrase"]); add(m["analysis_mode"]) }.toString()
            if (!markerKeys.add(key)) fail("考点重复")
            if (!m.has("importance")) m.addProperty("importance", "standard")
            if (text(m, "importance", 20) !in setOf("standard", "important", "critical")) fail("重要程度无效")
            if (!m.has("user_start_ms")) m.add("user_start_ms", JsonNull.INSTANCE)
            if (!m["user_start_ms"].isJsonNull && ms(m, "user_start_ms") > duration) fail("修正跳转时间越界")
        }
        return root
    }
    fun digest(root: JsonObject): String {
        fun canonical(e: JsonElement): String = when {
            e.isJsonObject -> e.asJsonObject.keySet().sorted().joinToString(",", "{", "}") { Gson().toJson(it) + ":" + canonical(e.asJsonObject[it]) }
            e.isJsonArray -> e.asJsonArray.joinToString(",", "[", "]") { canonical(it) }
            e.isJsonPrimitive && e.asJsonPrimitive.isNumber -> BigDecimal.valueOf(e.asDouble).stripTrailingZeros().toPlainString()
            else -> e.toString()
        }
        return MessageDigest.getInstance("SHA-256").digest(canonical(root).toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }
}
