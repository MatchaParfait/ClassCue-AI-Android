package io.github.matchaparfait.classcue.android

import android.app.UiAutomation
import android.graphics.Bitmap
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class PhysicalStudyFlowTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private var activity: MainActivity? = null

    private fun js(source: String): String {
        val result = arrayOfNulls<String>(1)
        val done = CountDownLatch(1)
        instrumentation.runOnMainSync {
            requireNotNull(activity).bridge.webView.evaluateJavascript(source) { result[0] = it; done.countDown() }
        }
        check(done.await(10, TimeUnit.SECONDS)) { "WebView script timed out" }
        return result[0] ?: "null"
    }
    private fun waitFor(description: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 20000
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "Timed out: $description" }
            Thread.sleep(100)
        }
    }
    private fun dom(expression: String) = js("Boolean($expression)") == "true"
    private fun click(selector: String) {
        check(js("(() => { const e = document.querySelector(${JSONObject.quote(selector)}); if (!e) return false; e.click(); return true; })()") == "true") { "Control missing: $selector" }
    }
    private fun fill(selector: String, text: String) {
        check(js("""(() => {
            const e = document.querySelector(${JSONObject.quote(selector)});
            if (!e) return false;
            Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype, "value").set.call(e, ${JSONObject.quote(text)});
            e.dispatchEvent(new Event("input", {bubbles:true}));
            return true;
        })()""") == "true")
    }
    private fun submit() {
        js("document.querySelector('form').dispatchEvent(new Event('submit', {bubbles:true,cancelable:true}))")
        waitFor("editor saved") { dom("!document.querySelector('.marker-content-editor')") }
    }
    private fun screenshot(name: String) {
        val bitmap = instrumentation.uiAutomation.takeScreenshot() ?: error("Device screenshot unavailable")
        val directory = File(context.getExternalFilesDir(null), "qa-study-sync").apply { mkdirs() }
        File(directory, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
    @Test fun realWebViewEditsQuestionsAndPointsWithoutLosingPlaybackOrSavedChanges() {
        // This test owns the QA application only, never an installed personal library.
        assumeTrue("Run with the isolated QA application ID", context.packageName.endsWith(".qa"))
        val media = MediaAccess(context, { _, _, _ -> }, AtomicBoolean(false))
        val repo = LibraryRepository(context, media)
        val db = LibraryDatabase.get(context)
        val fixture = File(context.cacheDir, "synthetic-ui-${UUID.randomUUID()}.mp4")
        val autoRotation = Settings.System.getInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 1)
        val originalRotation = Settings.System.getInt(context.contentResolver, Settings.System.USER_ROTATION, 0)
        var rotated = false
        var video: VideoRow? = null
        try {
            ImportFlowTest.makeSyntheticVideo(fixture)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", fixture)
            val registered = media.register(uri, true, 0, null)
            video = registered
            val id = registered.id
            db.runInTransaction {
                db.dao().addSubtitles(listOf(SubtitleRow(id, 1, 0, registered.durationMs, "Synthetic lecture transcript", "[]")))
                db.dao().addSchemes(listOf(SchemeRow(id, "medium_recall", "Synthetic AI points", 0)))
                val point = JSONObject().put("start_ms", 100).put("end_ms", 500).put("title", "Synthetic AI point")
                    .put("note", "Original AI note").put("source_quote", "Synthetic lecture transcript")
                    .put("trigger_phrase", "Synthetic trigger").put("confidence", 0.9)
                    .put("analysis_mode", "medium_recall").put("user_start_ms", JSONObject.NULL).put("importance", "standard")
                db.dao().addMarkers(listOf(MarkerRow(UUID.randomUUID().toString(), id, point.toString())))
                db.dao().updateVideo(registered.copy(name = "Synthetic device QA", subtitleCount = 1, markerCount = 1))
            }
            Preferences(context).save(JSONObject().put("onboardingDone", true))
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                var landscapeRotation = UiAutomation.ROTATION_FREEZE_0
                var portraitRotation = UiAutomation.ROTATION_FREEZE_90
                scenario.onActivity {
                    activity = it
                    val mode = requireNotNull(it.display).mode
                    if (mode.physicalWidth < mode.physicalHeight) {
                        landscapeRotation = UiAutomation.ROTATION_FREEZE_90
                        portraitRotation = UiAutomation.ROTATION_FREEZE_0
                    }
                }
                assertTrue(instrumentation.uiAutomation.setRotation(landscapeRotation))
                rotated = true
                waitFor("web app ready") { dom("document.querySelector('.app-shell')") }
                waitFor("landscape viewport") { js("innerWidth > innerHeight") == "true" }
                js("localStorage.removeItem('classcue-review-session'); window.__qaReloadPending = true; location.reload()")
                waitFor("fresh library document and owned fixture") {
                    dom("!window.__qaReloadPending && [...document.querySelectorAll('.video-title')].some(e => e.textContent === 'Synthetic device QA')")
                }
                assertEquals("true", js("""(() => {
                    const title = [...document.querySelectorAll('.video-title')].find(e => e.textContent === 'Synthetic device QA');
                    if (!title) return false;
                    title.click(); return true;
                })()"""))
                waitFor("native video metadata") { dom("document.querySelector('video')?.readyState >= 1") }
                assertEquals("false", js("Boolean(document.querySelector('.preview-banner'))"))
                assertEquals("true", js("document.querySelector('video').duration > 0"))
                click("button[aria-label='播放']")
                waitFor("actual playback advancement") { dom("document.querySelector('video').currentTime > 0.15") }
                click("button[aria-label='暂停']")
                assertTrue(js("document.querySelector('video').currentTime").toDouble() > 0)
                click(".marker-main")
                click("button[aria-label='编辑内容：Synthetic AI point']")
                fill("textarea[aria-label='考点标题']", "Corrected AI point")
                fill("textarea[aria-label='考点备注']", "Corrected on physical tablet")
                submit()
                assertTrue(db.dao().markers(id).any { JSONObject(it.payload).optString("title") == "Corrected AI point" })
                click("button[aria-label='移除考点：Corrected AI point']")
                waitFor("AI point removed") { db.dao().markers(id).first { JSONObject(it.payload).optString("title") == "Corrected AI point" }.excluded }
                js("[...document.querySelectorAll('button')].find(e => e.textContent === '撤销').click()")
                waitFor("AI point restored") { db.dao().markers(id).none { it.excluded } }
                click("button[aria-label='新增考点']")
                fill("textarea[aria-label='考点标题']", "Synthetic manual point")
                submit()
                val manualPoint = db.dao().markers(id).single { JSONObject(it.payload).optString("title") == "Synthetic manual point" }
                assertEquals("manual", manualPoint.origin)
                click("button[aria-label='移除考点：Synthetic manual point']")
                waitFor("manual point removed") { db.dao().marker(manualPoint.id)!!.excluded }
                js("[...document.querySelectorAll('button')].find(e => e.textContent === '撤销').click()")
                waitFor("manual point restored") { !db.dao().marker(manualPoint.id)!!.excluded }
                js("[...document.querySelectorAll('[role=tab]')].find(e => e.textContent === '考题').click()")
                waitFor("question tab") { dom("document.querySelector('button[aria-label=\"新增考题\"]')") }
                click("button[aria-label='新增考题']")
                fill("textarea[aria-label='考题标题']", "Synthetic manual question")
                fill("textarea[aria-label='考题备注']", "Question written offline")
                submit()
                val question = db.dao().markers(id).single { JSONObject(it.payload).optString("title") == "Synthetic manual question" }
                assertEquals("manual", question.origin)
                assertEquals("question_extraction", JSONObject(question.payload).getString("analysis_mode"))
                assertTrue(question.syncId.isNotBlank())
                screenshot("question-landscape")
                click("button[aria-label='移除考题：Synthetic manual question']")
                waitFor("question removed") { db.dao().marker(question.id)!!.excluded }
                js("[...document.querySelectorAll('button')].find(e => e.textContent === '撤销').click()")
                waitFor("question restored") { !db.dao().marker(question.id)!!.excluded }
                assertTrue(instrumentation.uiAutomation.setRotation(portraitRotation))
                waitFor("portrait viewport") { js("innerHeight > innerWidth") == "true" }
                waitFor("portrait player and study panel fit") {
                    dom("""(() => {
                        const player = document.querySelector('.video-frame').getBoundingClientRect();
                        const panel = document.querySelector('.review-data').getBoundingClientRect();
                        return player.right <= innerWidth + 1 && panel.bottom <= innerHeight + 1
                            && panel.top >= player.bottom - 1 && panel.height > 100;
                    })()""")
                }
                assertEquals("false", js("document.documentElement.scrollWidth > innerWidth"))
                instrumentation.waitForIdleSync()
                Thread.sleep(350)
                screenshot("question-portrait")
                scenario.recreate()
                scenario.onActivity { activity = it }
                waitFor("question and video survive recreation") { dom("document.querySelector('video')?.readyState >= 1") }
                js("[...document.querySelectorAll('[role=tab]')].find(e => e.textContent === '考题').click()")
                waitFor("question reloaded") { dom("[...document.querySelectorAll('.marker-main')].some(e => e.textContent === 'Synthetic manual question')") }
                instrumentation.waitForIdleSync()
                Thread.sleep(350)
                screenshot("question-portrait-recreated")
                click("button[aria-label='返回视频库']")
                waitFor("returned to library") { dom("document.querySelector('.video-title')") }
            }
        } finally {
            activity = null
            if (rotated) {
                instrumentation.uiAutomation.setRotation(originalRotation)
                if (autoRotation != 0) instrumentation.uiAutomation.setRotation(UiAutomation.ROTATION_UNFREEZE)
            }
            video?.let { repo.execute("removeVideo", JSONObject().put("id", it.id)) }
            fixture.delete()
        }
    }
}
