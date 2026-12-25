package com.docscan.rebuild

import android.content.Context
import android.graphics.Bitmap
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.docscan.rebuild.data.LibraryBackup
import com.docscan.rebuild.data.ScanDatabase
import com.docscan.rebuild.data.ScanStore
import com.docscan.rebuild.data.Sheet
import com.docscan.rebuild.data.UserMessage
import com.docscan.rebuild.export.DocumentOutput
import com.docscan.rebuild.model.EditRecipe
import com.docscan.rebuild.model.InkStroke
import com.docscan.rebuild.model.Vertex
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream

/** 1.4.3: a page with a lot of drawing stopped the backup of the whole library, and left an empty file in its place. */
@RunWith(AndroidJUnit4::class)
class BackupTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun library(test: suspend (ScanStore, Sheet) -> Unit): Unit = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, ScanDatabase::class.java).build(); val store = ScanStore(context, db)
        val photo = File(context.cacheDir, "backup-test-${System.nanoTime()}.jpg")
        val bitmap = Bitmap.createBitmap(60, 80, Bitmap.Config.ARGB_8888)
        photo.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }; bitmap.recycle()
        try { test(store, store.captured(store.create("Notes").id, photo)) }
        finally { store.dao.allPages().distinctBy { it.source }.forEach { store.source(it).delete() }; photo.delete(); db.close() }
    }

    /** [strokes] brush strokes of about a second each. */
    private fun drawing(strokes: Int) = EditRecipe(ink = (0 until strokes).map { s -> InkStroke((0 until 90).map { Vertex(.1234f + it * .00567f, .1111f + (s % 100) * .00721f) }, .01f, 0) })

    @Test fun aPageFullOfDrawingIsBackedUpAndRestored() = library { store, page ->
        store.save(page, drawing(400)); val drawn = store.dao.page(page.id)!!
        assertTrue(drawn.recipe.length > 400_000)
        val zip = ByteArrayOutputStream(); LibraryBackup(store).export(zip)
        assertEquals(1, LibraryBackup(store).restore(ByteArrayInputStream(zip.toByteArray())))
        val copy = store.dao.allPages().single { it.id != page.id }
        assertEquals(drawn.recipe, copy.recipe); assertEquals(400, copy.edit().ink.size)
    }

    @Test fun aBackupThatCannotBeMadeDoesNotTouchTheChosenFile() = library { store, page ->
        // An original that is gone: found before anything is written.
        store.source(page).delete()
        val older = File(context.cacheDir, "older-${System.nanoTime()}.zip").apply { writeText("an older, good backup") }
        try {
            try { LibraryBackup(store).export { older.outputStream() }; fail("Backed up without the original") }
            catch (e: UserMessage) { assertEquals(R.string.backup_not_made, e.text) }
            assertEquals("an older, good backup", older.readText())
        } finally { older.delete() }
    }

    @Test fun aBackupCutOffWhileWritingSaysThatTheFileIsNotComplete() = library { store, _ ->
        val full = object : OutputStream() {
            override fun write(b: Int) = throw IOException("No space left")
            override fun write(b: ByteArray, off: Int, len: Int) = throw IOException("No space left")
        }
        try { LibraryBackup(store).export { full }; fail("A full disk was reported as a saved backup") }
        catch (e: UserMessage) { assertEquals(R.string.backup_incomplete, e.text) }
    }

    @Test fun sharedCopiesGoAfterADayAndNothingElseDoes() {
        val folder = File(context.cacheDir, "exports").apply { mkdirs() }; val now = System.currentTimeMillis(); val day = 24 * 60 * 60 * 1000L
        fun file(name: String, age: Long) = File(folder, name).apply { writeText("x"); setLastModified(now - age) }
        val old = file("123e4567-e89b-12d3-a456-426614174000.pdf", day + 60_000)
        val today = file("123e4567-e89b-12d3-a456-426614174001.jpg", day - 60_000)
        // The ID photo tool keeps its photo here, and a photo taken in the tool has no other copy.
        val photo = file("idphoto-source-test.jpg", 30 * day)
        try {
            DocumentOutput.removeOldCopies(context, now)
            assertFalse(old.exists()); assertTrue(today.exists()); assertTrue(photo.exists())
        } finally { listOf(old, today, photo).forEach { it.delete() } }
    }
}
