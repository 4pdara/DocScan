package com.docscan.rebuild

import com.docscan.rebuild.imaging.OfflineOcr
import org.junit.Assert.assertEquals
import org.junit.Test

class OcrLanguagesTest {
    @Test fun hebrewChoicesUseHeOcrModel() {
        assertEquals("heocr_phist", OfflineOcr.engineLanguages("heb"))
        assertEquals("heocr_phist+eng", OfflineOcr.engineLanguages("heb+eng"))
        assertEquals("eng", OfflineOcr.engineLanguages("eng"))
    }
}
