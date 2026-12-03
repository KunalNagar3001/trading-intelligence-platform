package com.trading.platform.controller;

import com.trading.platform.dto.response.ChartResponse;
import com.trading.platform.service.ChartService;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/charts")
public class ChartController {

    private final ChartService chartService;

    public ChartController(ChartService chartService) {
        this.chartService = chartService;
    }

    /** Price history for one symbol. {@code range} is one of 1d, 5d, 1mo, 6mo, 1y, 5y (default 1mo). */
    @GetMapping("/{symbol}")
    public ChartResponse getChart(@PathVariable String symbol,
                                  @RequestParam(defaultValue = "1mo") String range) {
        return chartService.getChart(symbol, range);
    }
}
