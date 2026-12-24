package com.trading.platform.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SymbolPolicyTest {

    @Test
    void acceptsNseAndBseListings() {
        for (String symbol : new String[]{"TCS.NS", "M&M.NS", "BAJAJ-AUTO.NS", "L&TFH.NS", "GOLDBEES.NS", "500325.BO", "RELIANCE.BO"}) {
            assertEquals(symbol, SymbolPolicy.requireIndianListing(symbol));
        }
    }

    @Test
    void trimsAndUpperCasesTheSymbol() {
        assertEquals("TCS.NS", SymbolPolicy.requireIndianListing("  tcs.ns "));
        assertEquals("500325.BO", SymbolPolicy.requireIndianListing("500325.bo"));
    }

    @Test
    void rejectsListingsThatAreNotIndian() {
        for (String foreign : new String[]{"INFY", "AAPL", "INFY.L", "SAP.DE", "7203.T", "^NSEI", "GC=F", "BTC-USD", "EURINR=X"}) {
            IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                    () -> SymbolPolicy.requireIndianListing(foreign), "symbol: " + foreign);
            assertTrue(ex.getMessage().contains("Only Indian listings"), foreign);
        }
    }

    @Test
    void rejectsMissingAndBlankSymbolsWithADifferentMessage() {
        for (String missing : new String[]{null, "", "   "}) {
            IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                    () -> SymbolPolicy.requireIndianListing(missing));
            assertEquals("symbol is required", ex.getMessage());
        }
    }

    @Test
    void rejectsAnythingThatCouldChangeAUrl() {
        for (String bad : new String[]{"TCS.NS?x=1", "../etc.NS", "TCS.NS/../x", "TCS.NS&x=1", "A B.NS", "TCS .NS", "%2e.NS", "TCS.NS#top"}) {
            assertThrows(IllegalArgumentException.class, () -> SymbolPolicy.requireIndianListing(bad), "symbol: " + bad);
        }
    }

    @Test
    void limitsTheLengthOfTheName() {
        assertEquals("A".repeat(24) + ".NS", SymbolPolicy.requireIndianListing("A".repeat(24) + ".NS"));
        assertThrows(IllegalArgumentException.class, () -> SymbolPolicy.requireIndianListing("A".repeat(25) + ".NS"));
    }

    @Test
    void rejectsAnEmptyNameOrOneThatStartsWithASymbol() {
        for (String bad : new String[]{".NS", ".BO", "-ABC.NS", "&M.NS"}) {
            assertThrows(IllegalArgumentException.class, () -> SymbolPolicy.requireIndianListing(bad), "symbol: " + bad);
        }
    }

    @Test
    void isIndianListingIsTheSameRuleAsAYesOrNo() {
        assertTrue(SymbolPolicy.isIndianListing("TCS.NS"));
        assertTrue(SymbolPolicy.isIndianListing("  tcs.ns "));
        assertTrue(SymbolPolicy.isIndianListing("500325.BO"));
        assertFalse(SymbolPolicy.isIndianListing("INFY"));
        assertFalse(SymbolPolicy.isIndianListing("TCS.NS?x=1"));
        assertFalse(SymbolPolicy.isIndianListing(""));
        assertFalse(SymbolPolicy.isIndianListing(null));
    }
}
