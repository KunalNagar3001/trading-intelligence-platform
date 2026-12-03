package com.trading.platform.exception;

/** The market data source could not be reached or returned an error (reported to clients as 503). */
public class ChartUnavailableException extends RuntimeException {
    public ChartUnavailableException(String message) {
        super(message);
    }
}
