package com.docscan.rebuild.model

/**
 * The details of a business card in its recognised text (1.3.4): phone numbers (mobile first), e-mail, web site,
 * and the name, title and company from the remaining lines. Rules only, no network.
 */
object BusinessCard {
    data class Contact(val name: String?, val company: String?, val title: String?, val phones: List<String>, val emails: List<String>, val website: String?, val address: String?) {
        val empty get() = name == null && company == null && phones.isEmpty() && emails.isEmpty() && website == null
    }

    private val email = Regex("[A-Za-z0-9._%+\\-]+ ?@ ?[A-Za-z0-9\\-]+(?:\\.[A-Za-z0-9\\-]+)*\\.[A-Za-z]{2,}")
    private val phone = Regex("(?<![\\d+])(?:\\+ ?\\d{1,3}[ \\-.]?)?\\(?\\d{1,4}\\)?(?:[ \\-.]?\\d{2,4}){2,4}(?!\\d)")
    private val web = Regex("(?i)\\b(?:https?://)?(?:www\\.)[A-Za-z0-9\\-]+(?:\\.[A-Za-z0-9\\-]+)+(?:/\\S*)?|\\bhttps?://\\S+")
    private val titles = listOf("מנכ\"ל", "מנכ״ל", "מנהל", "מנהלת", "יועץ", "יועצת", "עו\"ד", "עו״ד", "רו\"ח", "רו״ח", "ד\"ר", "ד״ר", "מהנדס", "מהנדסת", "סמנכ\"ל", "סמנכ״ל", "בעלים",
        "CEO", "CTO", "CFO", "COO", "Manager", "Director", "Engineer", "Consultant", "Founder", "Owner", "President", "Partner", "Designer", "Developer", "Sales", "Attorney", "Lawyer")
    private val companyHints = listOf("בע\"מ", "בע״מ", "חברת", "קבוצת", "סטודיו", "משרד", "Ltd", "LTD", "Inc", "INC", "LLC", "GmbH", "Group", "Studio", "Company", "Co.")
    private val addressHints = listOf("רחוב", "רח'", "שד'", "שדרות", "ת.ד", "מיקוד", "Street", "St.", "Ave", "Road", "Rd.", "Suite", "P.O.")

    /** Before a name these are part of it; alone or before a field of work they are the title. */
    private val honorific = Regex("^(?:עו[\"״]ד|ד[\"״]ר|רו[\"״]ח|פרופ['׳]?|אינג['׳]?|Dr\\.?|Prof\\.?|Adv\\.?)\\s+", RegexOption.IGNORE_CASE)
    private fun titled(line: String) = titles.any { t -> if (t.first() in 'A'..'Z') Regex("\\b$t\\b", RegexOption.IGNORE_CASE).containsMatchIn(line) else line.contains(t) }
    private fun phones(line: String): List<String> {
        // Israeli numbers first, so two of them on one line are not read as one long number.
        val local = SensitiveText.israeliPhone.findAll(line).map { it.value.trim() }.toList()
        return local + phone.findAll(SensitiveText.israeliPhone.replace(line, " | ")).map { it.value.trim() }.filter { it.count(Char::isDigit) in 9..15 }
    }

