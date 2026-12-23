package com.phonepe.sip.model;

import com.phonepe.sip.enums.ExecutionStatus;
import com.phonepe.sip.enums.PaymentType;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Immutable audit log entry representing one completed or failed payment attempt for a SIP.
 *
 * Why immutable?
 * Once a payment attempt settles, its historical NAV, amount, allotted units, and outcome must never
 * change. All fields are final and there are no setters.
 *
 * Used by:
 * - SipPaymentCallbackHandler (creates and saves SUCCESS or FAILED records)
 * - InMemoryExecutionRepository (stores records grouped by sipId)
 * - SipService.getExecutionHistory (returns audit trail to callers)
 * - Main.java Step 7 (prints the audit log for SIP_M1)
 */
public class ExecutionRecord {
    /** Unique payment reference (e.g., "SIP-SIP_M1-2026-01-10-<uuid>" or "LUMP-SIP_W1-<uuid>"). */
    private final String paymentRef;

    /** ID of the SipPlan this attempt belongs to (e.g., "SIP_M1"). */
    private final String sipId;

    /** Whether this was a recurring SIP_INSTALLMENT or a manual LUMP_SUM. */
    private final PaymentType type;

    /** Date on which this payment attempt was executed. */
    private final LocalDate executionDate;

    /** Monetary amount attempted (e.g., 1000.00). */
    private final BigDecimal amount;

    /** Fund NAV snapshot captured when the callback processed this attempt. */
    private final BigDecimal navAtExecution;

    /** Number of mutual fund units allotted (0.000000 if status is FAILED). */
    private final BigDecimal unitsAllotted;

    /** Final status of this attempt (SUCCESS or FAILED). */
    private final ExecutionStatus status;

    /** Human-readable error message when FAILED; null when SUCCESS. */
    private final String failureReason;

    /**
     * Constructs an immutable ExecutionRecord.
     *
     * All fields except failureReason are required and checked with Objects.requireNonNull.
     */
    public ExecutionRecord(
            String paymentRef,
            String sipId,
            PaymentType type,
            LocalDate executionDate,
            BigDecimal amount,
            BigDecimal navAtExecution,
            BigDecimal unitsAllotted,
            ExecutionStatus status,
            String failureReason
    ) {
        // Guard every mandatory field so no corrupt/partial audit records can be created.
        this.paymentRef = Objects.requireNonNull(paymentRef, "paymentRef");
        this.sipId = Objects.requireNonNull(sipId, "sipId");
        this.type = Objects.requireNonNull(type, "type");
        this.executionDate = Objects.requireNonNull(executionDate, "executionDate");
        this.amount = Objects.requireNonNull(amount, "amount");
        this.navAtExecution = Objects.requireNonNull(navAtExecution, "navAtExecution");
        this.unitsAllotted = Objects.requireNonNull(unitsAllotted, "unitsAllotted");
        this.status = Objects.requireNonNull(status, "status");

        // failureReason is intentionally nullable for SUCCESS records.
        this.failureReason = failureReason;
    }

    public String getPaymentRef() { return paymentRef; }
    public String getSipId() { return sipId; }
    public PaymentType getType() { return type; }
    public LocalDate getExecutionDate() { return executionDate; }
    public BigDecimal getAmount() { return amount; }
    public BigDecimal getNavAtExecution() { return navAtExecution; }
    public BigDecimal getUnitsAllotted() { return unitsAllotted; }
    public ExecutionStatus getStatus() { return status; }
    public String getFailureReason() { return failureReason; }
}
