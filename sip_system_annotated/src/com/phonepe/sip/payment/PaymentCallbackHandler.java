package com.phonepe.sip.payment;

import com.phonepe.sip.enums.PaymentType;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Callback interface invoked by PaymentGateway once a payment attempt succeeds or fails.
 *
 * Decouples the gateway from domain logic: the gateway only knows how to report outcomes;
 * SipPaymentCallbackHandler knows how to allot units, update schedules, and write audit logs.
 */
public interface PaymentCallbackHandler {
    /** Called when the payment gateway successfully debits the requested amount. */
    void onPaymentSuccess(
            String paymentRef,
            String sipId,
            PaymentType type,
            LocalDate executionDate,
            BigDecimal amount
    );

    /** Called when the payment gateway declines or fails to debit the requested amount. */
    void onPaymentFailure(
            String paymentRef,
            String sipId,
            PaymentType type,
            LocalDate executionDate,
            BigDecimal amount,
            String reason
    );
}