    fun parse(text: String): Contact {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val emails = lines.flatMap { email.findAll(it).map { m -> m.value.replace(" ", "") } }.distinct()
        val website = lines.firstNotNullOfOrNull { l -> web.find(l)?.value?.takeIf { !it.contains('@') } }
        val phones = lines.flatMap { l -> phones(email.replace(l, " ")) }.distinct().sortedBy { p -> val d = p.filter(Char::isDigit); if (d.startsWith("05") || d.startsWith("9725")) 0 else 1 }
        // Lines left once contacts are taken out: the name, the title and the company.
        val rest = lines.filter { l -> email.find(l) == null && web.find(l) == null && phones(l).isEmpty() }
            .map { it.trim(' ', '|', '•', '-', ',') }.filter { l -> l.count { it.isLetter() } >= 2 }
        val address = rest.firstOrNull { l -> addressHints.any { l.contains(it) } || Regex("\\d{1,4}\\s*,?\\s*\\p{L}{2,}").containsMatchIn(l) && l.any(Char::isDigit) && l.count(Char::isLetter) > 4 }
        fun nameLike(l: String) = l != address && l.split(Regex("\\s+")).size in 2..4 && l.none(Char::isDigit) && companyHints.none { l.contains(it) }
        // "ד"ר דנה לוי" is the name, unless a name without an honorific came before it ("דנה לוי", then "עו"ד דיני משפחה").
        val honoured = rest.firstOrNull { l -> nameLike(l) && !titled(l) || honorific.containsMatchIn(l) && honorific.replace(l, "").let { nameLike(it) && !titled(it) } }?.takeIf { honorific.containsMatchIn(it) }
        val title = rest.firstOrNull { l -> l != address && l != honoured && titled(l) }
        val company = rest.firstOrNull { l -> l != address && l != title && companyHints.any { l.contains(it) } }
        val name = honoured ?: rest.firstOrNull { l -> l != address && l != title && l != company && l.split(Regex("\\s+")).size in 2..4 && l.none(Char::isDigit) }
        return Contact(name, company ?: rest.firstOrNull { it != name && it != title && it != address && it.none(Char::isDigit) }, title, phones, emails, website, address)
    }
}

/**
 * The main details of a receipt in its recognised text (1.3.4): the shop (its first line of words), the date, and the
 * total (the amount on a "total" line, else the largest amount on the receipt).
 */
object Receipt {
    data class Summary(val shop: String?, val date: String?, val total: String?, val amounts: List<String>)

    private val amount = Regex("(?<![\\d.,])(?:₪\\s?)?(\\d{1,3}(?:,\\d{3})+|\\d+)[.,](\\d{2})(?!\\d|\\s?%)(?:\\s?₪)?")
    private val date = Regex("(?<!\\d)(\\d{1,2})[./\\-](\\d{1,2})[./\\-](\\d{2}|\\d{4})(?!\\d)")
    private val totalWords = listOf("סה\"כ לתשלום", "סה״כ לתשלום", "לתשלום", "סה\"כ", "סה״כ", "סך הכל", "סך הכול", "TOTAL", "Total", "total", "AMOUNT DUE", "Amount due", "Grand total", "GRAND TOTAL")

    private val vat = Regex("(?:מע[\"״']?מ|\\bVAT\\b)", RegexOption.IGNORE_CASE)
    /** The amounts on a line; a date ("25.12.2026") and a percentage are not amounts. */
    private fun amounts(line: String) = amount.findAll(date.replace(line, " ")).toList()
    /** The amount of a "total" line, or null when it only gives the VAT or the sum before it. */
    private fun totalOf(line: String): String? {
        val tax = vat.find(line) ?: return amounts(line).lastOrNull()?.let(::value)
        val before = line.substring(0, tax.range.first).trimEnd()
        return when {
            before.endsWith("כולל") || before.endsWith("incl.", true) || before.endsWith("including", true) -> amounts(line).lastOrNull()?.let(::value)
            before.endsWith("לפני") || before.endsWith("ללא") || before.endsWith("excl.", true) || before.endsWith("before", true) -> null
            else -> amounts(before).lastOrNull()?.let(::value)
        }
    }

    private fun value(m: MatchResult) = m.groupValues[1].replace(",", "") + "." + m.groupValues[2]

    fun parse(text: String): Summary {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val shop = lines.firstOrNull { l -> l.count { it.isLetter() } >= 3 && date.find(l) == null }
        val day = lines.firstNotNullOfOrNull { l -> date.find(l)?.let { m ->
            val d = m.groupValues[1].toInt(); val mo = m.groupValues[2].toInt()
            if (d in 1..31 && mo in 1..12) m.value else null } }
        val amounts = lines.flatMap { l -> amounts(l).map(::value) }
        // The last "total" line wins (subtotals come first); "לתשלום" lines before plain "סה"כ".
        val total = totalWords.firstNotNullOfOrNull { word -> lines.filter { it.contains(word) }.mapNotNull(::totalOf).lastOrNull() }
            ?: amounts.maxByOrNull { it.toDoubleOrNull() ?: 0.0 }
        return Summary(shop, day, total, amounts)
    }
}
