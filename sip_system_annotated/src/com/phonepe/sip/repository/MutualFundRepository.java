package com.phonepe.sip.repository;

import com.phonepe.sip.model.MutualFund;

import java.util.List;
import java.util.Optional;

/**
 * Storage contract for the MutualFund catalog.
 *
 * Programming to this interface lets SipService and SipPaymentCallbackHandler stay decoupled
 * from whether storage is in-memory (InMemoryMutualFundRepository) or a real database.
 */
public interface MutualFundRepository {
    /** Saves or updates a mutual fund keyed by its code. */
    void save(MutualFund fund);

    /** Looks up a mutual fund by its unique code (e.g., "MF_BLUECHIP"). */
    Optional<MutualFund> findByCode(String code);

    /** Returns a snapshot of all mutual funds in the catalog. */
    List<MutualFund> findAll();
}
