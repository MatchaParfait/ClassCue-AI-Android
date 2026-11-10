package io.github.matchaparfait.classcue.android

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import com.google.gson.*
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID
import android.database.sqlite.SQLiteDatabase

class StudySyncStoreTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private fun seed(db: LibraryDatabase): String {
        val id = UUID.randomUUID().toString()
        db.dao().addVideo(VideoRow(id, "Synthetic", "content://synthetic/video", "a".repeat(64), 3, 10000, 0, null, false, 1))
        db.dao().addSubtitles(listOf(SubtitleRow(id, 1, 0, 10000, "Synthetic transcript", "[]")))
        db.dao().addSchemes(listOf(SchemeRow(id, "medium_recall", "Synthetic", 0)))
        val payload = JsonObject().apply {
            addProperty("start_ms", 1000); addProperty("end_ms", 2000); addProperty("title", "Synthetic point")
            addProperty("note", ""); addProperty("source_quote", "Synthetic"); addProperty("trigger_phrase", "Synthetic")
            addProperty("confidence", 1); addProperty("analysis_mode", "medium_recall")
            add("user_start_ms", JsonNull.INSTANCE); addProperty("importance", "standard")
        }
        db.dao().addMarkers(listOf(MarkerRow(UUID.randomUUID().toString(), id, payload.toString())))
        return id
    }
    private fun request(document: JsonObject, base: String? = null) = JsonObject().apply {
        addProperty("bootstrap", base == null); add("base_digest", base?.let { JsonPrimitive(it) } ?: JsonNull.INSTANCE)
        add("document", document)
    }
    @Test fun bootstrapReplayAndNewEditsAreDurableAndAtomic() {
        val db = Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java).build()
        try {
            val video = seed(db); val store = StudySyncStore(db)
            val local = store.export(video)
            val remote = local.deepCopy()
            val remoteRow = remote["records"].asJsonArray.single().asJsonObject
            val remoteId = UUID.randomUUID().toString(); remoteRow.addProperty("id", remoteId)
            val originalLocalId = db.dao().markers(video).single().id
            val firstRequest = request(remote); val exchange = UUID.randomUUID().toString()
            val plan = store.preview("synthetic-peer", firstRequest)
            val saved = store.accept("synthetic-peer", exchange, firstRequest, StudySyncProtocol.digest(plan.local), emptyMap())
            assertEquals(originalLocalId, db.dao().markers(video).single().id)
            assertEquals(remoteId, db.dao().markers(video).single().syncId)
            assertEquals(saved, store.replay("synthetic-peer", exchange, firstRequest))
            assertEquals(1, db.dao().markers(video).size)

            val next = saved.deepCopy()
            next["records"].asJsonArray.single().asJsonObject.addProperty("removed", true)
            val nextRequest = request(next, StudySyncProtocol.digest(saved))
            val preview = store.preview("synthetic-peer", nextRequest)
            val stale = db.dao().markers(video).single()
            val payload = JsonParser.parseString(stale.payload).asJsonObject.apply { addProperty("note", "New local edit") }
            db.dao().updateMarker(stale.copy(payload = payload.toString()))
            try {
                store.accept("synthetic-peer", UUID.randomUUID().toString(), nextRequest, StudySyncProtocol.digest(preview.local), emptyMap())
                fail("A stale preview must not overwrite the local edit")
            } catch (_: IllegalArgumentException) { }
            assertFalse(db.dao().markers(video).single().excluded)
            assertEquals(saved, store.replay("synthetic-peer", exchange, firstRequest))
            val refreshed = store.preview("synthetic-peer", nextRequest)
            assertEquals(1, refreshed.merged.conflicts.size)
        } finally { db.close() }
    }
    @Test fun receiptPreservesNewLocalEditsAndReplayCannotRollThemBack() {
        val db = Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java).build()
        try {
            val video = seed(db); val store = StudySyncStore(db)
            val doc = store.export(video)
            val first = request(doc); val plan = store.preview("peer", first)
            store.accept("peer", UUID.randomUUID().toString(), first, StudySyncProtocol.digest(plan.local), emptyMap())
            val sent = store.request("peer", video); val receipt = doc.deepCopy()
            receipt["records"].asJsonArray.single().asJsonObject.addProperty("title", "Computer title")
            val old = db.dao().markers(video).single()
            val payload = JsonParser.parseString(old.payload).asJsonObject.apply { addProperty("note", "New local note") }
            db.dao().updateMarker(old.copy(payload = payload.toString()))
            val preview = store.previewReceipt(sent["document"].asJsonObject, receipt)
            val id = UUID.randomUUID().toString()
            store.acceptReceipt("peer", id, sent, receipt, StudySyncProtocol.digest(preview.local), emptyMap())
            val result = JsonParser.parseString(db.dao().markers(video).single().payload).asJsonObject
            assertEquals("Computer title", result["title"].asString); assertEquals("New local note", result["note"].asString)
            store.acceptReceipt("peer", id, sent, receipt, "unused-on-replay", emptyMap())
            assertEquals(result, JsonParser.parseString(db.dao().markers(video).single().payload))
            val changed = sent.deepCopy().apply { addProperty("bootstrap", true) }
            try { store.replay("peer", id, changed); fail("Reused request ID must be rejected") } catch (_: IllegalArgumentException) { }
        } finally { db.close() }
    }
    @Test fun anotherComputerCannotRewriteAnEstablishedVideoIdentity() {
        val db = Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java).build()
        try {
            val video = seed(db); val store = StudySyncStore(db)
            val first = request(store.export(video))
            val plan = store.preview("first-peer", first)
            val saved = store.accept("first-peer", UUID.randomUUID().toString(), first, StudySyncProtocol.digest(plan.local), emptyMap())
            val marker = db.dao().markers(video).single()
            val baseline = db.dao().syncBase("first-peer", video)
            val remote = saved.deepCopy().apply {
                this["records"].asJsonArray.single().asJsonObject.addProperty("id", UUID.randomUUID().toString())
            }
            val second = request(remote)
            try { store.preview("second-peer", second); fail("A second computer must not rewrite existing IDs") }
            catch (_: IllegalArgumentException) { }
            try {
                store.accept("second-peer", UUID.randomUUID().toString(), second, StudySyncProtocol.digest(saved), emptyMap())
                fail("A second computer must not commit")
            } catch (_: IllegalArgumentException) { }
            assertEquals(saved, store.export(video))
            assertEquals(marker, db.dao().markers(video).single())
            assertEquals(baseline, db.dao().syncBase("first-peer", video))
            assertNull(db.dao().syncBase("second-peer", video))
            assertTrue(store.preview("first-peer", store.request("first-peer", video)).merged.conflicts.isEmpty())
        } finally { db.close() }
    }
    @Test fun partiallyMatchingCustomSchemeKeepsUnmatchedLocalRecords() {
        val db = Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java).build()
        try {
            val video = seed(db); val dao = db.dao()
            dao.addSchemes(listOf(SchemeRow(video, "custom_local", "Synthetic custom", 1)))
            val original = dao.markers(video).single()
            dao.updateMarker(original.copy(payload = jsonPayload(original).apply {
                addProperty("analysis_mode", "custom_local")
            }.toString()))
            val extra = original.copy(id = UUID.randomUUID().toString(), payload = jsonPayload(original).apply {
                addProperty("analysis_mode", "custom_local"); addProperty("start_ms", 5000); addProperty("end_ms", 6000)
            }.toString())
            dao.addMarkers(listOf(extra))
            val store = StudySyncStore(db); val local = store.export(video)
            val remoteRow = local["records"].asJsonArray.first { it.asJsonObject["start_ms"].asInt == 1000 }.asJsonObject.deepCopy().apply {
                addProperty("id", UUID.randomUUID().toString()); addProperty("mode", "custom_computer")
            }
            val remote = local.deepCopy().apply { add("records", JsonArray().apply { add(remoteRow) }) }
            val request = request(remote); val plan = store.preview("peer", request)
            assertTrue(plan.merged.conflicts.isEmpty())
            val saved = store.accept("peer", UUID.randomUUID().toString(), request, StudySyncProtocol.digest(plan.local), emptyMap())
            assertEquals(saved, store.export(video))
            assertEquals(setOf(original.id, extra.id), dao.markers(video).map { it.id }.toSet())
            assertEquals(setOf("custom_computer"), StudySyncProtocol.records(saved).values.map { it["mode"].asString }.toSet())
            assertEquals(2, dao.markers(video).size)
        } finally { db.close() }
    }
    private fun jsonPayload(row: MarkerRow) = JsonParser.parseString(row.payload).asJsonObject
    @Test fun everyPreviousSchemaUpgradesWithoutLosingProgressOrRemovedPoints() {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        for (version in 1..5) {
            val name = "synthetic-sync-migration-${UUID.randomUUID()}.db"
            val schema = assets.open("io.github.matchaparfait.classcue.android.LibraryDatabase/$version.json").bufferedReader().use {
                JsonParser.parseString(it.readText()).asJsonObject["database"].asJsonObject
            }
            val raw = SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(name), null)
            raw.use {
                schema["entities"].asJsonArray.forEach { element ->
                    val entity = element.asJsonObject; val table = entity["tableName"].asString
                    raw.execSQL(entity["createSql"].asString.replace("\${TABLE_NAME}", table))
                    entity["indices"]?.asJsonArray?.forEach { index ->
                        raw.execSQL(index.asJsonObject["createSql"].asString.replace("\${TABLE_NAME}", table))
                    }
                }
                schema["setupQueries"].asJsonArray.forEach { raw.execSQL(it.asString) }
                raw.execSQL("INSERT INTO videos(id,name,uri,hash,size,durationMs,addedAt,folderId,copied,subtitleCount,markerCount,positionMs,thumbnail) VALUES('v','Synthetic','content://synthetic','abc',3,10000,0,NULL,0,1,1,3210,0)")
                raw.execSQL("INSERT INTO markers(id,videoId,payload,excluded) VALUES('m','v','{}',1)")
                raw.execSQL("INSERT INTO schemes(videoId,mode,name,revision) VALUES('v','medium_recall','Synthetic',0)")
                raw.execSQL("INSERT INTO subtitles(videoId,segmentId,startMs,endMs,text,wordsJson) VALUES('v',1,0,10000,'Synthetic','[]')")
                raw.version = version
            }
            val db = Room.databaseBuilder(context, LibraryDatabase::class.java, name)
                .addMigrations(LibraryDatabase.MIGRATION_1_2, LibraryDatabase.MIGRATION_2_3,
                    LibraryDatabase.MIGRATION_3_4, LibraryDatabase.MIGRATION_4_5, LibraryDatabase.MIGRATION_5_6).build()
            try {
                assertEquals(3210L, db.dao().video("v")!!.positionMs)
                assertTrue(db.dao().marker("m")!!.excluded)
                assertEquals("", db.dao().marker("m")!!.syncId)
                assertEquals("analysis", db.dao().marker("m")!!.origin)
                assertEquals(1, db.dao().subtitles("v", 0, 10).size)
                assertTrue(db.dao().syncBases("v").isEmpty())
            } finally { db.close(); context.deleteDatabase(name) }
        }
    }
}
