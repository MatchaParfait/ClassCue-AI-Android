package io.github.matchaparfait.classcue.android

import com.google.gson.*
import org.junit.Assert.*
import org.junit.Test

class StudySyncProtocolTest {
    @Test fun canonicalVectorMatchesTheIndependentWindowsContract() {
        val value = JsonParser.parseString("""{"id":1,"start_ms":0,"end_ms":1000,"text":"Synthetic subtitle"}""")
        assertEquals("efbf896bd16cba4adf92527642b1f1f8844f71b3c6911d13bd73ab189c4bc2f1", StudySyncProtocol.digest(value))
        val characters = JsonObject().apply { addProperty("text", "<>&\u2028\u2029"); addProperty("number", 1e-7) }
        assertEquals("{\"number\":0.0000001,\"text\":\"<>&\\u2028\\u2029\"}", LinkProtocol.canonical(characters))
    }
    private val first = "10000000-0000-0000-0000-000000000001"
    private val second = "10000000-0000-0000-0000-000000000002"
    private fun record(id: String = first, start: Long = 1000): JsonObject = JsonObject().apply {
        addProperty("id", id); addProperty("kind", "point"); addProperty("origin", "analysis")
        addProperty("mode", "medium_recall"); addProperty("scheme_name", "Synthetic scheme"); addProperty("scheme_revision", 0)
        addProperty("start_ms", start); addProperty("end_ms", start + 1000)
        addProperty("title", "Synthetic point"); addProperty("note", ""); addProperty("source_quote", "Synthetic quote")
        addProperty("trigger_phrase", "Synthetic trigger"); addProperty("confidence", 1)
        add("user_start_ms", JsonNull.INSTANCE); addProperty("importance", "standard"); addProperty("removed", false)
        addProperty("anchor", StudySyncProtocol.anchor(this))
    }
    private fun document(vararg records: JsonObject) = JsonObject().apply {
        addProperty("format", "classcue-study-sync"); addProperty("version", 1)
        addProperty("video_sha256", "a".repeat(64)); addProperty("duration_ms", 10000)
        addProperty("transcript_digest", "b".repeat(64))
        add("records", JsonArray().apply { records.forEach { add(it) } })
    }
    private fun row(doc: JsonObject, index: Int = 0) = doc["records"].asJsonArray[index].asJsonObject
    private fun rejected(action: () -> Unit) {
        try { action(); fail("Expected invalid sync data to be rejected") } catch (_: IllegalArgumentException) { }
    }
    @Test fun separateFieldEditsMergeWithoutLosingEitherSide() {
        val base = document(record()); val local = base.deepCopy(); val remote = base.deepCopy()
        row(local).addProperty("title", "Local title"); row(remote).addProperty("importance", "critical")
        val result = StudySyncProtocol.merge(base, local, remote)
        assertTrue(result.conflicts.isEmpty())
        assertEquals("Local title", row(result.document)["title"].asString)
        assertEquals("critical", row(result.document)["importance"].asString)
    }
    @Test fun removalIsPersistentAndRestorationIsAnExplicitChange() {
        val base = document(record()); val local = base.deepCopy()
        row(local).addProperty("removed", true)
        val removed = StudySyncProtocol.merge(base, local, base).document
        assertTrue(row(removed)["removed"].asBoolean)
        val restored = removed.deepCopy(); row(restored).addProperty("removed", false)
        assertFalse(row(StudySyncProtocol.merge(removed, restored, removed).document)["removed"].asBoolean)
    }
    @Test fun removeVersusEditRequiresARecordChoice() {
        val base = document(record()); val local = base.deepCopy(); val remote = base.deepCopy()
        row(local).addProperty("removed", true); row(remote).addProperty("note", "New remote note")
        assertEquals(listOf("removed"), StudySyncProtocol.merge(base, local, remote).conflicts.single().fields)
        val result = StudySyncProtocol.merge(base, local, remote, mapOf(first to "remote"))
        assertTrue(result.conflicts.isEmpty()); assertFalse(row(result.document)["removed"].asBoolean)
        assertEquals("New remote note", row(result.document)["note"].asString)
    }
    @Test fun concurrentSameFieldChangesStayVisibleUntilChosen() {
        val base = document(record()); val local = base.deepCopy(); val remote = base.deepCopy()
        row(local).addProperty("title", "Local"); row(remote).addProperty("title", "Remote")
        assertEquals(listOf("title"), StudySyncProtocol.merge(base, local, remote).conflicts.single().fields)
        assertEquals("Remote", row(StudySyncProtocol.merge(base, local, remote, mapOf(first to "remote")).document)["title"].asString)
    }
    @Test fun bothDevicesCanAddRecordsAndRepeatedMergesDoNotDuplicateThem() {
        val base = document(); val local = document(record()); val remote = document(record(second, 5000))
        val result = StudySyncProtocol.merge(base, local, remote).document
        assertEquals(2, result["records"].asJsonArray.size())
        assertEquals(result, StudySyncProtocol.merge(result, result, result).document)
    }
    @Test fun absentBaselineRecordsCannotMasqueradeAsDeletion() {
        val base = document(record())
        rejected { StudySyncProtocol.merge(base, base, document()) }
    }
    @Test fun bootstrapAdoptsRemoteIdentityButDoesNotOverwriteLocalEdits() {
        val local = document(record()); row(local).addProperty("importance", "critical")
        val remote = document(record(second))
        val aligned = StudySyncProtocol.alignBootstrap(local, remote)
        assertEquals(second, aligned.aliases[first])
        assertEquals(second, row(aligned.document)["id"].asString)
        val result = StudySyncProtocol.merge(null, aligned.document, remote)
        assertEquals(listOf("importance"), result.conflicts.single().fields)
    }
    @Test fun ambiguousLegacyAnchorsAreRejected() {
        val local = document(record(), record(second))
        rejected { StudySyncProtocol.alignBootstrap(local, document(record())) }
    }
    @Test fun builtinSchemeMetadataDoesNotBlockIndependentQuestionAdds() {
        fun question(id: String, name: String, revision: Int) = record(id).apply {
            addProperty("kind", "question"); addProperty("mode", "question_extraction")
            addProperty("scheme_name", name); addProperty("scheme_revision", revision)
            addProperty("anchor", StudySyncProtocol.anchor(this))
        }
        val local = document(question(first, "视频考题", 7))
        val remote = document(question(second, "考题", 0))
        val result = StudySyncProtocol.merge(document(), local, remote)
        assertTrue(result.conflicts.isEmpty())
        assertEquals(2, result.document["records"].asJsonArray.size())
        StudySyncProtocol.records(result.document).values.forEach {
            assertEquals("视频考题", it["scheme_name"].asString)
            assertEquals(0, it["scheme_revision"].asInt)
        }
    }
    @Test fun bootstrapAlignsTheEntireCustomSchemeIncludingUnmatchedRecords() {
        fun custom(id: String, start: Long, mode: String) = record(id, start).apply {
            addProperty("mode", mode); addProperty("anchor", StudySyncProtocol.anchor(this))
        }
        val local = document(custom(first, 1000, "custom_local"), custom(second, 5000, "custom_local"))
        val remoteId = "20000000-0000-0000-0000-000000000001"
        val remote = document(custom(remoteId, 1000, "custom_computer"))
        val aligned = StudySyncProtocol.alignBootstrap(local, remote)
        assertEquals(mapOf(first to remoteId), aligned.aliases)
        assertEquals(setOf("custom_computer"), StudySyncProtocol.records(aligned.document).values.map { it["mode"].asString }.toSet())
        val merged = StudySyncProtocol.merge(null, aligned.document, remote)
        assertTrue(merged.conflicts.isEmpty())
        assertEquals(2, merged.document["records"].asJsonArray.size())
    }
    @Test fun delayedReceiptPreservesEditsMadeAfterSending() {
        val sent = document(record()); val current = sent.deepCopy(); val receipt = sent.deepCopy()
        row(current).addProperty("note", "Edited while unplugged")
        row(receipt).addProperty("title", "Computer update")
        val result = StudySyncProtocol.merge(sent, current, receipt)
        assertTrue(result.conflicts.isEmpty())
        assertEquals("Edited while unplugged", row(result.document)["note"].asString)
        assertEquals("Computer update", row(result.document)["title"].asString)
    }
    @Test fun identityAndStrictTypesAreCheckedBeforeMerging() {
        val base = document(record())
        val wrongVideo = base.deepCopy().apply { addProperty("video_sha256", "c".repeat(64)) }
        rejected { StudySyncProtocol.merge(base, base, wrongVideo) }
        rejected { StudySyncProtocol.validate(base.deepCopy().apply { addProperty("path", "untrusted") }) }
        rejected { StudySyncProtocol.validate(base.deepCopy().apply { row(this).addProperty("removed", "true") }) }
        rejected { StudySyncProtocol.validate(base.deepCopy().apply { row(this).addProperty("start_ms", 1500) }) }
        rejected { StudySyncProtocol.validate(base.deepCopy().apply { row(this).addProperty("confidence", Double.NaN) }) }
    }
    @Test fun questionsUseASeparateKindWithoutPretendingToBeAnalysis() {
        val question = record().apply {
            addProperty("kind", "question"); addProperty("mode", "question_extraction"); addProperty("origin", "manual")
            addProperty("anchor", StudySyncProtocol.anchor(this))
        }
        assertEquals("manual", row(StudySyncProtocol.validate(document(question)))["origin"].asString)
    }
}
