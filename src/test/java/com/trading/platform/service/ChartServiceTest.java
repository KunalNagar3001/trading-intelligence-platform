package com.trading.platform.service;

import com.trading.platform.dto.response.ChartResponse;
import com.trading.platform.exception.ChartUnavailableException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ChartServiceTest {

    private static final String SAMPLE = """
            {"chart":{"result":[{"meta":{"currency":"INR","chartPreviousClose":2550.0,"regularMarketPrice":2572.5},
             "timestamp":[1795750500,1795750800],
             "indicators":{"quote":[{"open":[2551.0,2560.5],"high":[2561.0,2565.0],
                "low":[2549.5,2558.0],"close":[2560.0,2563.0],"volume":[1000,2000]}]}}],"error":null}}
            """;

    private final ObjectMapper mapper = JsonMapper.builder().build();
    private ValueOperations<String, String> ops;
    private ChartService service;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        RedisTemplate<String, String> redis = mock(RedisTemplate.class);
        ops = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        service = spy(new ChartService(mapper, redis));
        doReturn(SAMPLE).when(service).download(anyString());
    }

    @Test
    void aCacheMissAsksYahooParsesAndCaches() {
        ChartResponse chart = service.getChart("TCS.NS", "1mo");

        assertEquals("TCS.NS", chart.symbol());
        assertEquals(2, chart.points().size());
        ArgumentCaptor<String> url = ArgumentCaptor.forClass(String.class);
        verify(service).download(url.capture());
        assertEquals("https://query1.finance.yahoo.com/v8/finance/chart/TCS.NS?range=1mo&interval=1d", url.getValue());
        verify(ops).set(eq("chart:TCS.NS:1mo"), anyString(), eq(Duration.ofMinutes(15)));
    }

    @Test
    void intradayRangesUseSmallBarsAndAShortCache() {
        service.getChart("TCS.NS", "1d");

        ArgumentCaptor<String> url = ArgumentCaptor.forClass(String.class);
        verify(service).download(url.capture());
        assertTrue(url.getValue().endsWith("?range=1d&interval=5m"));
        verify(ops).set(eq("chart:TCS.NS:1d"), anyString(), eq(Duration.ofSeconds(60)));
    }

    @Test
    void aCacheHitNeverCallsYahoo() {
        String cachedJson = mapper.writeValueAsString(
                YahooChartParser.parse(mapper, SAMPLE, "TCS.NS", ChartRange.ONE_MONTH).orElseThrow());
        when(ops.get("chart:TCS.NS:1mo")).thenReturn(cachedJson);

        ChartResponse chart = service.getChart("TCS.NS", "1mo");

        assertEquals(2, chart.points().size());
        verify(service, never()).download(anyString());
    }

    @Test
    void aBrokenCacheEntryIsTreatedAsAMiss() {
        when(ops.get("chart:TCS.NS:1mo")).thenReturn("not json at all");

        ChartResponse chart = service.getChart("TCS.NS", "1mo");

        assertEquals(2, chart.points().size());
        verify(service).download(anyString());
    }

    @Test
    void redisBeingDownOnReadFallsBackToYahoo() {
        when(ops.get(anyString())).thenThrow(new RuntimeException("redis down"));

        ChartResponse chart = service.getChart("TCS.NS", "1mo");

        assertEquals(2, chart.points().size());
    }

    @Test
    void redisBeingDownOnWriteStillReturnsTheChart() {
        doThrow(new RuntimeException("redis down")).when(ops).set(anyString(), anyString(), any(Duration.class));

        ChartResponse chart = service.getChart("TCS.NS", "1mo");

        assertEquals(2, chart.points().size());
    }

    @Test
    void theSymbolIsTrimmedUpperCasedAndUrlEncoded() {
        service.getChart("  m&m.ns ", "1mo");

        ArgumentCaptor<String> url = ArgumentCaptor.forClass(String.class);
        verify(service).download(url.capture());
        assertTrue(url.getValue().contains("/chart/M%26M.NS?"));
        verify(ops).set(eq("chart:M&M.NS:1mo"), anyString(), any(Duration.class));
    }

    @Test
    void badSymbolsAreRejectedBeforeAnyNetworkCall() {
        for (String bad : new String[]{null, "", "   ", "../etc", "A B", "TCS.NS?x=1", "TCS/NS", "a".repeat(40), "INFY", "AAPL", "^NSEI", "GC=F"}) {
            assertThrows(IllegalArgumentException.class, () -> service.getChart(bad, "1mo"), "symbol: " + bad);
        }
        verify(service, never()).download(anyString());
    }

    @Test
    void anUnsupportedRangeIsRejectedBeforeAnyNetworkCall() {
        assertThrows(IllegalArgumentException.class, () -> service.getChart("TCS.NS", "10y"));
        verify(service, never()).download(anyString());
    }

    @Test
    void anAnswerWithNoUsableDataIsReportedAsAnInvalidRequest() {
        doReturn("{\"chart\":{\"result\":null,\"error\":{\"code\":\"Not Found\"}}}").when(service).download(anyString());

        assertThrows(IllegalArgumentException.class, () -> service.getChart("NOSUCH.NS", "1mo"));
        verify(ops, never()).set(anyString(), anyString(), any(Duration.class));
    }

    @Test
    void yahooBeingUnreachableIsReportedAsUnavailable() {
        doThrow(new ChartUnavailableException("down")).when(service).download(anyString());

        assertThrows(ChartUnavailableException.class, () -> service.getChart("TCS.NS", "1mo"));
    }
}
