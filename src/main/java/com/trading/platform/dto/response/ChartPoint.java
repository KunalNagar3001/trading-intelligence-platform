package com.trading.platform.dto.response;

import java.math.BigDecimal;

/** One bar of a chart. {@code time} is the start of the bar in Unix epoch seconds (UTC). */
public record ChartPoint(long time, BigDecimal open, BigDecimal high, BigDecimal low,
                         BigDecimal close, long volume) {}
