package com.sample.system.ssm.service.domain.utility;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.*;

import static org.junit.jupiter.api.Assertions.*;

class InputFormattingTest {
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"1a", "1.5", "-1", "12 34"})
    void rejectsNonDigitIdentifiers(String value) {
        assertFalse(StringUtils.isNumber(value));
    }

    @Test
    void preservesLeadingZeros() {
        assertTrue(StringUtils.isNumber("۰۰۱"));
        assertEquals("0007", StringUtils.format("7", 4));
        assertEquals("0007", Utility.pad("7", 4));
        assertEquals("0000-0000-0000-0000", StringUtils.formatCardNumber("0000000000000000"));
        assertEquals("", StringUtils.formatCardNumber(null));
        assertEquals("7", StringUtils.trimLeadingChars("0007", '0'));
    }

    @Test
    void handlesMissingText() {
        assertEquals("", StringUtils.nvl(null));
        assertEquals("", StringUtils.nvl("null"));
        assertFalse(StringUtils.hasText(null));
        assertTrue(Utility.isNull("  "));
        assertTrue(StringUtils.equals((String) null, null));
        assertFalse(StringUtils.equals("abc", null));
        assertTrue(StringUtils.equals("abc", "abc"));
    }

    @Test
    void allowListRequiresCompleteEntry() {
        assertTrue(Utility.isAllowedList("alpha,beta", "beta"));
        assertFalse(Utility.isAllowedList("alpha,beta", "bet"));
        assertFalse(Utility.isAllowedList("alpha,beta", "abeta"));
    }

    @Test
    void transliterationPreservesOrderAndLimitsOutput() {
        assertEquals("abpt", StringUtils.encode("ابپت"));
        assertEquals("b".repeat(25), StringUtils.encode("ب".repeat(30)));
    }

    @Test
    void formatsAmountsWithoutLosingZeroes() {
        assertEquals("1,000,100", Utility.addComma(1000100L));
        assertEquals("1,000,100", StringUtils.separateNumberByComma("1000100"));
        assertEquals("", StringUtils.separateNumberByComma("invalid"));
    }
}
