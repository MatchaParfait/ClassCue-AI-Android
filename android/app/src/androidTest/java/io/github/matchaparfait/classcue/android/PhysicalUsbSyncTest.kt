package io.github.matchaparfait.classcue.android

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.google.gson.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.ScheduledExecutorService

/** Explicit opt-in MTP peer. All fixture coordination stays in the isolated QA tree. */
class PhysicalUsbSyncTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private fun obj(vararg entries: Pair<String, Any?>) = JsonObject().apply {
        entries.forEach { (key, value) -> add(key, LinkProtocol.gson.toJsonTree(value)) }
    }
    private fun waitFor(description: String, action: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 120000
        while (!action()) {
            check(System.currentTimeMillis() < deadline) { "Timed out: $description" }
            Thread.sleep(500)
        }
    }
    @Test fun realMtpRoundTripWithTheIndependentWindowsPeer() {
        assumeTrue(context.packageName.endsWith(".qa") &&
            InstrumentationRegistry.getArguments().getString("usbSync") == "true")
        assertEquals("ClassCue-Link-QA", BuildConfig.LINK_ROOT_NAME)
        // Only this explicitly opted-in QA package owns these synthetic fixtures.
        val resetRepo = LibraryRepository(context, MediaAccess(context, { _, _, _ -> }, AtomicBoolean(false)))
        LibraryDatabase.get(context).dao().videos().forEach {
            resetRepo.execute("removeVideo", JSONObject().put("id", it.id))
        }
        LinkJournal(context).use { ownJournal -> ownJournal.entries("").forEach { ownJournal.remove(it.first) } }
        val uri = DocumentsContract.buildTreeDocumentUri("com.android.externalstorage.documents",
            "primary:Documents/${BuildConfig.LINK_ROOT_NAME}")
        if (context.contentResolver.persistedUriPermissions.none { it.uri == uri && it.isReadPermission && it.isWritePermission }) {
            Preferences(context).save(JSONObject().put("onboardingDone", true))
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                lateinit var activity: MainActivity
                scenario.onActivity { activity = it }
                waitFor("WebView") {
                    val done = CountDownLatch(1)
                    var loaded = false
                    instrumentation.runOnMainSync {
                        activity.bridge.webView.evaluateJavascript("Boolean(window.Capacitor?.Plugins?.ClassCueLink)") {
                            loaded = it == "true"; done.countDown()
                        }
                    }
                    done.await(5, TimeUnit.SECONDS) && loaded
                }
                instrumentation.runOnMainSync {
                    activity.bridge.webView.evaluateJavascript(
                        "window.Capacitor.Plugins.ClassCueLink.authorize().catch(e => console.error(e))", null)
                }
                waitFor("system SAF directory consent") {
                    context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isWritePermission }
                }
            }
        }
        // Keep the QA activity visible: vendor background freezing also freezes instrumentation.
        val foreground = ActivityScenario.launch(MainActivity::class.java)
        var linkPlugin: ClassCueLinkPlugin? = null
        foreground.onActivity {
            it.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            linkPlugin = it.bridge.getPlugin("ClassCueLink").instance as ClassCueLinkPlugin
        }
        waitFor("link worker initialized") {
            try {
                ClassCueLinkPlugin::class.java.getDeclaredField("engine").apply { isAccessible = true }.get(linkPlugin) != null
            } catch (_: Exception) { false }
        }
        // The test drives its own engine serially, so there must be one identity publisher.
        (ClassCueLinkPlugin::class.java.getDeclaredField("worker").apply { isAccessible = true }
            .get(linkPlugin) as ScheduledExecutorService).shutdownNow()
        val db = LibraryDatabase.get(context)
        val repo = LibraryRepository(context, MediaAccess(context, { _, _, _ -> }, AtomicBoolean(false)))
        val engine = LinkEngine(context)
        val tree = LinkTree(context, uri)
        val journal = LinkJournal(context)
        engine.active.set(true)
        engine.authorize(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        var command = -1
        var status = ""
        val deadline = System.currentTimeMillis() + 12 * 60000
        fun documents() = JsonArray().apply {
            db.dao().videos().forEach { add(StudySyncStore(db).export(it.id)) }
        }
        try {
            while (System.currentTimeMillis() < deadline) {
                engine.tick()
                var snapshot = engine.snapshot()
                snapshot["pairings"].asJsonArray.map { it.asJsonObject }.forEach {
                    engine.execute("pair", obj("id" to it["id"], "accept" to true))
                }
                snapshot["tasks"].asJsonArray.map { it.asJsonObject }
                    .filter { it["direction"].asString == "incoming" && it["state"].asString == "awaiting_confirmation" }
                    .forEach { task ->
                        val items = task["offer"].asJsonObject["items"].asJsonArray.map { obj("id" to it.asJsonObject["id"], "action" to "receive") }
                        engine.execute("accept", obj("id" to task["id"], "accepted" to true, "items" to items))
                    }
                snapshot["syncTasks"].asJsonArray.map { it.asJsonObject }
                    .filter { it["state"].asString == "awaiting_confirmation" &&
                        it["preview"].asJsonObject["conflicts"].asJsonArray.isEmpty() }
                    .forEach { engine.execute("acceptSync", obj("id" to it["id"], "choices" to emptyMap<String, String>())) }
                val bytes = tree.read("qa/control.json")
                if (bytes != null) {
                    val control = JsonParser.parseString(String(bytes, Charsets.UTF_8)).asJsonObject
                    val sequence = control["sequence"].asInt
                    if (sequence > command) {
                        when (control["action"].asString) {
                            "edit" -> {
                                val video = db.dao().videos().single { it.name == "Synthetic A" }
                                val points = db.dao().markers(video.id).filter { JSONObject(it.payload).getString("analysis_mode") == "medium_recall" }
                                    .sortedBy { JSONObject(it.payload).getLong("start_ms") }
                                repo.execute("updateMarker", JSONObject().put("id", points[0].id).put("title", "Tablet corrected AI point").put("note", "Offline tablet note"))
                                repo.execute("updateMarker", JSONObject().put("id", points[1].id).put("excluded", true))
                                repo.execute("createMarker", JSONObject().put("videoId", video.id).put("kind", "point").put("timeMs", 700).put("name", "Tablet added point"))
                                repo.execute("createMarker", JSONObject().put("videoId", video.id).put("kind", "question").put("timeMs", 800).put("name", "Tablet added question"))
                                val removed = repo.execute("createMarker", JSONObject().put("videoId", video.id).put("kind", "question")
                                    .put("timeMs", 900).put("name", "Tablet removed question"))
                                repo.execute("updateMarker", JSONObject().put("id", removed.getString("id")).put("excluded", true))
                            }
                            "conflict" -> {
                                val video = db.dao().videos().single { it.name == "Synthetic A" }
                                val marker = db.dao().markers(video.id).single { JSONObject(it.payload).optString("title") == "Tablet corrected AI point" }
                                repo.execute("updateMarker", JSONObject().put("id", marker.id).put("title", "Tablet conflict choice"))
                            }
                            "restore" -> {
                                val video = db.dao().videos().single { it.name == "Synthetic A" }
                                db.dao().markers(video.id).filter { it.excluded }.forEach {
                                    repo.execute("updateMarker", JSONObject().put("id", it.id).put("excluded", false))
                                }
                            }
                            "sync" -> engine.execute("syncStudies", obj("peer_id" to snapshot["peers"].asJsonArray.single().asJsonObject["peer_id"]))
                            "inspect" -> Unit
                            "stop" -> {
                                tree.write("qa/final.json", LinkProtocol.gson.toJson(documents()).toByteArray(Charsets.UTF_8))
                                tree.write("qa/state.json", LinkProtocol.gson.toJson(obj("command" to sequence, "stopped" to true)).toByteArray(Charsets.UTF_8))
                                return
                            }
                            else -> error("Unknown synthetic QA command")
                        }
                        command = sequence
                        tree.write("qa/documents.json", LinkProtocol.gson.toJson(documents()).toByteArray(Charsets.UTF_8))
                    }
                }
                snapshot = engine.snapshot()
                val state = obj("command" to command, "videos" to db.dao().videos().size,
                    "sync" to snapshot["syncTasks"], "tasks" to snapshot["tasks"], "error" to snapshot["error"])
                val encoded = LinkProtocol.gson.toJson(state)
                if (encoded != status) {
                    tree.write("qa/state.json", encoded.toByteArray(Charsets.UTF_8)); status = encoded
                }
                Thread.sleep(500)
            }
            fail("Windows MTP coordinator did not finish")
        } finally {
            engine.close(); journal.close()
            foreground.close()
        }
    }
}
