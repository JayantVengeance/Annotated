package com.phonepe.sip.repository;

import com.phonepe.sip.model.SipPlan;

import java.util.List;
import java.util.Optional;

/**
 * Storage contract for SipPlan aggregates.
 *
 * Used by: SipService, SipExecutionEngine, and SipPaymentCallbackHandler.
 */
public interface SipRepository {
    /** Saves or updates a SipPlan keyed by its sipId. */
    void save(SipPlan plan);

    /** Looks up a single SipPlan by its unique sipId. */
    Optional<SipPlan> findById(String sipId);

    /** Returns all SipPlans across all users (used by SipExecutionEngine batch loop). */
    List<SipPlan> findAll();

    /** Returns all SipPlans belonging to a given userId (used by SipService.getPortfolio). */
    List<SipPlan> findByUserId(String userId);
}
