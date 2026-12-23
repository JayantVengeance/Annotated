package com.phonepe.sip.service;

import com.phonepe.sip.calculator.InstallmentAmountCalculator;
import com.phonepe.sip.enums.PaymentType;
import com.phonepe.sip.enums.SipStatus;
import com.phonepe.sip.model.SipPlan;
import com.phonepe.sip.payment.PaymentCallbackHandler;
import com.phonepe.sip.payment.PaymentGateway;
import com.phonepe.sip.repository.SipRepository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * Batch scheduler responsible for scanning all SIP plans and executing every due ACTIVE installment.
 *
 * Concurrency pattern:
 * - Acquires `synchronized (plan)` ONLY to check eligibility and mark `inFlightPaymentRef`.
 * - Releases the lock BEFORE calling `paymentGateway.initiatePayment(...)` so external I/O never
 *   blocks other threads accessing the same SipPlan.
 * - Clears `inFlightPaymentRef` in `catch (RuntimeException)` if the gateway throws synchronously.
 */
public class SipExecutionEngine {
    private final SipRepository sipRepository;
    private final InstallmentAmountCalculator amountCalculator;
    private final PaymentGateway paymentGateway;
    private final PaymentCallbackHandler callbackHandler;

    public SipExecutionEngine(
            SipRepository sipRepository,
            InstallmentAmountCalculator amountCalculator,
            PaymentGateway paymentGateway,
            PaymentCallbackHandler callbackHandler
    ) {
        this.sipRepository = Objects.requireNonNull(sipRepository, "sipRepository");
        this.amountCalculator = Objects.requireNonNull(amountCalculator, "amountCalculator");
        this.paymentGateway = Objects.requireNonNull(paymentGateway, "paymentGateway");
        this.callbackHandler = Objects.requireNonNull(callbackHandler, "callbackHandler");
    }

    /**
     * Scans every SIP plan and initiates scheduled payments for plans due on or before runDate.
     *
     * Example (in Main.java Step 2):
     *   executionEngine.executeDueSips(LocalDate.of(2026, 1, 10));
     *   -> Runs SIP_M1 (due 2026-01-10), skips SIP_W1 (due 2026-01-13).
     */
    public void executeDueSips(LocalDate runDate) {
        Objects.requireNonNull(runDate, "runDate");

        for (SipPlan plan : sipRepository.findAll()) {
            BigDecimal installmentAmount;
            String paymentRef;

            // Phase 1 (under lock): Atomic check-and-reserve.
            // 2. What synchronized (plan) Does — and Why Lock on plan?
// Yes, synchronized (plan) acquires the intrinsic monitor lock on that specific SipPlan instance for the duration of Phase 1.

// Why lock on plan (instead of the whole repository or no lock at all):

// Atomic check-and-reserve: Inside the block, the thread checks status == ACTIVE, !hasInFlightPayment(), and !nextExecutionDate.isAfter(runDate), computes the installment amount and paymentRef, and calls plan.markPaymentInFlight(paymentRef) as one indivisible step. Without it, two threads could both pass the checks and start duplicate payments for the same SIP.

// Per-plan granularity: Locking plan (rather than sipRepository or the engine) only serializes threads touching the same SIP; plans for different users/funds can still be reserved concurrently.

// Short critical section: The lock is released before paymentGateway.initiatePayment(...) runs so slow or blocking gateway calls don’t hold the monitor on plan
//   
            synchronized (plan) {
                // Skip PAUSED or STOPPED plans.
                if (plan.getStatus() != SipStatus.ACTIVE) {
                    continue;
                }
                // Skip if another payment is already in progress for this plan.
                if (plan.hasInFlightPayment()) {
                    continue;
                }
                // Skip if nextExecutionDate is still in the future relative to runDate.
                if (plan.getNextExecutionDate().isAfter(runDate)) {
                    continue;
                }

                // Compute step-up amount for the next 1-based installment index.
                int nextInstallmentNumber = plan.getCompletedInstallments() + 1;
                installmentAmount = amountCalculator.amountForInstallment(plan, nextInstallmentNumber);
                paymentRef = "SIP-" + plan.getSipId() + "-" + runDate + "-" + UUID.randomUUID();

                // Reserve single-flight lock before leaving synchronized block.
                plan.markPaymentInFlight(paymentRef);
            }

            // Phase 2 (outside lock): Call payment gateway without holding the plan monitor.
            try {
                paymentGateway.initiatePayment(
                        paymentRef,
                        plan.getSipId(),
                        plan.getUserId(),
                        PaymentType.SIP_INSTALLMENT,
                        runDate,
                        installmentAmount,
                        callbackHandler
                );
            } catch (RuntimeException ex) {
                // Safety net: if initiating the payment throws synchronously, release the lock.
                synchronized (plan) {
                    plan.clearPaymentInFlight(paymentRef);
                }
                throw ex;
            }
        }
    }
}
