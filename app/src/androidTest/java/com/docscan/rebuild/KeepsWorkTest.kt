package com.docscan.rebuild

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.docscan.rebuild.data.RecipeCodec
import com.docscan.rebuild.data.ScanDatabase
import com.docscan.rebuild.data.ScanStore
import com.docscan.rebuild.data.UserMessage
import com.docscan.rebuild.export.DocumentOutput
import com.docscan.rebuild.export.OcrWord
import com.docscan.rebuild.export.TextPages
import com.docscan.rebuild.imaging.ImagePipeline
import com.docscan.rebuild.model.*
import com.docscan.rebuild.ui.ScanViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.zip.ZipFile

/** 1.4.4: work that was lost, or put in the wrong place, without a word. */
@RunWith(AndroidJUnit4::class)
class KeepsWorkTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun picture(name: String, format: Bitmap.CompressFormat, draw: Canvas.() -> Unit): File {
        val bitmap = Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888); Canvas(bitmap).draw()
        return File(context.cacheDir, "$name-${System.nanoTime()}").also { f -> f.outputStream().use { bitmap.compress(format, 100, it) }; bitmap.recycle() }
    }
    private fun library(test: suspend (ScanStore, File) -> Unit): Unit = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, ScanDatabase::class.java).build(); val store = ScanStore(context, db)
        val photo = picture("keeps", Bitmap.CompressFormat.JPEG) { drawColor(Color.WHITE) }
        try { test(store, photo) } finally { store.dao.allPages().distinctBy { it.source }.forEach { store.source(it).delete() }; photo.delete(); db.close() }
    }

    @Test fun correctedTextStaysWhenThePageIsMarkedAndGoesWhenItReadsDifferently() = library { store, photo ->
        val book = store.create("Text").id; val page = store.captured(book, photo)
        store.dao.recognized(page.id, "corrected by hand", page.recipe)
        suspend fun now() = store.dao.page(page.id)!!
        suspend fun kept() = now().let { it.ocrText == "corrected by hand" && it.ocrRecipe == it.recipe }
        store.save(now(), now().edit().copy(watermark = "draft", footer = "me", noteColor = MarkColor.BLUE, ink = listOf(InkStroke(listOf(Vertex(.1f, .1f)), .01f, 0)))); assertTrue(kept())
        store.numberPages(book, NumberFormat.SLASH, StampPlace.BOTTOM_CENTER, MarkColor.RED); assertTrue(kept())
        store.captured(book, photo); assertEquals("1 / 2", now().edit().numberText); assertTrue(kept())
        store.save(now(), now().edit().copy(hides = listOf(HideMark(HideKind.BLACK, Vertex(.1f, .1f), Vertex(.4f, .2f))))); assertNull(now().ocrText)
    }

    @Test fun aRetakeNeverReplacesAPageOfAnotherDocument() = library { store, photo ->
        val old = store.captured(store.create("One").id, photo); val fresh = store.captured(store.create("Two").id, photo)
        try { store.replace(old, fresh); fail("Replaced a page of another document") } catch (e: IllegalArgumentException) { /* refused */ }
        assertNotNull(store.dao.page(old.id)); assertNotNull(store.dao.page(fresh.id)); assertTrue(store.source(old).isFile)
    }

    @Test fun aLotOfMarksAreAllStored() {
        val many = EditRecipe(ink = List(900) { InkStroke(listOf(Vertex(.5f, it / 1000f)), .01f, 0) }, erase = List(900) { EraseMark(EraseKind.RECT, listOf(Vertex(.1f, .1f), Vertex(.2f, .2f))) },
            shapes = List(900) { ShapeMark(ShapeKind.OVAL, Vertex(.1f, .1f), Vertex(.2f, .2f)) }, texts = List(900) { TextMark("$it", .5f, .5f, .02f) }, hides = listOf(HideMark(HideKind.BLACK, Vertex(-12.5f, 3f), Vertex(-11f, 4f))))
        assertTrue(many.valid()); val back = RecipeCodec.decode(RecipeCodec.encode(many))
        assertEquals(listOf(900, 900, 900, 900), listOf(back.ink.size, back.erase.size, back.shapes.size, back.texts.size)); assertEquals(many.hides, back.hides)
    }

    @Test fun aTextFileThatIsTooLongIsRefusedAsAWhole() = library { store, _ ->
        val book = store.create("Long").id
        try { store.textPages(book, "a".repeat(TextPages.MAX_CHARS + 1)); fail("Kept without its end") } catch (e: UserMessage) { assertEquals(R.string.text_too_long, e.text) }
        try { store.textPages(book, "\n".repeat(60 * TextPages.MAX_PAGES)); fail("Kept without its end") } catch (e: UserMessage) { assertEquals(R.string.text_too_long, e.text) }
        assertTrue(store.dao.snapshot(book).isEmpty())
    }

    @Test fun aTransparentPictureIsOnWhitePaper() {
        val png = picture("clear", Bitmap.CompressFormat.PNG) { drawColor(Color.TRANSPARENT); drawRect(100f, 100f, 200f, 200f, Paint().apply { color = Color.BLACK }) }
        try { val page = ImagePipeline.decode(png); assertEquals(Color.WHITE, page.getPixel(5, 5)); assertEquals(Color.BLACK, page.getPixel(150, 150)); assertFalse(page.hasAlpha()); page.recycle() } finally { png.delete() }
    }

    @Test fun hebrewWordAndExcelFilesRunFromTheRight() = library { store, _ ->
        val output = DocumentOutput(context, store); val word = output.word(listOf("שלום עולם"))
        try { val xml = ZipFile(word).use { z -> z.getInputStream(z.getEntry("word/document.xml")).readBytes().toString(Charsets.UTF_8) }
            assertTrue(xml.contains("<w:bidi/>")); assertFalse("\"right\" is the left side of a right-to-left paragraph", xml.contains("w:jc")) } finally { word.delete() }
        // A line of an invoice: two words and three numbers.
        val line = listOf("13.80" to 10, "6.90" to 200, "2" to 400, "תנובה" to 600, "חלב" to 680).map { (t, x) -> OcrWord(t, x, 100, x + 60, 130) }
        val excel = output.excel(listOf(line)) { "1" }
        try { val xml = ZipFile(excel).use { z -> z.entries().asSequence().first { it.name.contains("worksheets/") }.let { z.getInputStream(it).readBytes().toString(Charsets.UTF_8) } }
            assertTrue(xml, xml.contains("rightToLeft=\"1\"")) } finally { excel.delete() }
    }

    @Test fun whatTheAppIsInTheMiddleOfComesBackAndEndsTogether() = library { store, _ ->
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            val saved = SavedStateHandle(); val before = ScanViewModel(store, saved)
            before.route = "camera"; before.draft = "a"; before.idCard = true; before.retakeId = "b"; before.scanMode = "long"; before.ocrMode = true; before.pdfProtected = true; before.pdfPassword = "1234"
            val after = ScanViewModel(store, saved)
            assertEquals(listOf("camera", "a", true, "b", "long", true), listOf(after.route, after.draft, after.idCard, after.retakeId, after.scanMode, after.ocrMode))
            assertTrue("a password is never written down, but that there was one is", after.pdfProtected && after.pdfPassword == null)
            after.endCapture(); assertEquals(listOf(false, null, null, false), listOf(after.idCard, after.retakeId, after.scanMode, after.ocrMode)); assertEquals("a", after.draft)
        }
    }
}
