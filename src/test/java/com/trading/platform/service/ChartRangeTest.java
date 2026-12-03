package com.trading.platform.service;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChartRangeTest {

    @Test
    void everyRangeMapsToItsYahooRangeAndBarSize() {
        assertEquals(ChartRange.ONE_DAY, ChartRange.fromParam("1d"));
        assertEquals("5m", ChartRange.ONE_DAY.interval());
        assertEquals(ChartRange.FIVE_DAYS, ChartRange.fromParam("5d"));
        assertEquals("15m", ChartRange.FIVE_DAYS.interval());
        assertEquals(ChartRange.ONE_MONTH, ChartRange.fromParam("1mo"));
        assertEquals("1d", ChartRange.ONE_MONTH.interval());
        assertEquals(ChartRange.SIX_MONTHS, ChartRange.fromParam("6mo"));
        assertEquals(ChartRange.ONE_YEAR, ChartRange.fromParam("1y"));
        assertEquals(ChartRange.FIVE_YEARS, ChartRange.fromParam("5y"));
        assertEquals("1wk", ChartRange.FIVE_YEARS.interval());
    }

    @Test
    void parsingIgnoresCapitalsAndSurroundingSpaces() {
        assertEquals(ChartRange.ONE_MONTH, ChartRange.fromParam("  1MO "));
    }

    @Test
    void anUnknownOrMissingRangeIsRejectedWithTheListOfValidOnes() {
        IllegalArgumentException unknown = assertThrows(IllegalArgumentException.class, () -> ChartRange.fromParam("10y"));
        assertTrue(unknown.getMessage().contains("1d, 5d, 1mo, 6mo, 1y, 5y"));
        assertThrows(IllegalArgumentException.class, () -> ChartRange.fromParam(null));
        assertThrows(IllegalArgumentException.class, () -> ChartRange.fromParam(""));
        assertThrows(IllegalArgumentException.class, () -> ChartRange.fromParam("max&x=1"));
    }

    @Test
    void intradayRangesAreCachedBrieflyAndDailyRangesLonger() {
        assertEquals(Duration.ofSeconds(60), ChartRange.ONE_DAY.cacheTtl());
        assertEquals(Duration.ofSeconds(60), ChartRange.FIVE_DAYS.cacheTtl());
        assertEquals(Duration.ofMinutes(15), ChartRange.ONE_MONTH.cacheTtl());
        assertTrue(ChartRange.FIVE_YEARS.cacheTtl().compareTo(ChartRange.ONE_YEAR.cacheTtl()) > 0);
    }
}
