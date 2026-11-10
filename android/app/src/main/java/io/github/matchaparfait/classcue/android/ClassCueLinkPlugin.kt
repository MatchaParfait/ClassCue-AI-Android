package io.github.matchaparfait.classcue.android

import android.app.Activity
import android.content.Intent
import android.provider.DocumentsContract
import android.view.WindowManager
import androidx.activity.result.ActivityResult
import com.getcapacitor.*
import com.getcapacitor.annotation.ActivityCallback
import com.getcapacitor.annotation.CapacitorPlugin
import com.google.gson.JsonParser
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@CapacitorPlugin(name = "ClassCueLink")
class ClassCueLinkPlugin : Plugin() {
    private val worker = Executors.newSingleThreadScheduledExecutor()
    private lateinit var engine: LinkEngine
    @Volatile private var requestedActive = false
    @Volatile private var paused = false
    override fun load() {
        worker.execute {
            try { engine = LinkEngine(context) }
            catch (e: Exception) { notifyListeners("linkError", JSObject().put("message", e.message)) }
        }
        worker.scheduleWithFixedDelay({
            if (::engine.isInitialized) engine.tick()
        }, 1, 1, TimeUnit.SECONDS)
    }
    private fun updateActive() {
        if (::engine.isInitialized) engine.active.set(requestedActive && !paused)
        activity.runOnUiThread {
            if (requestedActive && !paused) activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
    @PluginMethod fun setActive(call: PluginCall) {
        requestedActive = call.getBoolean("active", false) == true
        updateActive()
        call.resolve()
    }
    @PluginMethod fun execute(call: PluginCall) {
        worker.execute {
            try {
                check(::engine.isInitialized) { "连接模块未能初始化，请重新打开应用" }
                engine.active.set(requestedActive && !paused)
                val action = call.getString("action") ?: error("缺少传输操作")
                val result = engine.execute(action, JsonParser.parseString(call.data.toString()).asJsonObject)
                call.resolve(JSObject(result.toString()))
            } catch (e: Exception) { call.reject(e.message ?: "传输操作失败", e) }
        }
    }
    @PluginMethod fun authorize(call: PluginCall) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
        ).putExtra(DocumentsContract.EXTRA_INITIAL_URI, DocumentsContract.buildDocumentUri(
            "com.android.externalstorage.documents",
            if (BuildConfig.LINK_ROOT_NAME == "ClassCue-Link-QA") "primary:Documents/${BuildConfig.LINK_ROOT_NAME}" else "primary:Documents"))
        startActivityForResult(call, intent, "directorySelected")
    }
    @ActivityCallback private fun directorySelected(call: PluginCall?, result: ActivityResult) {
        if (call == null) return
        if (result.resultCode != Activity.RESULT_OK) { call.resolve(JSObject().put("cancelled", true)); return }
        val intent = result.data ?: return call.reject("未返回授权目录")
        val uri = intent.data ?: return call.reject("未返回授权目录")
        worker.execute {
            try {
                check(::engine.isInitialized) { "连接模块未初始化" }
                engine.authorize(uri, intent.flags); call.resolve(JSObject(engine.snapshot().toString()))
            } catch (e: Exception) { call.reject(e.message ?: "目录授权失败", e) }
        }
    }
    override fun handleOnPause() { paused = true; updateActive(); super.handleOnPause() }
    override fun handleOnResume() { paused = false; updateActive(); super.handleOnResume() }
    override fun handleOnDestroy() {
        requestedActive = false; updateActive()
        if (::engine.isInitialized) engine.active.set(false)
        worker.shutdownNow()
        super.handleOnDestroy()
    }
}
