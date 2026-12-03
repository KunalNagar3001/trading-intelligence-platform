package com.trading.platform.dto.response;

import java.math.BigDecimal;
import java.util.List;

/**
 * Price history for one symbol over one range. {@code previousClose} is the close just before the first
 * point (for the 1d range, yesterday's close) and may be null; {@code lastPrice} is Yahoo's latest price
 * and may be null.
 */
public record ChartResponse(String symbol, String range, String interval, String currency,
                            String timezone, BigDecimal previousClose, BigDecimal lastPrice,
                            List<ChartPoint> points) {}
