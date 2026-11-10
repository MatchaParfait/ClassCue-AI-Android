package io.github.matchaparfait.classcue.android

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import java.io.InputStream
import java.io.OutputStream

class LinkTree(private val context: Context, val root: Uri) {
    data class Document(val uri: Uri, val name: String, val directory: Boolean, val size: Long)
    private val resolver = context.contentResolver
    private fun rootDocument(): Uri = DocumentsContract.buildDocumentUriUsingTree(root, DocumentsContract.getTreeDocumentId(root))
    fun list(parent: Uri = rootDocument()): List<Document> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(root, DocumentsContract.getDocumentId(parent))
        return resolver.query(children, arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE
        ), null, null, null)?.use { c ->
            buildList {
                while (c.moveToNext()) add(Document(
                    DocumentsContract.buildDocumentUriUsingTree(root, c.getString(0)), c.getString(1),
                    c.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR, if (c.isNull(3)) -1 else c.getLong(3)
                ))
            }
        } ?: error("无法访问接收目录，请重新授权")
    }
    fun find(path: String, create: Boolean = false, directory: Boolean = false): Uri? {
        require(path.isNotEmpty() && path.length < 500) { "文件标识无效" }
        val parts = path.split("/")
        require(parts.all { it.matches(Regex("[a-zA-Z0-9._-]+")) && it !in setOf(".", "..") }) { "非法传输文件标识" }
        var current = rootDocument()
        parts.forEachIndexed { index, name ->
            val isDirectory = index < parts.lastIndex || directory
            val matches = list(current).filter { it.name == name }
            require(matches.size <= 1) { "接收目录中存在重复文件，请更换目录" }
            val existing = matches.singleOrNull()
            if (existing != null) {
                require(existing.directory == isDirectory) { "传输目录存在冲突" }
                current = existing.uri
            } else {
                if (!create) return null
                current = DocumentsContract.createDocument(resolver, current,
                    if (isDirectory) DocumentsContract.Document.MIME_TYPE_DIR else "application/octet-stream", name)
                    ?: error("无法创建传输文件")
            }
        }
        return current
    }
    fun listPath(path: String): List<Document> = find(path, directory = true)?.let { list(it) } ?: emptyList()
    fun read(path: String, max: Int = LinkProtocol.CONTROL_LIMIT): ByteArray? {
        val uri = find(path) ?: return null
        return resolver.openInputStream(uri)?.use {
            val bytes = it.readNBytes(max + 1)
            require(bytes.size <= max) { "传输文件超过限制" }
            bytes
        } ?: error("无法读取传输文件")
    }
    fun write(path: String, bytes: ByteArray) {
        val uri = find(path, true)!!
        resolver.openOutputStream(uri, "wt")?.use { it.write(bytes); it.flush() } ?: error("无法写入传输目录")
    }
    fun input(path: String): InputStream? = find(path)?.let { resolver.openInputStream(it) }
    fun output(path: String): OutputStream = resolver.openOutputStream(find(path, true)!!, "wt") ?: error("无法写入传输文件")
    fun delete(path: String) { find(path)?.let { DocumentsContract.deleteDocument(resolver, it) } }
}
