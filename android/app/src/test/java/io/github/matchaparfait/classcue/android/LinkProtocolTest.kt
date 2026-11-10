package io.github.matchaparfait.classcue.android

import com.google.gson.JsonParser
import org.junit.Assert.*
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec

class LinkProtocolTest {
    private val sample = """{
      "format":"classroom-study-share","version":1,"exported_at":"synthetic",
      "video":{"sha256":"${"0".repeat(64)}","name":"Synthetic","size":3,"duration_ms":10000},
      "subtitles":[{"id":1,"start_ms":0,"end_ms":1000,"text":"Synthetic<>&\u2028",
        "words":[{"word":"Synthetic","start":0.0,"end":0.5,"probability":null}]}],
      "markers":[{"start_ms":0,"end_ms":1000,"title":"Synthetic marker","note":"Note",
        "source_quote":"Synthetic subtitle","trigger_phrase":"Important","confidence":0.9,"analysis_mode":"custom_example"}],
      "analysis_runs":[{"analysis_mode":"custom_example","name":"Synthetic scheme","scheme_revision":2},
        {"analysis_mode":"low_recall","name":"Empty scheme","scheme_revision":0}]
    }"""
    @Test fun semanticDigestMatchesWindowsAndPreservesPersonalChanges() {
        val root = ShareValidator.parse(sample.toByteArray())
        val expected = "7315106680127a55ebd4c646614a413d9bc33704160f97d29ea5cfde6910806d"
        assertEquals(expected, LinkProtocol.semanticDigest(root))
        root.addProperty("exported_at", "another export")
        root["video"].asJsonObject.addProperty("name", "renamed")
        root["analysis_runs"].asJsonArray[0].asJsonObject.addProperty("analysis_mode", "custom_local")
        root["markers"].asJsonArray[0].asJsonObject.addProperty("analysis_mode", "custom_local")
        assertEquals(expected, LinkProtocol.semanticDigest(root))
        root["markers"].asJsonArray[0].asJsonObject.addProperty("importance", "critical")
        assertNotEquals(expected, LinkProtocol.semanticDigest(root))
    }
    @Test fun signedRawPayloadRejectsTamperingAndWrongIdentity() {
        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val public = LinkProtocol.b64(pair.public.encoded)
        val body = JsonParser.parseString("""{"type":"offer","id":"synthetic","sender":"${LinkProtocol.peerId(public)}","recipient":"receiver","sequence":1,"created_at":"synthetic","data":{}}""").asJsonObject
        val signed = LinkProtocol.sign(body, pair.private, public)
        assertEquals("synthetic", LinkProtocol.verify(signed, public).id)
        val tampered = JsonParser.parseString(String(signed)).asJsonObject
        tampered.addProperty("payload", LinkProtocol.b64("{}".toByteArray()))
        assertThrows(IllegalArgumentException::class.java) { LinkProtocol.verify(tampered.toString().toByteArray()) }
        assertThrows(IllegalArgumentException::class.java) { LinkProtocol.verify(signed, "different key") }
    }
    @Test fun decimalCanonicalizationAndPairingCodeAreStable() {
        assertEquals("""{"negative":0,"x":0.0000001}""",
            LinkProtocol.canonical(JsonParser.parseString("""{"negative":-0.0,"x":1e-7}""")))
        assertEquals(LinkProtocol.pairingCode("first", "second", "synthetic-nonce-16"),
            LinkProtocol.pairingCode("second", "first", "synthetic-nonce-16"))
        assertEquals(6, LinkProtocol.pairingCode("first", "second", "synthetic-nonce-16").length)
    }
    @Test fun signedControlRejectsNumericCoercion() {
        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val public = LinkProtocol.b64(pair.public.encoded)
        val body = JsonParser.parseString("""{"type":"offer","id":"synthetic","sender":"${LinkProtocol.peerId(public)}","recipient":"receiver","sequence":1,"created_at":"synthetic","data":{}}""").asJsonObject
        for (invalid in listOf("\"1\"", "1.5", "-1", "true", "99999999999999999999999")) {
            body.add("sequence", JsonParser.parseString(invalid))
            val signed = LinkProtocol.sign(body, pair.private, public)
            assertThrows(IllegalArgumentException::class.java) { LinkProtocol.verify(signed) }
        }
        body.addProperty("sequence", 1)
        val envelope = JsonParser.parseString(String(LinkProtocol.sign(body, pair.private, public))).asJsonObject
        envelope.addProperty("version", "1")
        assertThrows(IllegalArgumentException::class.java) { LinkProtocol.verify(envelope.toString().toByteArray()) }
    }
    @Test fun offerRejectsInvalidHierarchyBlockAndTotalBeforeConfirmation() {
        val hash = "0".repeat(64)
        val valid = JsonParser.parseString("""{
          "title":"Synthetic course","course_id":"folder-synthetic","total_bytes":3,
          "folders":[{"id":"unit","name":"Unit","parent_id":null}],
          "items":[{"id":"$hash","name":"Synthetic","size":3,"duration_ms":1000,
            "mime":"video/mp4","folder_id":"unit","study":null,
            "blocks":[{"index":0,"size":3,"sha256":"$hash"}]}]
        }""").asJsonObject
        LinkProtocol.validateOffer(valid)
        val cycle = valid.deepCopy()
        cycle["folders"].asJsonArray[0].asJsonObject.addProperty("parent_id", "unit")
        assertThrows(IllegalArgumentException::class.java) { LinkProtocol.validateOffer(cycle) }
        val block = valid.deepCopy()
        block["items"].asJsonArray[0].asJsonObject["blocks"].asJsonArray[0].asJsonObject.addProperty("size", "3")
        assertThrows(IllegalArgumentException::class.java) { LinkProtocol.validateOffer(block) }
        val total = valid.deepCopy().apply { addProperty("total_bytes", 2) }
        assertThrows(IllegalArgumentException::class.java) { LinkProtocol.validateOffer(total) }
        val reserved = valid.deepCopy()
        reserved["folders"].asJsonArray[0].asJsonObject.addProperty("id", "\$root")
        assertThrows(IllegalArgumentException::class.java) { LinkProtocol.validateOffer(reserved) }
    }
}
