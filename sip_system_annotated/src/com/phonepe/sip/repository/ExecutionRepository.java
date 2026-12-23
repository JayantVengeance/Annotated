package com.phonepe.sip.repository;

import com.phonepe.sip.model.ExecutionRecord;

import java.util.List;

/**
 * Storage contract for append-only ExecutionRecord audit logs.
 *
 * Used by:
 * - SipPaymentCallbackHandler (saves SUCCESS/FAILED records)
 * - SipService.getExecutionHistory (queries records by sipId)
 */
public interface ExecutionRepository {
    /** Appends an ExecutionRecord to the audit store. */
    void save(ExecutionRecord record);

    /** Returns all recorded attempts for a given sipId. */
    List<ExecutionRecord> findBySipId(String sipId);

    /** Returns all recorded attempts across all SIPs. */
    List<ExecutionRecord> findAll();
}
