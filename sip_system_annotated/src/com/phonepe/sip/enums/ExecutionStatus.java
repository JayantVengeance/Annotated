package com.phonepe.sip.enums;

/**
 * Represents the final outcome of a single payment attempt recorded in ExecutionRecord.
 *
 * Used by:
 * - SipPaymentCallbackHandler.onPaymentSuccess (sets SUCCESS)
 * - SipPaymentCallbackHandler.onPaymentFailure (sets FAILED)
 */
public enum ExecutionStatus {
    /** Payment succeeded and units were allotted at the fund's current NAV. */
    SUCCESS,

    /** Payment failed or was declined by the gateway; 0 units allotted and failureReason populated. */
    FAILED
}
