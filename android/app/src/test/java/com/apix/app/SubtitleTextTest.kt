package com.apix.app

import com.apix.app.player.subtitles.SubtitleLanguages
import com.apix.app.player.subtitles.SubtitleText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset

class SubtitleTextTest {
    private val srt = "1\n00:00:01,000 --> 00:00:03,000\nمرحباً بكم في العرض الأول\n\n2\n00:00:04,000 --> 00:00:06,000\nهذه ترجمة عربية صحيحة تماماً\n"

    @Test fun utf8ArabicStaysAsIs() {
        val r = SubtitleText.decode(srt.toByteArray(Charsets.UTF_8))
        assertEquals(srt, r.text); assertEquals(SubtitleText.Health.OK, r.health)
    }

    @Test fun windows1256ArabicIsConverted() {
        val r = SubtitleText.decode(srt.toByteArray(Charset.forName("windows-1256")))
        assertEquals(srt, r.text)
    }

    @Test fun windows1256WithLanguageHint() {
        assertEquals(srt, SubtitleText.decode(srt.toByteArray(Charset.forName("windows-1256")), "ar").text)
    }

    @Test fun utf16WithBomIsConverted() {
        val bytes = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + srt.toByteArray(Charsets.UTF_16LE)
        assertEquals(srt, SubtitleText.decode(bytes).text)
    }

    @Test fun utf8BomIsRemoved() {
        val bytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + srt.toByteArray(Charsets.UTF_8)
        assertEquals(srt, SubtitleText.decode(bytes).text)
    }

    @Test fun doubleEncodedArabicIsRepaired() {
        // How editors mangle it: each UTF-8 byte read as Windows-1252, bytes that code page
        // leaves undefined (0x81, 0x8D, 0x8F, 0x90, 0x9D) kept as the same Latin-1 character.
        val cp = Charset.forName("windows-1252")
        val mangled = srt.toByteArray(Charsets.UTF_8).joinToString("") { b ->
            val c = String(byteArrayOf(b), cp)
            if (c == "\uFFFD") (b.toInt() and 0xFF).toChar().toString() else c
        }
        assertEquals(srt, SubtitleText.decode(mangled.toByteArray(Charsets.UTF_8)).text)
    }

    @Test fun frenchAndSwedishLegacyFilesAreNotReadAsArabic() {
        val fr = "1\n00:00:01,000 --> 00:00:02,000\nÇa été très difficile, à bientôt\n"
        assertEquals(fr, SubtitleText.decode(fr.toByteArray(Charset.forName("windows-1252")), "fr").text)
        val sv = "1\n00:00:01,000 --> 00:00:02,000\nHär är en översättning på svenska, så klart\n"
        assertEquals(sv, SubtitleText.decode(sv.toByteArray(Charset.forName("windows-1252")), "sv").text)
        assertEquals(sv, SubtitleText.decode(sv.toByteArray(Charset.forName("windows-1252"))).text)
    }

    @Test fun fileBrokenAtSourceIsReported() {
        val broken = "1\n00:00:01,000 --> 00:00:03,000\n\uFFFD\uFFFD\uFFFD \uFFFD\uFFFD\uFFFD\uFFFD \uFFFD\uFFFD\uFFFD\uFFFD\uFFFD\uFFFD\uFFFD\n"
        val r = SubtitleText.decode(broken.toByteArray(Charsets.UTF_8))
        assertEquals(SubtitleText.Health.BROKEN, r.health)
        assertFalse(SubtitleText.isBroken(srt))
    }

    @Test fun languagesKeepTheirRealNames() {
        assertEquals("عربي", SubtitleLanguages.displayName("ar", "Arabic"))
        assertEquals("انكليزي", SubtitleLanguages.displayName("eng", null))
        assertTrue(SubtitleLanguages.displayName("fr", null).contains("فرنس"))
        assertTrue(SubtitleLanguages.displayName("swe", null).contains("سويد"))
        assertTrue(SubtitleLanguages.displayName("fre", null).contains("فرنس"))
        assertTrue(SubtitleLanguages.displayName(null, "Swedish").contains("سويد"))
        assertEquals("sv", SubtitleLanguages.code("und", "Swedish SDH"))
        assertEquals("Klingon Deluxe", SubtitleLanguages.displayName("zzz", "Klingon Deluxe"))
    }
}
