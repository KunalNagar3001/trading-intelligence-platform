package com.trading.platform.service;

import com.trading.platform.dto.response.ChartPoint;
import com.trading.platform.dto.response.ChartResponse;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class YahooChartParserTest {

    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    // Three bars; the third has no trades, so Yahoo sends null for every field.
    private static final String SAMPLE = """
            {"chart":{"result":[{"meta":{"currency":"INR","symbol":"TCS.NS","exchangeTimezoneName":"Asia/Kolkata",
              "regularMarketPrice":2572.5,"chartPreviousClose":2550.0},
             "timestamp":[1795750500,1795750800,1795751100],
             "indicators":{"quote":[{"open":[2551.0,2560.5,null],"high":[2561.0,2565.0,null],
                "low":[2549.5,2558.0,null],"close":[2560.0,2563.456,null],"volume":[1000,2000,null]}]}}],
             "error":null}}
            """;

    private static Optional<ChartResponse> parse(String body) {
        return YahooChartParser.parse(MAPPER, body, "TCS.NS", ChartRange.ONE_DAY);
    }

    @Test
    void readsBarsAndSkipsTheOneWithNoClose() {
        ChartResponse chart = parse(SAMPLE).orElseThrow();

        assertEquals(2, chart.points().size());
        ChartPoint first = chart.points().get(0);
        assertEquals(1795750500L, first.time());
        assertEquals(new BigDecimal("2551.00"), first.open());
        assertEquals(new BigDecimal("2561.00"), first.high());
        assertEquals(new BigDecimal("2549.50"), first.low());
        assertEquals(new BigDecimal("2560.00"), first.close());
        assertEquals(1000L, first.volume());
    }

    @Test
    void roundsPricesToTwoDecimals() {
        ChartResponse chart = parse(SAMPLE).orElseThrow();

        assertEquals(new BigDecimal("2563.46"), chart.points().get(1).close());
    }

    @Test
    void readsTheMetadataAndEchoesTheRequest() {
        ChartResponse chart = parse(SAMPLE).orElseThrow();

        assertEquals("TCS.NS", chart.symbol());
        assertEquals("1d", chart.range());
        assertEquals("5m", chart.interval());
        assertEquals("INR", chart.currency());
        assertEquals("Asia/Kolkata", chart.timezone());
        assertEquals(new BigDecimal("2550.00"), chart.previousClose());
        assertEquals(new BigDecimal("2572.50"), chart.lastPrice());
    }

    @Test
    void aMissingOpenHighOrLowFallsBackToTheClose() {
        String body = """
                {"chart":{"result":[{"meta":{},"timestamp":[1795750500],
                 "indicators":{"quote":[{"open":[null],"high":[null],"low":[null],"close":[100.5],"volume":[null]}]}}]}}
                """;

        ChartPoint point = parse(body).orElseThrow().points().get(0);

        assertEquals(new BigDecimal("100.50"), point.open());
        assertEquals(new BigDecimal("100.50"), point.high());
        assertEquals(new BigDecimal("100.50"), point.low());
        assertEquals(0L, point.volume());
    }

    @Test
    void missingMetadataGetsIndianDefaultsAndNullPrices() {
        String body = """
                {"chart":{"result":[{"meta":{},"timestamp":[1795750500],
                 "indicators":{"quote":[{"close":[100.5]}]}}]}}
                """;

        ChartResponse chart = parse(body).orElseThrow();

        assertEquals("INR", chart.currency());
        assertEquals("Asia/Kolkata", chart.timezone());
        assertEquals(null, chart.previousClose());
        assertEquals(null, chart.lastPrice());
    }

    @Test
    void anErrorAnswerGivesNothing() {
        assertTrue(parse("{\"chart\":{\"result\":null,\"error\":{\"code\":\"Not Found\"}}}").isEmpty());
    }

    @Test
    void anEmptyResultGivesNothing() {
        assertTrue(parse("{\"chart\":{\"result\":[],\"error\":null}}").isEmpty());
    }

    @Test
    void textThatIsNotJsonGivesNothing() {
        assertTrue(parse("this is not json").isEmpty());
        assertTrue(parse("").isEmpty());
    }

    @Test
    void barsThatAllHaveNoCloseGiveNothing() {
        String body = """
                {"chart":{"result":[{"meta":{},"timestamp":[1,2],
                 "indicators":{"quote":[{"close":[null,null]}]}}]}}
                """;

        assertTrue(parse(body).isEmpty());
    }

    @Test
    void aBodyWithoutTimestampsGivesNothing() {
        assertTrue(parse("{\"chart\":{\"result\":[{\"meta\":{},\"indicators\":{\"quote\":[{\"close\":[1.0]}]}}]}}").isEmpty());
    }
}
