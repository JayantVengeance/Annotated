package com.phonepe.sip.payment;

import com.phonepe.sip.enums.PaymentType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Simulated payment gateway that rolls a 6-sided die:
 * - Even roll (2, 4, 6) -> calls callbackHandler.onPaymentSuccess(...)
 * - Odd roll (1, 3, 5)  -> calls callbackHandler.onPaymentFailure(...)
 *
 * Used by: Main.java to demonstrate both success and failure execution records.
 */
public class DiceRollPaymentGateway implements PaymentGateway {

    /**
     * Validates payment arguments, rolls a die (1..6), and synchronously invokes the callback handler.
     */
    @Override
    public void initiatePayment(
            String paymentRef,
            String sipId,
            String userId,
            PaymentType type,
            LocalDate executionDate,
            BigDecimal amount,
            PaymentCallbackHandler callbackHandler
    ) {
        // Validate mandatory inputs before simulating the network call.
        Objects.requireNonNull(paymentRef, "paymentRef");
        Objects.requireNonNull(sipId, "sipId");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(executionDate, "executionDate");
        Objects.requireNonNull(callbackHandler, "callbackHandler");
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Payment amount must be > 0");
        }

        // ThreadLocalRandom is thread-safe and avoids contention compared to java.util.Random.
        int roll = ThreadLocalRandom.current().nextInt(1, 7);
        if (roll % 2 == 0) {
            // Even die roll -> simulated success.
            callbackHandler.onPaymentSuccess(paymentRef, sipId, type, executionDate, amount);
        } else {
            // Odd die roll -> simulated failure with diagnostic reason.
            callbackHandler.onPaymentFailure(
                    paymentRef,
                    sipId,
                    type,
                    executionDate,
                    amount,
                    "Simulated gateway decline (die roll=" + roll + ")"
            );
        }
    }
}
