package io.github.matchaparfait.classcue.android

import android.app.Activity
import android.content.Intent
import androidx.activity.result.ActivityResult
import com.getcapacitor.*
import com.getcapacitor.annotation.ActivityCallback
import com.getcapacitor.annotation.CapacitorPlugin
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import org.json.JSONObject

@CapacitorPlugin(name = "ClassCue")
class ClassCuePlugin : Plugin() {
    private val worker = Executors.newSingleThreadExecutor()
    private val cancelled = AtomicBoolean(false)
    private val pickerBusy = AtomicBoolean(false)
    private lateinit var media: MediaAccess
    private lateinit var library: LibraryRepository
    private lateinit var importer: StudyImport
    private var lastProgress = 0L
    override fun load() {
        media = MediaAccess(context, { phase, name, progress ->
            val now = System.currentTimeMillis()
            if (now - lastProgress > 120 || progress >= 1) {
                lastProgress = now
                notifyListeners("operation", JSObject().put("phase", phase).put("name", name).put("progress", progress.coerceIn(0.0, 1.0)))
            }
        }, cancelled)
        library = LibraryRepository(context, media)
        importer = StudyImport(context, media)
        worker.execute { media.cleanTemporary() }
    }
    override fun handleOnDestroy() {
        cancelled.set(true)
        worker.shutdown()
        super.handleOnDestroy()
    }
    private fun run(call: PluginCall, operation: () -> JSONObject) {
        worker.execute {
            try { call.resolve(JSObject(operation().toString())) }
            catch (e: Exception) { call.reject(e.message ?: "本地操作失败", e) }
            finally { notifyListeners("operation", JSObject().put("phase", "idle").put("progress", 1)) }
        }
    }
    @PluginMethod fun execute(call: PluginCall) {
        val action = call.getString("action") ?: return call.reject("缺少操作名称")
        if (action == "cancelOperation") { cancelled.set(true); call.resolve(JSObject()); return }
        run(call) {
            if (action == "confirmShare") { cancelled.set(false); importer.confirm(call.getString("token") ?: error("缺少预览令牌")) }
            else library.execute(action, call.data)
        }
    }
    private fun picker(call: PluginCall, type: String, callback: String, multiple: Boolean = false) {
        if (!pickerBusy.compareAndSet(false, true)) { call.reject("文件选择器已打开"); return }
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType(type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multiple)
        try { startActivityForResult(call, intent, callback) }
        catch (e: Exception) { pickerBusy.set(false); call.reject("无法打开系统文件选择器", e) }
    }
    @PluginMethod fun pickVideos(call: PluginCall) = picker(call, "video/*", "videosSelected", true)
    @PluginMethod fun previewShare(call: PluginCall) = picker(call, "*/*", "shareSelected")
    @PluginMethod fun reassociate(call: PluginCall) = picker(call, "video/*", "reassociateSelected")
    @ActivityCallback private fun videosSelected(call: PluginCall?, result: ActivityResult) {
        pickerBusy.set(false)
        if (call == null) return
        if (result.resultCode != Activity.RESULT_OK) { call.resolve(JSObject().put("cancelled", true)); return }
        val intent = result.data ?: return call.reject("未返回所选文件")
        val uris = if (intent.clipData != null) (0 until intent.clipData!!.itemCount).map { intent.clipData!!.getItemAt(it).uri } else listOfNotNull(intent.data)
        cancelled.set(false)
        run(call) {
            val folder = call.getString("folderId")
            if (folder != null) require(LibraryDatabase.get(context).dao().folder(folder) != null) { "文件夹不存在" }
            var imported = 0
            val failures = mutableListOf<String>()
            for (uri in uris) {
                media.checkCancelled()
                try { media.register(uri, call.getBoolean("copy", false) == true, intent.flags, folder); imported++ }
                catch (e: java.io.InterruptedIOException) { throw e }
                catch (e: Exception) { failures.add(e.message ?: "导入失败") }
            }
            if (failures.isNotEmpty()) error("已登记 $imported 个视频；${failures.joinToString("；")}")
            JSONObject().put("cancelled", false).put("imported", imported)
        }
    }
    @ActivityCallback private fun shareSelected(call: PluginCall?, result: ActivityResult) {
        pickerBusy.set(false)
        if (call == null) return
        if (result.resultCode != Activity.RESULT_OK) { call.resolve(JSObject().put("cancelled", true)); return }
        val uri = result.data?.data ?: return call.reject("未返回学习包")
        cancelled.set(false)
        run(call) { importer.preview(uri, call.getString("videoId")) }
    }
    @ActivityCallback private fun reassociateSelected(call: PluginCall?, result: ActivityResult) {
        pickerBusy.set(false)
        if (call == null) return
        if (result.resultCode != Activity.RESULT_OK) { call.resolve(JSObject().put("cancelled", true)); return }
        val intent = result.data ?: return call.reject("未返回文件")
        val uri = intent.data ?: return call.reject("未返回文件")
        cancelled.set(false)
        run(call) {
            val video = library.video(call.getString("videoId") ?: error("未指定视频"))
            media.reassociate(video, uri, intent.flags)
            JSONObject().put("cancelled", false)
        }
    }
}
