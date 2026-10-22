package io.github.matchaparfait.classcue.android

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import org.junit.Assert.*
import org.junit.Test

class ShareValidatorTest {
    private fun bytes(name: String) = javaClass.getResourceAsStream("/$name.studyshare")!!.use { it.readBytes() }
    private fun basic() = ShareValidator.parse(bytes("basic-v1"))
    private fun rejects(change: (JsonObject) -> Unit) {
        val root = basic()
        change(root)
        assertThrows(IllegalArgumentException::class.java) { ShareValidator.parse(root.toString().toByteArray()) }
    }
    @Test fun validBasic() {
        val p = basic()
        assertEquals(1, p["markers"].asJsonArray.size())
        assertEquals(1.5, p["subtitles"].asJsonArray[0].asJsonObject["words"].asJsonArray[0].asJsonObject["start"].asDouble, 0.0)
    }
    @Test fun validBoundaryDefaultsAndTail() {
        val p = ShareValidator.parse(bytes("boundary-v1"))
        assertEquals(0, p["subtitles"].asJsonArray[0].asJsonObject["words"].asJsonArray.size())
        assertEquals("standard", p["markers"].asJsonArray[0].asJsonObject["importance"].asString)
        assertEquals(10000L, p["markers"].asJsonArray[0].asJsonObject["user_start_ms"].asLong)
        assertEquals(2, p["analysis_runs"].asJsonArray.size())
    }
    @Test fun unknownVersion() = rejects { it.addProperty("version", 2) }
    @Test fun unknownField() = rejects { it.addProperty("api_key", "not-allowed") }
    @Test fun unknownNestedField() = rejects { it["video"].asJsonObject.addProperty("path", "not-allowed") }
    @Test fun stringNotInteger() = rejects { it.addProperty("version", "1") }
    @Test fun booleanNotInteger() = rejects { it.addProperty("version", true) }
    @Test fun fractionalInteger() = rejects { it["video"].asJsonObject.addProperty("duration_ms", 1.5) }
    @Test fun duplicateSubtitle() = rejects { it["subtitles"].asJsonArray.add(it["subtitles"].asJsonArray[0].deepCopy()) }
    @Test fun duplicateMarker() = rejects { it["markers"].asJsonArray.add(it["markers"].asJsonArray[0].deepCopy()) }
    @Test fun duplicateScheme() = rejects { it["analysis_runs"].asJsonArray.add(it["analysis_runs"].asJsonArray[0].deepCopy()) }
    @Test fun missingScheme() = rejects { it["markers"].asJsonArray[0].asJsonObject.addProperty("analysis_mode", "low_recall") }
    @Test fun badMarkerTime() = rejects { it["markers"].asJsonArray[0].asJsonObject.addProperty("end_ms", 1000) }
    @Test fun overflowSubtitleTime() = rejects { it["subtitles"].asJsonArray[0].asJsonObject.addProperty("end_ms", 10002) }
    @Test fun zeroSubtitleTimeAllowed() {
        val p = basic()
        p["subtitles"].asJsonArray[0].asJsonObject.addProperty("end_ms", 1000)
        p["subtitles"].asJsonArray[0].asJsonObject.add("words", JsonArray())
        ShareValidator.parse(p.toString().toByteArray())
    }
    @Test fun zeroJumpNotNull() {
        val p = basic()
        p["markers"].asJsonArray[0].asJsonObject.addProperty("user_start_ms", 0)
        assertEquals(0, ShareValidator.parse(p.toString().toByteArray())["markers"].asJsonArray[0].asJsonObject["user_start_ms"].asInt)
    }
    @Test fun digestIgnoresFormattingAndNumericRepresentation() {
        val p = basic()
        val q = basic()
        q["markers"].asJsonArray[0].asJsonObject.addProperty("confidence", java.math.BigDecimal("0.9000"))
        assertEquals(ShareValidator.digest(p), ShareValidator.digest(q))
    }
    @Test fun emptyFileRejected() { assertThrows(IllegalArgumentException::class.java) { ShareValidator.parse(byteArrayOf()) } }
    @Test fun commentsRejected() { assertThrows(Exception::class.java) { ShareValidator.parse(("/* comment */" + String(bytes("basic-v1"))).toByteArray()) } }
    @Test fun trailingContentRejected() { assertThrows(Exception::class.java) { ShareValidator.parse(bytes("basic-v1") + "{}".toByteArray()) } }
    @Test fun invalidUtf8Rejected() { assertThrows(IllegalArgumentException::class.java) { ShareValidator.parse(byteArrayOf(0xC3.toByte(), 0x28)) } }
    @Test fun duplicateJsonKeyRejected() {
        assertThrows(IllegalArgumentException::class.java) { ShareValidator.parse("""{"version":1,"version":1}""".toByteArray()) }
    }
    @Test fun excessiveJsonNestingRejected() {
        assertThrows(IllegalArgumentException::class.java) { ShareValidator.parse(("[".repeat(1000) + "0" + "]".repeat(1000)).toByteArray()) }
    }
    @Test fun tinyFiniteNumbersHaveBoundedDigest() {
        val p = basic()
        val word = p["subtitles"].asJsonArray[0].asJsonObject["words"].asJsonArray[0].asJsonObject
        word.addProperty("probability", java.math.BigDecimal("1e-1000000"))
        val parsed = ShareValidator.parse(p.toString().toByteArray())
        assertEquals(64, ShareValidator.digest(parsed).length)
    }
}
