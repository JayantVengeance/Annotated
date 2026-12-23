package com.phonepe.sip.repository;

import com.phonepe.sip.model.SipPlan;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe in-memory implementation of SipRepository backed by ConcurrentHashMap.
 *
 * Used by: Main.java and TestRunner.java.
 */
public class InMemorySipRepository implements SipRepository {
    /** Maps sipId -> SipPlan. */
    private final ConcurrentHashMap<String, SipPlan> store = new ConcurrentHashMap<>();

    /** Stores the plan keyed by sipId. */
    @Override
    public void save(SipPlan plan) {
        Objects.requireNonNull(plan, "plan");
        store.put(plan.getSipId(), plan);
    }

    /** Safe lookup by sipId; returns Optional.empty() if null or absent. */
    @Override
    public Optional<SipPlan> findById(String sipId) {
        if (sipId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(store.get(sipId));
    }

    /** Returns an immutable snapshot of all plans. */
    @Override
    public List<SipPlan> findAll() {
        return List.copyOf(store.values());
    }

    /** Filters all plans in memory for the specified userId. */
    @Override
    public List<SipPlan> findByUserId(String userId) {
        if (userId == null) {
            return List.of();
        }
        return store.values().stream()
                .filter(plan -> plan.getUserId().equals(userId))
                .toList();
    }
}
