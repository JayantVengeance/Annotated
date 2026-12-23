package com.phonepe.sip.model;

import java.math.BigDecimal;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Represents a mutual fund scheme in the catalog along with its latest Net Asset Value (NAV).
 *
 * Thread-safety:
 * - code, name, and category are immutable (final).
 * - currentNav uses AtomicReference<BigDecimal> so NAV updates are visible immediately across threads
 *   without requiring a synchronized block on reads.
 *
 * Used by:
 * - Main / TestRunner (seed funds via fundRepository.save(new MutualFund(...)))
 * - SipService (listAllFunds, searchAndFilterFunds, createSip validation)
 * - SipPaymentCallbackHandler (reads currentNav to calculate unitsAllotted)
 */
public class MutualFund {
    /** Unique short identifier (e.g., "MF_BLUECHIP"). */
    private final String code;

    /** Human-readable display name (e.g., "PhonePe Bluechip Growth"). */
    private final String name;

    /** Asset category (e.g., "EQUITY", "DEBT"). */
    private final String category;

    /** Latest price per unit; wrapped in AtomicReference for lock-free thread-safe updates. */
    private final AtomicReference<BigDecimal> currentNav;

    /**
     * Constructs a MutualFund with validated non-blank metadata and a strictly positive initial NAV.
     *
     * Example:
     *   new MutualFund("MF_BLUECHIP", "PhonePe Bluechip Growth", "EQUITY", new BigDecimal("50.00"));
     */
    public MutualFund(String code, String name, String category, BigDecimal initialNav) {
        // Validate and trim string metadata so keys stay consistent across lookups.
        this.code = requireNonBlank(code, "code");
        this.name = requireNonBlank(name, "name");
        this.category = requireNonBlank(category, "category");

        // Guard against null, zero, or negative NAV (would cause divide-by-zero or bad unit math).
        validatePositive(initialNav, "initialNav");

        // Store initial NAV atomically.
        this.currentNav = new AtomicReference<>(initialNav);
    }

    /** Returns the unique fund code (e.g., "MF_BLUECHIP"). */
    public String getCode() {
        return code;
    }

    /** Returns the fund's display name (e.g., "PhonePe Bluechip Growth"). */
    public String getName() {
        return name;
    }

    /** Returns the fund's category (e.g., "EQUITY"). */
    public String getCategory() {
        return category;
    }

    /** Returns the latest NAV snapshot in a lock-free manner. */
    public BigDecimal getCurrentNav() {
        return currentNav.get();
    }

    /**
     * Atomically replaces the fund's NAV with a new positive value.
     *
     * Example (in Main.java Step 3):
     *   fundRepository.findByCode("MF_BLUECHIP").ifPresent(f -> f.updateNav(new BigDecimal("55.00")));
     */
    public void updateNav(BigDecimal newNav) {
        // Reject invalid NAVs before mutating state.
        validatePositive(newNav, "newNav");
        currentNav.set(newNav);
    }

    /** Helper that rejects null/blank strings and returns the trimmed value. */
    private static String requireNonBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value.trim();
    }

    /** Helper that rejects null or non-positive BigDecimal values (<= 0). */
    private static void validatePositive(BigDecimal value, String field) {
        if (value == null || value.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException(field + " must be > 0");
        }
    }
}
