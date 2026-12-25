package com.docscan.rebuild

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.docscan.rebuild.data.DocumentLock
import com.docscan.rebuild.data.ScanStore
import com.docscan.rebuild.data.Sheet
import com.docscan.rebuild.ui.ScanViewModel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** 1.4.4, on the screens themselves: turning the phone, an unsaved scan left behind, and a locked document. */
@RunWith(AndroidJUnit4::class)
class KeepsWorkFlowTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val store: ScanStore get() = (compose.activity.application as ScanApplication).store
    private val vm: ScanViewModel get() = ViewModelProvider(compose.activity)[ScanViewModel::class.java]

    private fun document(name: String): Sheet = runBlocking {
        val bitmap = Bitmap.createBitmap(600, 800, Bitmap.Config.ARGB_8888); bitmap.eraseColor(Color.WHITE)
        val file = File(context.cacheDir, "$name.jpg"); file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }; bitmap.recycle()
        store.captured(store.create("$name ${System.nanoTime()}").id, file).also { file.delete() }
    }
    private fun await(tag: String) = compose.waitUntil(30000) { compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
    private fun gone(tag: String) = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isEmpty()

    @Test fun aDrawingInProgressStaysWhenThePhoneIsTurned() {
        val page = document("turn"); compose.runOnUiThread { vm.bookId = page.notebookId; vm.pageId = page.id; vm.editorStart = "brush"; vm.route = "editor" }
        await("tool-page"); compose.onNodeWithTag("brush-canvas").performTouchInput { swipe(center, center + androidx.compose.ui.geometry.Offset(90f, 60f), 300) }
        compose.waitForIdle(); compose.activityRule.scenario.recreate(); await("tool-page")
        compose.onNodeWithTag("tool-done").performClick(); await("save-edit"); compose.onNodeWithTag("save-edit").performClick()
        compose.waitUntil(20000) { runBlocking { store.dao.page(page.id)!!.edit().ink.size == 1 } }
    }

    @Test fun leavingAnotherDocumentNeverOffersToRemoveAnUnsavedScan() {
        val scan = document("scan"); val other = document("other")
        // The arrow on the unsaved scan itself asks.
        compose.runOnUiThread { vm.draft = scan.notebookId; vm.bookId = scan.notebookId; vm.route = "document" }
        await("document-pages"); compose.onNodeWithContentDescription(compose.activity.getString(R.string.back)).performClick(); await("discard-scan")
        compose.onNodeWithText(compose.activity.getString(R.string.cancel)).performClick(); compose.waitUntil(10000) { gone("discard-scan") }
        // On another document Back just goes back.
        compose.runOnUiThread { vm.bookId = other.notebookId }; compose.waitForIdle()
        androidx.test.espresso.Espresso.pressBack(); compose.waitUntil(10000) { vm.route == "library" }
        assertTrue(gone("discard-scan")); runBlocking { assertNotNull(store.dao.page(scan.id)) }
    }

    @Test fun aLockedDocumentIsCoveredUntilItsCodeIsEntered() {
        val page = document("locked"); val lock = DocumentLock(context); val hadCode = lock.hasCode
        try {
            if (!hadCode) lock.setCode("4321"); lock.setLocked(page.notebookId, true); DocumentLock.closeAll()
            compose.runOnUiThread { vm.bookId = page.notebookId; vm.pageId = page.id; vm.ocrText = "private"; vm.route = "ocr" }
            await("locked-cover"); compose.runOnUiThread { vm.route = "document" }; await("locked-cover")
            compose.runOnUiThread { lock.opened(page.notebookId) }; compose.waitUntil(10000) { gone("locked-cover") }
        } finally { compose.runOnUiThread { vm.route = "library" }; lock.setLocked(page.notebookId, false); if (!hadCode) lock.removeCode() }
    }
}
