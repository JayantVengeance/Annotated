package com.phonepe.sip.repository;

import com.phonepe.sip.model.ExecutionRecord;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Thread-safe in-memory implementation of ExecutionRepository.
 *
 * Uses ConcurrentHashMap<sipId, CopyOnWriteArrayList<ExecutionRecord>> so multiple threads can
 * append audit logs without ConcurrentModificationException.
 */

// 1. ExecutionRecord vs. ExecutionRepositoryYes—you’ve got the mental model right.An ExecutionRecord is an immutable snapshot of one payment attempt on a SipPlan (whether SUCCESS or FAILED, installment or lump sum).   ExecutionRepository stores the collection of those attempts across the system. In InMemoryExecutionRepository, it’s grouped by sipId (ConcurrentHashMap<String, CopyOnWriteArrayList<ExecutionRecord>>), so a single sipId can naturally have multiple attempts over time (for example, a failed installment on 2026-01-10, a retry that succeeded on 2026-01-10, a February installment, and a lump-sum top-up). 
public class InMemoryExecutionRepository implements ExecutionRepository {
    /** Groups execution records by sipId for fast history lookup. */
    // 2. What Is CopyOnWriteArrayList — and When to Use It?CopyOnWriteArrayList is a thread-safe List implementation in java.util.concurrent that uses a copy-on-write strategy:Reads are lock-free and fast: Iterators and reads traverse the current underlying array snapshot without blocking or throwing ConcurrentModificationException.Writes copy the whole array: Every mutating operation (add, set, remove) acquires an internal lock, allocates a new array copy of size n + 1 (or n - 1), writes the change, and swaps the reference.When to use itRead-heavy, write-rare collections where the list is small (listener/observer registries, feature-flag sets, security rules).When you want snapshot iteration without external synchronization.When not to use it (good SDE-2 trade-off note)Write-heavy or large append logs: Every single add(...) copies the entire list, making writes $O(n)$ and creating GC pressure. For a real production audit log per SIP with thousands of installments, an append-only DB table or per-bucket locking / ConcurrentLinkedQueue (if you don't need indexed random access) scales much better. In InMemoryExecutionRepository, it’s mainly convenient for small demos and tests.
    private final ConcurrentHashMap<String, CopyOnWriteArrayList<ExecutionRecord>> recordsBySip =
            new ConcurrentHashMap<>();

    /** Atomically creates the list for sipId if absent, then appends the record. */
    @Override
    public void save(ExecutionRecord record) {
        Objects.requireNonNull(record, "record");
        recordsBySip.computeIfAbsent(record.getSipId(), key -> new CopyOnWriteArrayList<>())
                .add(record);
    }

    /** Returns an immutable snapshot of all attempts for the given sipId (empty list if none). */
    @Override
    public List<ExecutionRecord> findBySipId(String sipId) {
        if (sipId == null) {
            return List.of();
        }
        return List.copyOf(recordsBySip.getOrDefault(sipId, new CopyOnWriteArrayList<>()));
    }

    /** Flattens all per-SIP lists into a single list of every ExecutionRecord. */
    @Override
    public List<ExecutionRecord> findAll() {
        return recordsBySip.values().stream()
                .flatMap(List::stream)
                .toList();
    }
}
