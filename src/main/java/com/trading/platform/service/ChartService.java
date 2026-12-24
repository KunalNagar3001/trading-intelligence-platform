package com.trading.platform.service;

import com.trading.platform.dto.response.ChartResponse;
import com.trading.platform.exception.ChartUnavailableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * Price history for the dashboard chart, read from Yahoo's chart endpoint (the same endpoint
 * MarketDataService uses for quotes) and cached in Redis, shared by all users. Redis problems never
 * fail a request: the answer is simply fetched from Yahoo.
 */
@Service
public class ChartService {

    private static final Logger log = LoggerFactory.getLogger(ChartService.class);
    private static final String KEY_PREFIX = "chart:";

    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final RedisTemplate<String, String> redisTemplate;

    public ChartService(ObjectMapper objectMapper, RedisTemplate<String, String> redisTemplate) {
        this.objectMapper = objectMapper;
        this.redisTemplate = redisTemplate;
        this.restClient = RestClient.builder()
                .defaultHeader("User-Agent",
                        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/124.0 Safari/537.36")
                .build();
    }

    /**
     * @throws IllegalArgumentException    bad symbol, unsupported range, or Yahoo has no data for the symbol (400)
     * @throws ChartUnavailableException   Yahoo could not be reached or answered with an error (503)
     */
    public ChartResponse getChart(String rawSymbol, String rawRange) {
        // The policy also guarantees nothing but letters, digits, & and - reaches the Yahoo URL.
        String symbol = SymbolPolicy.requireIndianListing(rawSymbol);
        ChartRange range = ChartRange.fromParam(rawRange);
        String key = KEY_PREFIX + symbol + ":" + range.param();

        ChartResponse cached = readCache(key);
        if (cached != null) {
            return cached;
        }

        String url = "https://query1.finance.yahoo.com/v8/finance/chart/"
                + URLEncoder.encode(symbol, StandardCharsets.UTF_8)
                + "?range=" + range.param() + "&interval=" + range.interval();
        String body = download(url);

        ChartResponse chart = YahooChartParser.parse(objectMapper, body, symbol, range)
                .orElseThrow(() -> new IllegalArgumentException("No chart data available for " + symbol));
        writeCache(key, chart, range.cacheTtl());
        return chart;
    }

    /** The only network call. Package-private so tests can replace it. */
    String download(String url) {
        try {
            return restClient.get().uri(URI.create(url)).retrieve().body(String.class);
        } catch (HttpClientErrorException.NotFound e) {
            throw new IllegalArgumentException("Unknown symbol or no chart data for it");
        } catch (Exception e) {
            log.warn("Yahoo chart request failed: {}", e.getMessage());
            throw new ChartUnavailableException("Market data is temporarily unavailable");
        }
    }

    private ChartResponse readCache(String key) {
        try {
            String json = redisTemplate.opsForValue().get(key);
            if (json != null) {
                return objectMapper.readValue(json, ChartResponse.class);
            }
        } catch (Exception e) {
            log.warn("Chart cache read failed for {}: {}", key, e.getMessage());
        }
        return null;
    }

    private void writeCache(String key, ChartResponse chart, Duration ttl) {
        try {
            redisTemplate.opsForValue().set(key, objectMapper.writeValueAsString(chart), ttl);
        } catch (Exception e) {
            log.warn("Chart cache write failed for {}: {}", key, e.getMessage());
        }
    }
}
