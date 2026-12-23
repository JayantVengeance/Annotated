package com.phonepe.sip.model;

import com.phonepe.sip.enums.SipFrequency;
import com.phonepe.sip.enums.SipStatus;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Core stateful aggregate representing a user's Systematic Investment Plan (SIP).
 *
 * Design highlights:
 * 1. Contract & schedule anchors (sipId, userId, fundCode, frequency, baseAmount, stepUpPercent,
 *    startDate, anchorDayOfWeek, anchorDayOfMonth) are immutable (final).
 * 2. Mutable state (status, nextExecutionDate, completedInstallments, totalInvested, totalUnits,
 *    inFlightPaymentRef) is guarded by `synchronized` methods using the SipPlan instance as its monitor.
 * 3. `inFlightPaymentRef` acts as a single-flight lock preventing overlapping payment gateway calls
 *    for the same SIP plan.
 *
 * Used by:
 * - SipService (createSip, pauseSip, unpauseSip, stopSip, payLumpSum)
 * - SipExecutionEngine (executeDueSips)
 * - SipPaymentCallbackHandler (onPaymentSuccess, onPaymentFailure)
 * - ScheduleCalculator & InstallmentAmountCalculator (read contract anchors & frequency)
 */
public class SipPlan {
    // --- Immutable contract metadata & schedule anchors ---
    private final String sipId;
    private final String userId;
    private final String fundCode;
    private final SipFrequency frequency;
    private final BigDecimal baseAmount;
    private final BigDecimal stepUpPercent;
    private final LocalDate startDate;

    /** Day of week captured from startDate (used by ScheduleCalculator for WEEKLY realignment). */
    private final DayOfWeek anchorDayOfWeek;

    /** Day of month captured from startDate (used to avoid month-end drift, e.g., Jan 31 -> Feb 28 -> Mar 31). */
    private final int anchorDayOfMonth;

    // --- Mutable runtime state (protected by synchronized on `this`) ---
    private SipStatus status;
    private LocalDate nextExecutionDate;
    private int completedInstallments;
    private BigDecimal totalInvested;
    private BigDecimal totalUnits;

    /** Non-null while a payment request is in progress at the gateway and awaiting callback. */
    private String inFlightPaymentRef;

    /**
     * Creates a new ACTIVE SipPlan starting on startDate.
     *
     * Example (in Main.java Step 2):
     *   new SipPlan("SIP_M1", "USER_101", "MF_BLUECHIP", SipFrequency.MONTHLY,
     *               new BigDecimal("1000.00"), new BigDecimal("10"), LocalDate.of(2026, 1, 10));
     */
    public SipPlan(
            String sipId,
            String userId,
            String fundCode,
            SipFrequency frequency,
            BigDecimal baseAmount,
            BigDecimal stepUpPercent,
            LocalDate startDate
    ) {
        // Validate required identifiers and trim whitespace.
        this.sipId = requireNonBlank(sipId, "sipId");
        this.userId = requireNonBlank(userId, "userId");
        this.fundCode = requireNonBlank(fundCode, "fundCode");
        this.frequency = Objects.requireNonNull(frequency, "frequency must not be null");

        // Ensure installment base amount is strictly positive (> 0).
        if (baseAmount == null || baseAmount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("baseAmount must be > 0");
        }
        this.baseAmount = baseAmount;

        // Default null stepUpPercent to 0% and disallow negative step-up rates.
        this.stepUpPercent = (stepUpPercent == null) ? BigDecimal.ZERO : stepUpPercent;
        if (this.stepUpPercent.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("stepUpPercent cannot be negative");
        }

        // Capture immutable schedule anchors from startDate so month-end clamping never loses the original day.
        this.startDate = Objects.requireNonNull(startDate, "startDate must not be null");
        this.anchorDayOfWeek = startDate.getDayOfWeek();
        this.anchorDayOfMonth = startDate.getDayOfMonth();

        // Initialize lifecycle and ledger counters.
        this.status = SipStatus.ACTIVE;
        this.nextExecutionDate = startDate;
        this.completedInstallments = 0;
        this.totalInvested = BigDecimal.ZERO;
        this.totalUnits = BigDecimal.ZERO;
    }

