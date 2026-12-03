package com.trading.platform.service;

import java.time.Duration;
import java.util.Arrays;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * The chart ranges the API offers. Each one fixes the Yahoo range, the bar size (interval) and how long the
 * answer may be cached. The list is closed on purpose: only these values ever reach the Yahoo URL.
 * Intraday ranges are cached briefly because their latest bar still changes; daily and weekly ranges longer.
 */
public enum ChartRange {

    ONE_DAY("1d", "5m", Duration.ofSeconds(60)),
    FIVE_DAYS("5d", "15m", Duration.ofSeconds(60)),
    ONE_MONTH("1mo", "1d", Duration.ofMinutes(15)),
    SIX_MONTHS("6mo", "1d", Duration.ofMinutes(15)),
    ONE_YEAR("1y", "1d", Duration.ofMinutes(15)),
    FIVE_YEARS("5y", "1wk", Duration.ofHours(1));

    private final String param;
    private final String interval;
    private final Duration cacheTtl;

    ChartRange(String param, String interval, Duration cacheTtl) {
        this.param = param;
        this.interval = interval;
        this.cacheTtl = cacheTtl;
    }

    /** The value used in the URL of this API and in Yahoo's {@code range} parameter. */
    public String param() {
        return param;
    }

    public String interval() {
        return interval;
    }

    public Duration cacheTtl() {
        return cacheTtl;
    }

    public static ChartRange fromParam(String raw) {
        if (raw != null) {
            String wanted = raw.trim().toLowerCase(Locale.ROOT);
            for (ChartRange range : values()) {
                if (range.param.equals(wanted)) {
                    return range;
                }
            }
        }
        String supported = Arrays.stream(values()).map(ChartRange::param).collect(Collectors.joining(", "));
        throw new IllegalArgumentException("Unsupported range. Use one of: " + supported);
    }
}
