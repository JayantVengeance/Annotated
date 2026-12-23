package com.phonepe.sip.payment;

import com.phonepe.sip.enums.PaymentType;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Abstraction for an external payment gateway.
 *
 * Implementations:
 * - DiceRollPaymentGateway (random 50/50 success/failure used by Main.java)
 * - StubGateway (deterministic test double inside TestRunner.java)
 */
public interface PaymentGateway {
    /**
     * Initiates a payment debit and reports the outcome to callbackHandler.
     */
    void initiatePayment(
            String paymentRef,
            String sipId,
            String userId,
            PaymentType type,
            LocalDate executionDate,
            BigDecimal amount,
            PaymentCallbackHandler callbackHandler
    );
}
