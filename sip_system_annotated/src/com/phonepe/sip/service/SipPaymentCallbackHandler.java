package com.phonepe.sip.service;

import com.phonepe.sip.calculator.ScheduleCalculator;
import com.phonepe.sip.enums.ExecutionStatus;
import com.phonepe.sip.enums.PaymentType;
import com.phonepe.sip.enums.SipStatus;
import com.phonepe.sip.model.ExecutionRecord;
import com.phonepe.sip.model.MutualFund;
import com.phonepe.sip.model.SipPlan;
import com.phonepe.sip.payment.PaymentCallbackHandler;
import com.phonepe.sip.repository.ExecutionRepository;
import com.phonepe.sip.repository.MutualFundRepository;
import com.phonepe.sip.repository.SipRepository;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Reconciles payment outcomes (success or failure) back into SipPlan state and ExecutionRepository.
 *
 * Responsibilities:
 * 1. On SUCCESS: calculates units at latest NAV, updates SipPlan ledger/status/schedule, logs SUCCESS record.
 * 2. On FAILURE: leaves SipPlan balances/status/schedule untouched, logs FAILED record with 0 units.
 * 3. ALWAYS clears the inFlightPaymentRef lock in a `finally` block so the plan is never permanently stuck.
 */
public class SipPaymentCallbackHandler implements PaymentCallbackHandler {
    /** Number of decimal places for mutual fund unit allotment (e.g., 4.878049). */
    private static final int UNIT_SCALE = 6;

    private final MutualFundRepository fundRepository;
    private final SipRepository sipRepository;
    private final ExecutionRepository executionRepository;
    private final ScheduleCalculator scheduleCalculator;

    /** Injects repositories and ScheduleCalculator needed to settle payments. */
    public SipPaymentCallbackHandler(
            MutualFundRepository fundRepository,
            SipRepository sipRepository,
            ExecutionRepository executionRepository,
            ScheduleCalculator scheduleCalculator
    ) {
        this.fundRepository = Objects.requireNonNull(fundRepository, "fundRepository");
        this.sipRepository = Objects.requireNonNull(sipRepository, "sipRepository");
        this.executionRepository = Objects.requireNonNull(executionRepository, "executionRepository");
        this.scheduleCalculator = Objects.requireNonNull(scheduleCalculator, "scheduleCalculator");
    }

    /**
     * Handles a successful payment callback from PaymentGateway.
     *
     * Example (LUMP_SUM in Main.java Step 6):
     *   SIP_W1 is STOPPED. Lump sum of 2500.00 succeeds on 2026-01-22 at NAV 102.50:
     *   - unitsAllotted = 2500.00 / 102.50 = 24.390244
     *   - totalInvested += 2500.00, totalUnits += 24.390244 (completedInstallments unchanged!)
     *   - status is set back to ACTIVE
     *   - nextExecutionDate is realigned to 2026-01-27 (next Tuesday on or after 2026-01-22)
     */
    @Override
    public void onPaymentSuccess(
            String paymentRef,
            String sipId,
            PaymentType type,
            LocalDate executionDate,
            BigDecimal amount
    ) {
        // Resolve the target SIP plan and its mutual fund.
        SipPlan plan = sipRepository.findById(sipId)
                .orElseThrow(() -> new IllegalArgumentException("SIP not found for callback: " + sipId));
        MutualFund fund = fundRepository.findByCode(plan.getFundCode())
                .orElseThrow(() -> new IllegalStateException("Mutual fund missing for SIP: " + sipId));

        // Lock on `plan` so state updates and in-flight lock release happen atomically per SIP.
        synchronized (plan) {
            try {
                // Capture latest NAV snapshot once and compute allotted units rounded to 6 decimals.
                BigDecimal latestNav = fund.getCurrentNav();
                BigDecimal unitsAllotted = amount.divide(latestNav, UNIT_SCALE, RoundingMode.HALF_UP);

                if (type == PaymentType.LUMP_SUM) {
                    // Lump-sum top-up: add funds/units (no installment count increment), reinstate to ACTIVE,
                    // and realign nextExecutionDate to the schedule grid on or after executionDate.
                    plan.recordLumpSumSuccess(amount, unitsAllotted);
                    plan.setStatus(SipStatus.ACTIVE);
                    LocalDate alignedNextDate = scheduleCalculator.nextDateOnOrAfter(plan, executionDate);
                    plan.setNextExecutionDate(alignedNextDate);
                } else {
                    // Recurring SIP installment: advance nextExecutionDate strictly past executionDate
                    // in case the batch ran late (catch-up loop prevents immediately re-triggering old dates).
                    LocalDate scheduledDueDate = plan.getNextExecutionDate();
                    LocalDate nextDueDate = scheduleCalculator.nextDateAfter(plan, scheduledDueDate);
                    while (!nextDueDate.isAfter(executionDate)) {
                        nextDueDate = scheduleCalculator.nextDateAfter(plan, nextDueDate);
                    }
                    plan.recordInstallmentSuccess(amount, unitsAllotted, nextDueDate);
                }

                // Append immutable SUCCESS audit record.
                executionRepository.save(new ExecutionRecord(
                        paymentRef,
                        plan.getSipId(),
                        type,
                        executionDate,
                        amount,
                        latestNav,
                        unitsAllotted,
                        ExecutionStatus.SUCCESS,
                        null
                ));
            } finally {
                // Always release the in-flight lock even if an unexpected exception occurs above.
                plan.clearPaymentInFlight(paymentRef);
            }
        }
    }

    /**
     * Handles a failed payment callback from PaymentGateway.
     * Leaves balances, completedInstallments, status, and nextExecutionDate untouched.
     */
    @Override
    public void onPaymentFailure(
            String paymentRef,
            String sipId,
            PaymentType type,
            LocalDate executionDate,
            BigDecimal amount,
            String reason
    ) {
        SipPlan plan = sipRepository.findById(sipId)
                .orElseThrow(() -> new IllegalArgumentException("SIP not found for callback: " + sipId));
        MutualFund fund = fundRepository.findByCode(plan.getFundCode())
                .orElseThrow(() -> new IllegalStateException("Mutual fund missing for SIP: " + sipId));

        synchronized (plan) {
            try {
                // Append immutable FAILED audit record with 0.000000 units and the failure reason.
                executionRepository.save(new ExecutionRecord(
                        paymentRef,
                        plan.getSipId(),
                        type,
                        executionDate,
                        amount,
                        fund.getCurrentNav(),
                        BigDecimal.ZERO.setScale(UNIT_SCALE, RoundingMode.HALF_UP),
                        ExecutionStatus.FAILED,
                        reason
                ));
            } finally {
                // Release the in-flight lock so future retries can run.
                plan.clearPaymentInFlight(paymentRef);
            }
        }
    }
}
