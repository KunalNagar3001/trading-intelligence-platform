package com.trading.platform.service;

import com.trading.platform.dto.response.ChartPoint;
import com.trading.platform.dto.response.ChartResponse;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Turns the JSON of Yahoo's /v8/finance/chart endpoint into a {@link ChartResponse}. It does no network
 * calls, so it can be tested with sample JSON. Yahoo returns parallel arrays (timestamp, open, high, low,
 * close, volume) and uses null for bars with no trades, so a bar without a close is dropped, and a missing
 * open, high or low falls back to the close.
 */
final class YahooChartParser {

    private YahooChartParser() {}

    /** Empty when the body is not usable: not JSON, an error answer, or no bar with a close price. */
    static Optional<ChartResponse> parse(ObjectMapper mapper, String body, String symbol, ChartRange range) {
        JsonNode result;
        try {
            result = mapper.readTree(body).path("chart").path("result");
        } catch (Exception e) {
            return Optional.empty();
        }
        if (!result.isArray() || result.isEmpty()) {
            return Optional.empty();
        }

        JsonNode first = result.get(0);
        JsonNode timestamps = first.path("timestamp");
        JsonNode quote = first.path("indicators").path("quote").path(0);
        JsonNode closes = quote.path("close");
        if (!timestamps.isArray() || !closes.isArray()) {
            return Optional.empty();
        }

        List<ChartPoint> points = new ArrayList<>();
        for (int i = 0; i < timestamps.size(); i++) {
            BigDecimal close = decimal(closes.path(i));
            if (close == null) {
                continue;
            }
            BigDecimal open = orElse(decimal(quote.path("open").path(i)), close);
            BigDecimal high = orElse(decimal(quote.path("high").path(i)), close);
            BigDecimal low = orElse(decimal(quote.path("low").path(i)), close);
            long volume = quote.path("volume").path(i).asLong(0);
            points.add(new ChartPoint(timestamps.get(i).asLong(), open, high, low, close, volume));
        }
        if (points.isEmpty()) {
            return Optional.empty();
        }

        JsonNode meta = first.path("meta");
        return Optional.of(new ChartResponse(
                symbol,
                range.param(),
                range.interval(),
                meta.path("currency").asText("INR"),
                meta.path("exchangeTimezoneName").asText("Asia/Kolkata"),
                decimal(meta.path("chartPreviousClose")),
                decimal(meta.path("regularMarketPrice")),
                points));
    }

    private static BigDecimal decimal(JsonNode node) {
        if (!node.isNumber()) {
            return null;
        }
        return BigDecimal.valueOf(node.asDouble()).setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal orElse(BigDecimal value, BigDecimal fallback) {
        return value != null ? value : fallback;
    }
}
