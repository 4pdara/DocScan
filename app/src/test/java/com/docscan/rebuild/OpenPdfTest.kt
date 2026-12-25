package com.docscan.rebuild

import com.docscan.rebuild.export.ProtectedPdf
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream

/** 1.4.4: ordinary PDFs are written page by page by the same writer as the password ones, without encryption. */
class OpenPdfTest {
    @Test fun aPdfWithoutAPasswordIsNotEncryptedAndItsTableOfObjectsIsRight() {
        val pictures = listOf(ByteArray(500) { it.toByte() }, ByteArray(700) { (it * 3).toByte() })
        val bytes = ByteArrayOutputStream().also { out -> ProtectedPdf.writeOpen(object : ProtectedPdf.Pages {
            override fun count() = pictures.size
            override fun page(index: Int) = ProtectedPdf.Page(pictures[index], 100, 140, 595.0, 842.0)
        }, out) }.toByteArray()
        val text = String(bytes, Charsets.ISO_8859_1)
        assertTrue(text.startsWith("%PDF-1.7")); assertFalse(text.contains("/Encrypt")); assertTrue(text.contains("/Count 2"))
        assertEquals("each page is white paper", 2, Regex("1 1 1 rg 0 0 595(\\.0+)? 842(\\.0+)? re f").findAll(text).count())
        pictures.forEach { assertTrue(text.contains(String(it, Charsets.ISO_8859_1))) }
        val table = text.substring(text.lastIndexOf("startxref") + 10).trim().lines()[0].toInt(); assertTrue(text.startsWith("xref", table))
        val offsets = Regex("(\\d{10}) 00000 n").findAll(text.substring(table)).map { it.groupValues[1].toInt() }.toList(); assertEquals(9, offsets.size)
        offsets.forEachIndexed { i, at -> assertTrue(text.startsWith("${i + 1} 0 obj", at)) }
    }
}
