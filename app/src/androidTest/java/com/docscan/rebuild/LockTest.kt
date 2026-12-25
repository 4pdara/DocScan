package com.docscan.rebuild

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.docscan.rebuild.data.DocumentFolders
import com.docscan.rebuild.data.DocumentLock
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** 1.4.4: a document made from pages of a locked one asked for no code. */
@RunWith(AndroidJUnit4::class)
class LockTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun aDocumentMadeFromALockedOneIsLockedToo() {
        val folders = DocumentFolders(context); val lock = DocumentLock(context); val stamp = System.nanoTime()
        val secret = "secret-$stamp"; val filed = "filed-$stamp"; val plain = "plain-$stamp"
        val copies = listOf("of-secret-$stamp", "of-filed-$stamp", "of-plain-$stamp")
        val safe = folders.create("Safe $stamp", null); val hadCode = lock.hasCode
        try {
            if (!hadCode) lock.setCode("4321")
            folders.move(listOf(filed), safe.id); lock.setFolderLocked(safe.id, true); lock.setLocked(secret, true)
            lock.keepLocked(listOf(plain, secret), copies[0]); lock.keepLocked(listOf(filed, plain), copies[1]); lock.keepLocked(listOf(plain), copies[2])
            // Open for whoever just made it, and shut again when the app is left.
            assertTrue(copies.all { lock.isOpen(it) })
            DocumentLock.closeAll()
            assertFalse(lock.isOpen(copies[0])); assertFalse(lock.isOpen(copies[1])); assertTrue(lock.isOpen(copies[2]))
        } finally {
            (copies + secret).forEach { lock.setLocked(it, false) }; lock.setFolderLocked(safe.id, false)
            folders.move(listOf(filed), null); folders.delete(safe.id); if (!hadCode) lock.removeCode()
        }
    }
}
