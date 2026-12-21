package com.apix.app.player.subtitles

import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Locale

/**
 * Turns subtitle bytes of any common encoding into clean UTF-8 text.
 *
 * Media3 reads every sidecar subtitle as UTF-8. Arabic files saved as Windows-1256 (and
 * European files saved as Windows-1252) then show up as rows of "�" diamonds. Files that
 * were already double-encoded on the server ("Ø§Ù„…") are repaired, and files whose Arabic
 * text was destroyed upstream (only "�" left) are reported as [Health.BROKEN] so the
 * player can skip them and pick another Arabic version instead.
 */
object SubtitleText {
    enum class Health { OK, BROKEN }

    data class Result(val text: String, val health: Health)

    private const val REPLACEMENT = '\uFFFD'

    /** Legacy single-byte code page for a language code, or null when unknown. */
    private fun codePageFor(language: String?): String? {
        val code = language.orEmpty().trim().lowercase(Locale.ROOT).substringBefore('-').substringBefore('_')
        return when (code) {
            "ar", "ara", "arb", "fa", "fas", "per", "ur", "urd" -> "windows-1256"
            "ru", "rus", "uk", "ukr", "bg", "bul", "sr", "srp", "mk", "mkd", "mac", "be", "bel" -> "windows-1251"
            "tr", "tur", "az", "aze" -> "windows-1254"
            "el", "ell", "gre" -> "windows-1253"
            "he", "heb", "iw" -> "windows-1255"
            "pl", "pol", "cs", "ces", "cze", "sk", "slk", "slo", "hu", "hun", "ro", "ron", "rum", "hr", "hrv", "sl", "slv" -> "windows-1250"
            "th", "tha" -> "x-windows-874"
            "en", "eng", "fr", "fra", "fre", "de", "deu", "ger", "es", "spa", "it", "ita", "pt", "por",
            "nl", "nld", "dut", "sv", "swe", "da", "dan", "no", "nor", "nb", "nob", "fi", "fin", "is", "isl", "ice" -> "windows-1252"
            else -> null
        }
    }

    private fun strictUtf8(b: ByteArray, offset: Int = 0): String? = runCatching {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(b, offset, b.size - offset)).toString()
    }.getOrNull()

    private fun charset(name: String): Charset? = runCatching { Charset.forName(name) }.getOrNull()

    private fun isArabicLetter(c: Char) = c in '\u0600'..'\u06FF' || c in '\u0750'..'\u077F' || c in '\uFB50'..'\uFDFF' || c in '\uFE70'..'\uFEFF'

    private fun letters(text: String) = text.count { it.isLetter() }

    /** Windows-1256 or Windows-1252 for an unlabelled legacy file, by which reads as real words. */
    private fun guessLegacy(b: ByteArray): String {
        val arabic = charset("windows-1256")?.let { String(b, it) }
        val latin = charset("windows-1252")?.let { String(b, it) }
        if (arabic == null) return latin ?: String(b, Charsets.ISO_8859_1)
        if (latin == null) return arabic
        val arabicLetters = arabic.count(::isArabicLetter)
        val highBytes = b.count { (it.toInt() and 0xFF) >= 0x80 }
        // Swedish "Här" read as Windows-1256 gives "Hنr": an Arabic letter wedged between
        // Latin letters means the file is really Latin.
        fun isAsciiLetter(c: Char) = c in 'a'..'z' || c in 'A'..'Z'
        val wedged = arabic.indices.count { i ->
            isArabicLetter(arabic[i]) &&
                ((i > 0 && isAsciiLetter(arabic[i - 1])) || (i + 1 < arabic.length && isAsciiLetter(arabic[i + 1])))
        }
        if (arabicLetters > 0 && wedged * 2 > arabicLetters) return latin
        return if (highBytes > 0 && arabicLetters >= highBytes * 0.6) arabic else latin
    }

    /** "Ø§Ù„Ø¹Ø±Ø¨ÙŠØ©" (UTF-8 read as Windows-1252 and saved again) back to Arabic. */
    private fun repairDoubleEncoded(text: String): String? {
        val markers = text.count { it == 'Ø' || it == 'Ù' || it == 'Ú' || it == 'Û' }
        if (markers < 6 || text.count(::isArabicLetter) > markers) return null
        val cp1252 = charset("windows-1252") ?: return null
        val encoder = cp1252.newEncoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        // Characters outside Windows-1252 (rare) go through Latin-1 so the bytes survive.
        val out = java.io.ByteArrayOutputStream(text.length)
        for (ch in text) {
            val bytes = runCatching { encoder.reset(); encoder.encode(CharBuffer.wrap(charArrayOf(ch))) }.getOrNull()
            if (bytes != null) { val arr = ByteArray(bytes.remaining()); bytes.get(arr); out.write(arr) }
            else if (ch.code < 256) out.write(ch.code) else return null
        }
        val repaired = strictUtf8(out.toByteArray()) ?: return null
        return repaired.takeIf { it.count(::isArabicLetter) > markers / 2 }
    }

    /** True when the readable text is mostly "�" — the file was already broken at its source. */
    fun isBroken(text: String): Boolean {
        val bad = text.count { it == REPLACEMENT }
        if (bad == 0) return false
        val good = letters(text)
        return bad >= 8 && bad * 4 >= good
    }

    fun decode(bytes: ByteArray, language: String? = null): Result {
        val text = decodeText(bytes, language)
        val cleaned = text.trimStart('\uFEFF').replace("\r\n", "\n").replace('\r', '\n')
        return Result(cleaned, if (isBroken(cleaned)) Health.BROKEN else Health.OK)
    }

    private fun decodeText(b: ByteArray, language: String?): String {
        if (b.size >= 3 && b[0] == 0xEF.toByte() && b[1] == 0xBB.toByte() && b[2] == 0xBF.toByte()) {
            val t = strictUtf8(b, 3) ?: String(b, 3, b.size - 3, Charsets.UTF_8)
            return repairDoubleEncoded(t) ?: t
        }
        if (b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte()) return String(b, 2, b.size - 2, Charsets.UTF_16LE)
        if (b.size >= 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte()) return String(b, 2, b.size - 2, Charsets.UTF_16BE)
        // UTF-16 without a BOM: every other byte of the ASCII timing lines is zero.
        if (b.size >= 64) {
            val sample = minOf(b.size, 400)
            val zeroEven = (0 until sample step 2).count { b[it] == 0.toByte() }
            val zeroOdd = (1 until sample step 2).count { b[it] == 0.toByte() }
            if (zeroOdd > sample / 4 && zeroEven < sample / 40) return String(b, Charsets.UTF_16LE)
            if (zeroEven > sample / 4 && zeroOdd < sample / 40) return String(b, Charsets.UTF_16BE)
        }
        strictUtf8(b)?.let { return repairDoubleEncoded(it) ?: it }
        // Mostly UTF-8 with a few damaged bytes: keep UTF-8 rather than garbling the whole file.
        val lenient = String(b, Charsets.UTF_8)
        val bad = lenient.count { it == REPLACEMENT }
        // Only when the file really holds UTF-8 (some valid multi-byte letters); a legacy
        // French/Swedish file has a few high bytes and no valid UTF-8 sequences at all.
        val utf8Chars = lenient.count { it.code >= 0x80 && it != REPLACEMENT && it != '\uFEFF' }
        if (utf8Chars > bad && bad * 50 < letters(lenient)) return lenient
        codePageFor(language)?.let { cp -> charset(cp)?.let { return String(b, it) } }
        return guessLegacy(b)
    }
}
