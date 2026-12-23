package com.phonepe.sip.enums;

/**
 * Represents the lifecycle state machine of a SipPlan.
 *
 * Used by:
 * - SipPlan (initializes to ACTIVE)
 * - SipService (pauseSip -> PAUSED, unpauseSip -> ACTIVE, stopSip -> STOPPED)
 * - SipExecutionEngine (skips any plan whose status != ACTIVE)
 * - SipPaymentCallbackHandler (reinstates PAUSED/STOPPED -> ACTIVE on successful LUMP_SUM)
 */
public enum SipStatus {
    /** Plan is eligible for scheduled recurring installments in SipExecutionEngine. */
    ACTIVE,

    /** Temporarily suspended; skipped by SipExecutionEngine until unpaused (or lump-sum paid). */
    PAUSED,

    /** Terminated for recurring runs; cannot be unpaused directly — requires a lump-sum payment to reinstate. */
    STOPPED
}
