package com.trading.platform.service;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Which symbols the platform accepts. It is a platform for Indian markets (NSE and BSE), and every price is
 * shown in rupees, so only Indian listings may be bought, put on an alert or a watchlist, or charted. Yahoo
 * also knows foreign listings (for example the US-listed INFY, quoted in dollars) and would happily quote
 * them, so the rule is stated once, here, and every feature uses it. It has no dependencies, so it is a
 * plain class with static methods.
 */
public final class SymbolPolicy {

    // TCS.NS, M&M.NS, BAJAJ-AUTO.NS, and BSE codes such as 500325.BO. Always at most 27 characters.
    private static final Pattern INDIAN_LISTING = Pattern.compile("^[A-Z0-9][A-Z0-9&-]{0,23}\\.(NS|BO)$");

    private SymbolPolicy() {}

    /**
     * Trims and upper-cases the symbol and returns it, or throws.
     *
     * @throws IllegalArgumentException when the symbol is missing or is not an NSE (.NS) or BSE (.BO) listing
     */
    public static String requireIndianListing(String rawSymbol) {
        if (rawSymbol == null || rawSymbol.isBlank()) {
            throw new IllegalArgumentException("symbol is required");
        }
        String symbol = rawSymbol.trim().toUpperCase(Locale.ROOT);
        if (!INDIAN_LISTING.matcher(symbol).matches()) {
            throw new IllegalArgumentException(
                    "Only Indian listings are supported. Use an NSE (.NS) or BSE (.BO) symbol such as TCS.NS");
        }
        return symbol;
    }

    /** The same rule as a yes or no, for filtering lists (for example search suggestions). */
    public static boolean isIndianListing(String symbol) {
        return symbol != null && INDIAN_LISTING.matcher(symbol.trim().toUpperCase(Locale.ROOT)).matches();
    }
}
