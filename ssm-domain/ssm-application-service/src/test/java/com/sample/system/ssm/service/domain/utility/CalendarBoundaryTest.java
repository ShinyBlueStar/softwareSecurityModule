package com.sample.system.ssm.service.domain.utility;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;
import java.util.Date;
import java.util.Locale;

import static com.sample.system.ssm.service.domain.utility.date.DateUtils.*;
import static org.junit.jupiter.api.Assertions.*;

class CalendarBoundaryTest {
    private final LocalDate leap = LocalDate.of(2024, 2, 29);
    private final Date midnight = convertToDateViaInstant(leap);

    @Test
    void leapDayRoundTrips() {
        assertEquals(leap, convertToLocalDateViaInstant(midnight));
        assertEquals(leap.atStartOfDay(), convertToLocalDateTimeViaInstant(midnight));
        assertEquals(midnight, parseGregorian("2024-02-29"));
        assertEquals(midnight, formatDate(getNNextMinutes(midnight, 12), DEFAULT_DATE_FORMAT, Locale.ENGLISH));
        assertEquals("Thursday", geyDayOfWeek(leap, Locale.ENGLISH));
    }

    @Test
    void leapDayOffsets() {
        Date march = getNextDay(midnight);
        assertEquals(leap.plusDays(1), convertToLocalDateViaInstant(march));
        assertEquals(midnight, getPreviousDay(march));
        assertEquals(1, getDifference(midnight, march));
        assertEquals(1, getDifferenceInDay(midnight, march));
        assertEquals(midnight, getNPreviousDay(getNNextDayReturnDate(midnight, 2), 2));
        assertEquals(march, getNNextDay("202402290000", 1));
        assertEquals("202403010000", getNNextDay(midnight, 1));
        assertEquals("2024-03-01", getNNextDayWithFormat(midnight, 1, DEFAULT_DATE_FORMAT));
    }

    @Test
    void intervalIncludesNoonAndExcludesAdjacentDays() {
        var noon = getNNextMinutes(midnight, 720);
        var bounds = getDayInterval(noon);
        assertTrue(checkInterval(noon, bounds[0], bounds[1]));
        assertFalse(checkInterval(getPreviousDay(noon), bounds[0], bounds[1]));
        assertFalse(checkInterval(getNextDay(noon), bounds[0], bounds[1]));
        assertEquals(midnight, roundDate(noon));
        assertEquals(720, getDifferenceInMinutes(noon, midnight.getTime()));
        assertEquals(midnight, getNPreviousMinutes(noon, 720));
        assertEquals(noon, getNNextSecond(midnight, 43200));
    }

    @Test
    void monthRangeContainsLeapDay() {
        var range = getMonthDateInterval(midnight, Locale.ENGLISH);
        assertEquals(leap.withDayOfMonth(1), convertToLocalDateViaInstant(range[0]));
        assertTrue(checkInterval(midnight, range[0], range[1]));
        assertEquals(2024, getCalendar(midnight, ENGLISH_LOCALE).get(java.util.Calendar.YEAR));
    }

    @ParameterizedTest
    @CsvSource({"1402/01/01,2023/03/21","1403/01/01,2024/03/20"})
    void mapsPersianNewYear(String local, String iso) {
        assertEquals(iso, gregorianFromJalali(local));
        Date expected = parse(iso, PERSIAN_DATE_FORMAT, true, ENGLISH_LOCALE);
        assertEquals(expected.getTime(), timestampFromJalali(local));
        assertEquals(expected, parseGregorian(local.replace('/', '-')));
        assertEquals(local, getLocaleDate(FARSI_LOCALE, expected, PERSIAN_DATE_FORMAT, false));
    }

    @ParameterizedTest
    @CsvSource({"140112,140201,31","140206,140207,30","140211,140212,29"})
    void persianMonthBoundaries(String previous, String month, int days) {
        assertEquals(month, getNextMonth(previous));
        assertEquals(previous, getPreviousMonth(month));
        var first = getFirstDateOfMonth(month);
        var last = getLastDateOfMonth(month);
        assertEquals(days - 1, getDifferenceInDay(first, last));
        assertEquals(getFirstDateOfNextMonth(previous), getLocaleDate(ENGLISH_LOCALE, first, DEFAULT_DATE_FORMAT, false));
        assertEquals(getLastDateOfNextMonth(previous), getLocaleDate(ENGLISH_LOCALE, last, DEFAULT_DATE_FORMAT, false));
    }
}
