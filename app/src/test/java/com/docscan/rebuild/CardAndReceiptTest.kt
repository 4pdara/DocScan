package com.docscan.rebuild

import com.docscan.rebuild.model.BusinessCard
import com.docscan.rebuild.model.Receipt
import org.junit.Assert.*
import org.junit.Test

class CardAndReceiptTest {
    @Test fun aHebrewBusinessCard() {
        val card = BusinessCard.parse("""
            דנה לוי
            מנהלת שיווק
            אור טכנולוגיות בע"מ
            טל: 03-6123456
            נייד: 052-1234567
            dana@or-tech.co.il
            www.or-tech.co.il
            רחוב הרצל 12, תל אביב
        """.trimIndent())
        assertEquals("דנה לוי", card.name)
        assertEquals("מנהלת שיווק", card.title)
        assertEquals("אור טכנולוגיות בע\"מ", card.company)
        assertEquals(listOf("052-1234567", "03-6123456"), card.phones)
        assertEquals(listOf("dana@or-tech.co.il"), card.emails)
        assertEquals("www.or-tech.co.il", card.website)
        assertEquals("רחוב הרצל 12, תל אביב", card.address)
    }

    @Test fun anEnglishBusinessCard() {
        val card = BusinessCard.parse("John Smith\nSenior Engineer\nAcme Group Ltd\n+44 20 7946 0958\njohn.smith@acme.com\nhttps://acme.com")
        assertEquals("John Smith", card.name); assertEquals("Senior Engineer", card.title); assertEquals("Acme Group Ltd", card.company)
        assertEquals(listOf("+44 20 7946 0958"), card.phones); assertEquals("https://acme.com", card.website)
        assertTrue(BusinessCard.parse("").empty)
    }

    @Test fun namesWithAnHonorificAndLettersThatLookLikeATitle() {
        assertEquals("עו\"ד ישראל כהן", BusinessCard.parse("עו\"ד ישראל כהן\nדיני משפחה וירושה בישראל ובחוץ לארץ\n03-6123456").name)
        assertEquals("ד\"ר דנה לוי", BusinessCard.parse("ד\"ר דנה לוי\nרופאת ילדים\n052-1234567").name)
        val lawyer = BusinessCard.parse("ישראל כהן\nעו\"ד דיני משפחה\n03-6123456"); assertEquals("ישראל כהן", lawyer.name); assertEquals("עו\"ד דיני משפחה", lawyer.title)
        val victor = BusinessCard.parse("Victor Cohen\nCTO\nvictor@example.com"); assertEquals("Victor Cohen", victor.name); assertEquals("CTO", victor.title)
        assertEquals(listOf("054-1234567", "03-6123456"), BusinessCard.parse("03-6123456 054-1234567").phones)
    }

    @Test fun aReceiptsVatAndDateAreNotItsTotal() {
        assertEquals("118.00", Receipt.parse("חנות\nסה\"כ 118.00\nסה\"כ מע\"מ 18.00").total)
        assertEquals("118.00", Receipt.parse("חנות\nסה\"כ 118.00 מע\"מ 18.00").total)
        assertEquals("118.00", Receipt.parse("חנות\nסה\"כ לפני מע\"מ 100.00\nמע\"מ 18.00% 18.00\nסה\"כ כולל מע\"מ 118.00").total)
        assertEquals("12.50", Receipt.parse("חנות\n25.12.2026\nקפה 12.50").total)
    }

    @Test fun aReceiptsTotalDateAndShop() {
        val receipt = Receipt.parse("""
            סופר השכונה
            רח' הגפן 4, חיפה
            16/11/2026 18:42
            חלב 3% 1 6.90
            לחם אחיד 2 13.80
            גבינה 250 גרם 1,024.50
            סה"כ ביניים 1,045.20
            הנחה 5.00
            סה"כ לתשלום 1,040.20
            מזומן 1,050.00
            עודף 9.80
        """.trimIndent())
        assertEquals("סופר השכונה", receipt.shop)
        assertEquals("16/11/2026", receipt.date)
        assertEquals("1040.20", receipt.total)
        assertTrue(receipt.amounts.containsAll(listOf("6.90", "13.80", "1024.50")))
        // Without a total line, the largest amount.
        assertEquals("42.00", Receipt.parse("Cafe\n2 coffee 24.00\ncake 42.00\n").total)
        assertEquals("19.90", Receipt.parse("SHOP\nItem 9.90\nTOTAL 19.90\nCASH 20.00").total)
        assertNull(Receipt.parse("no numbers here").total)
    }
}
