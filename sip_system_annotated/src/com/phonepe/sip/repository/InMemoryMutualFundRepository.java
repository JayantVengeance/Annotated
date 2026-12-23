package com.phonepe.sip.repository;

import com.phonepe.sip.model.MutualFund;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe in-memory implementation of MutualFundRepository backed by ConcurrentHashMap.
 *
 * Used by: Main.java and TestRunner.java.
 */
public class InMemoryMutualFundRepository implements MutualFundRepository {
    /** Maps fundCode -> MutualFund. ConcurrentHashMap allows safe concurrent reads and writes. */
    private final ConcurrentHashMap<String, MutualFund> store = new ConcurrentHashMap<>();

    /** Inserts or replaces the fund in the map under its fundCode. */
    @Override
    public void save(MutualFund fund) {
        Objects.requireNonNull(fund, "fund");
        store.put(fund.getCode(), fund);
    }

    /** Returns Optional.empty() for null codes or missing entries; otherwise returns the fund. */
    @Override
    public Optional<MutualFund> findByCode(String code) {
        if (code == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(store.get(code));
    }

    /** Returns an immutable snapshot copy so callers cannot mutate the backing map. */
    @Override
    public List<MutualFund> findAll() {
        return List.copyOf(store.values());
    }
}
