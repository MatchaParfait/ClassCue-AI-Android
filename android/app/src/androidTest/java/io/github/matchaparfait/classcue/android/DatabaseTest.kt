package io.github.matchaparfait.classcue.android

import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class DatabaseTest {
    @Test fun transactionRollbackAndIndependentStorage() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, LibraryDatabase::class.java).build()
        val dao = db.dao()
        val id = UUID.randomUUID().toString()
        try {
            try {
                db.runInTransaction {
                    dao.addFolder(FolderRow(id, "Synthetic", null))
                    throw IllegalStateException("Injected failure")
                }
            } catch (_: IllegalStateException) { }
            assertNull(dao.folder(id))
            dao.addFolder(FolderRow(id, "Synthetic", null))
            assertEquals("Synthetic", dao.folder(id)?.name)
        } finally { db.close() }
    }
    @Test fun parserFixturesAvailableWithoutWindows() {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        for (name in listOf("basic-v1.studyshare", "boundary-v1.studyshare")) {
            val p = ShareValidator.parse(assets.open(name).use { it.readBytes() })
            assertEquals(1, p["version"].asInt)
        }
    }
}
