package com.phonepe.sip.enums;

/**
 * Distinguishes between a scheduled recurring SIP debit and a manual one-time lump-sum top-up.
 *
 * Used by:
 * - SipExecutionEngine (always passes SIP_INSTALLMENT)
 * - SipService.payLumpSum (always passes LUMP_SUM)
 * - SipPaymentCallbackHandler (branches on type to decide whether to increment completedInstallments and reinstate)
 * - ExecutionRecord (audit log records what kind of payment occurred)
 */
public enum PaymentType {
    /** Automated recurring debit triggered by SipExecutionEngine.executeDueSips(runDate). */
    SIP_INSTALLMENT,

    /** Manual one-time top-up triggered by SipService.payLumpSum(sipId, amount, paymentDate). */
    LUMP_SUM
}
