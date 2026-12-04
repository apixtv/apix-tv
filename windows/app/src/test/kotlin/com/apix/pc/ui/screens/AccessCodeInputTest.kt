package com.apix.pc.ui.screens

import kotlin.test.Test
import kotlin.test.assertEquals

class AccessCodeInputTest {
    @Test fun pastedAlphanumericCodeIsKeptWhole() {
        assertEquals("AbX7k92Q", normalizeAccessCode("AbX7k92Q"))
    }

    @Test fun whitespaceAndLineBreaksFromClipboardAreDropped() {
        assertEquals("APX12345", normalizeAccessCode("  APX 1234\r\n5\t"))
    }

    @Test fun numericCodeStillWorks() {
        assertEquals("2026", normalizeAccessCode("2026"))
    }
}