    // --- Immutable getters (no synchronization needed) ---
    public String getSipId() { return sipId; }
    public String getUserId() { return userId; }
    public String getFundCode() { return fundCode; }
    public SipFrequency getFrequency() { return frequency; }
    public BigDecimal getBaseAmount() { return baseAmount; }
    public BigDecimal getStepUpPercent() { return stepUpPercent; }
    public LocalDate getStartDate() { return startDate; }
    public DayOfWeek getAnchorDayOfWeek() { return anchorDayOfWeek; }
    public int getAnchorDayOfMonth() { return anchorDayOfMonth; }

    // --- Synchronized state getters and setters ---
    // Interview nuance on getStatus(): In Java, a synchronized getter alone does not make a check-then-act call atomic—the caller still needs synchronized (plan) around the check + update. If you also want lock-free reads for UI/metrics threads while keeping synchronized (plan) for mutations, you'd either use a volatile status field (for reads) or a ReadWriteLock.
    public synchronized SipStatus getStatus() { return status; }
    public synchronized void setStatus(SipStatus status) {
        this.status = Objects.requireNonNull(status, "status must not be null");
    }

    public synchronized LocalDate getNextExecutionDate() { return nextExecutionDate; }
    public synchronized void setNextExecutionDate(LocalDate nextExecutionDate) {
        this.nextExecutionDate = Objects.requireNonNull(nextExecutionDate, "nextExecutionDate must not be null");
    }

    public synchronized int getCompletedInstallments() { return completedInstallments; }
    public synchronized BigDecimal getTotalInvested() { return totalInvested; }
    public synchronized BigDecimal getTotalUnits() { return totalUnits; }

    /**
     * Updates ledger balances, increments completedInstallments, and advances nextExecutionDate
     * after a scheduled SIP_INSTALLMENT payment succeeds.
     *
     * Used by: SipPaymentCallbackHandler.onPaymentSuccess (else branch).
     */
    public synchronized void recordInstallmentSuccess(
            BigDecimal amountPaid,
            BigDecimal unitsAllotted,
            LocalDate updatedNextExecutionDate
    ) {
        this.completedInstallments++;
        this.totalInvested = this.totalInvested.add(amountPaid);
        this.totalUnits = this.totalUnits.add(unitsAllotted);
        if (updatedNextExecutionDate != null) {
            this.nextExecutionDate = updatedNextExecutionDate;
        }
    }

    /**
     * Updates ledger balances after a one-time LUMP_SUM payment succeeds.
     * Intentionally does NOT increment completedInstallments because a lump sum is not a scheduled installment.
     *
     * Used by: SipPaymentCallbackHandler.onPaymentSuccess (when type == PaymentType.LUMP_SUM).
     */
    public synchronized void recordLumpSumSuccess(BigDecimal amountPaid, BigDecimal unitsAllotted) {
        this.totalInvested = this.totalInvested.add(amountPaid);
        this.totalUnits = this.totalUnits.add(unitsAllotted);
    }

    /**
     * Returns true if a payment is currently in progress (marked in flight and not yet cleared).
     *
     * Used by: SipExecutionEngine.executeDueSips to skip plans that already have an active payment.
     */
    public synchronized boolean hasInFlightPayment() {
        return inFlightPaymentRef != null;
    }

    /**
     * Reserves this SipPlan for a single payment attempt identified by paymentRef.
     * Throws IllegalStateException if another payment is already in flight.
     *
     * Used by:
     * - SipExecutionEngine.executeDueSips (before calling paymentGateway.initiatePayment)
     * - SipService.payLumpSum (before calling paymentGateway.initiatePayment)
     */
    public synchronized void markPaymentInFlight(String paymentRef) {
        if (this.inFlightPaymentRef != null) {
            throw new IllegalStateException("Payment already in flight for SIP: " + sipId);
        }
        this.inFlightPaymentRef = Objects.requireNonNull(paymentRef, "paymentRef must not be null");
    }

    /**
     * Releases the in-flight lock ONLY if the stored reference matches paymentRef.
     * Checking Objects.equals prevents a stale or mismatched callback from clearing a newer payment's lock.
     *
     * Used by:
     * - SipPaymentCallbackHandler.onPaymentSuccess / onPaymentFailure (inside finally block)
     * - SipExecutionEngine.executeDueSips / SipService.payLumpSum (inside catch block on RuntimeException)
     */
    public synchronized void clearPaymentInFlight(String paymentRef) {
        if (Objects.equals(this.inFlightPaymentRef, paymentRef)) {
            this.inFlightPaymentRef = null;
        }
    }

    /** Helper that rejects null/blank strings and returns the trimmed value. */
    private static String requireNonBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value.trim();
    }
}
