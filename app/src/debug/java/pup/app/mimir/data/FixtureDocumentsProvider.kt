package pup.app.mimir.data

import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract.Document
import android.provider.DocumentsContract.Root
import android.provider.DocumentsProvider
import java.io.File

/** Debug-only provider exercises actual SAF operations against disposable fixtures. */
class FixtureDocumentsProvider : DocumentsProvider() {
    private val root get() = File(requireNotNull(context).cacheDir, "saf-fixtures").apply { mkdirs() }
    override fun onCreate() = true
    private fun file(id: String): File {
        require(id == "root" || id.startsWith("root/")) { "Unexpected fixture ID: $id" }
        val relative = id.removePrefix("root").removePrefix("/")
        require(relative.split('/').none { it == ".." || it == "." })
        return File(root, relative)
    }
    private fun id(file: File) = if (file == root) "root" else "root/${file.relativeTo(root).invariantSeparatorsPath}"
    private val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED, Document.COLUMN_FLAGS)
    private fun add(cursor: MatrixCursor, file: File) {
        val values = mapOf<String, Any>(Document.COLUMN_DOCUMENT_ID to id(file), Document.COLUMN_DISPLAY_NAME to file.name,
            Document.COLUMN_MIME_TYPE to if (file.isDirectory) Document.MIME_TYPE_DIR else "application/octet-stream",
            Document.COLUMN_SIZE to file.length(), Document.COLUMN_LAST_MODIFIED to file.lastModified(),
            Document.COLUMN_FLAGS to ((if (file.isDirectory) Document.FLAG_DIR_SUPPORTS_CREATE else Document.FLAG_SUPPORTS_WRITE) or Document.FLAG_SUPPORTS_DELETE or Document.FLAG_SUPPORTS_RENAME))
        val row = cursor.newRow(); cursor.columnNames.forEach { row.add(values[it]) }
    }
    override fun queryRoots(projection: Array<out String>?): Cursor = MatrixCursor(projection ?: arrayOf(Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID, Root.COLUMN_TITLE, Root.COLUMN_FLAGS)).apply {
        val row = newRow(); columnNames.forEach { row.add(when (it) { Root.COLUMN_ROOT_ID, Root.COLUMN_DOCUMENT_ID -> "root"; Root.COLUMN_TITLE -> "Mimir test fixtures"; Root.COLUMN_FLAGS -> Root.FLAG_SUPPORTS_CREATE; else -> null }) }
    }
    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor = MatrixCursor(projection ?: columns).also { if (file(documentId).exists()) add(it, file(documentId)) }
    override fun queryChildDocuments(parentDocumentId: String, projection: Array<out String>?, sortOrder: String?): Cursor = MatrixCursor(projection ?: columns).also { cursor -> file(parentDocumentId).listFiles().orEmpty().forEach { add(cursor, it) } }
    override fun isChildDocument(parentDocumentId: String, documentId: String): Boolean = file(documentId).path.startsWith(file(parentDocumentId).path + "/")
    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor = ParcelFileDescriptor.open(file(documentId), ParcelFileDescriptor.parseMode(mode))
    override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String {
        require(File(displayName).name == displayName)
        val created = File(file(parentDocumentId), displayName)
        require(!created.exists())
        require(if (mimeType == Document.MIME_TYPE_DIR) created.mkdir() else created.createNewFile())
        return id(created)
    }
    override fun deleteDocument(documentId: String) { require(documentId != "root"); require(file(documentId).deleteRecursively()) }
    override fun renameDocument(documentId: String, displayName: String): String { val old = file(documentId); val target = File(old.parentFile, displayName); require(old.renameTo(target)); return id(target) }
}
