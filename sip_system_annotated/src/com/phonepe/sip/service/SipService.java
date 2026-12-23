package com.phonepe.sip.service;

import com.phonepe.sip.enums.PaymentType;
import com.phonepe.sip.enums.SipFrequency;
import com.phonepe.sip.enums.SipStatus;
import com.phonepe.sip.model.ExecutionRecord;
import com.phonepe.sip.model.MutualFund;
import com.phonepe.sip.model.SipPlan;
import com.phonepe.sip.payment.PaymentCallbackHandler;
import com.phonepe.sip.payment.PaymentGateway;
import com.phonepe.sip.repository.ExecutionRepository;
import com.phonepe.sip.repository.MutualFundRepository;
import com.phonepe.sip.repository.SipRepository;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * User-facing facade handling catalog browsing, SIP lifecycle commands (create/pause/unpause/stop),
 * manual lump-sum payments, and read queries (portfolio & execution history).
 */
public class SipService {
    private final MutualFundRepository fundRepository;
    private final SipRepository sipRepository;
    private final ExecutionRepository executionRepository;
    private final PaymentGateway paymentGateway;
    private final PaymentCallbackHandler callbackHandler;

    public SipService(
            MutualFundRepository fundRepository,
            SipRepository sipRepository,
            ExecutionRepository executionRepository,
            PaymentGateway paymentGateway,
            PaymentCallbackHandler callbackHandler
    ) {
        this.fundRepository = Objects.requireNonNull(fundRepository, "fundRepository");
        this.sipRepository = Objects.requireNonNull(sipRepository, "sipRepository");
        this.executionRepository = Objects.requireNonNull(executionRepository, "executionRepository");
        this.paymentGateway = Objects.requireNonNull(paymentGateway, "paymentGateway");
        this.callbackHandler = Objects.requireNonNull(callbackHandler, "callbackHandler");
    }

    /** Returns every mutual fund in the catalog. */
    public List<MutualFund> listAllFunds() {
        return fundRepository.findAll();
    }

    /**
     * Filters funds by optional category (exact case-insensitive match) and optional query
     * (substring match on code or name, case-insensitive).
     *
     * Example (Main.java Step 1):
     *   sipService.searchAndFilterFunds("Growth", "EQUITY") -> returns [MF_BLUECHIP].
     */
    public List<MutualFund> searchAndFilterFunds(String query, String category) {
        String normalizedQuery = (query == null) ? "" : query.trim().toLowerCase(Locale.ROOT);
        String normalizedCategory = (category == null || category.isBlank())
                ? null
                : category.trim().toUpperCase(Locale.ROOT);

        return fundRepository.findAll().stream()
                .filter(fund -> normalizedCategory == null || fund.getCategory().equalsIgnoreCase(normalizedCategory))
                .filter(fund -> normalizedQuery.isEmpty()
                        || fund.getCode().toLowerCase(Locale.ROOT).contains(normalizedQuery)
                        || fund.getName().toLowerCase(Locale.ROOT).contains(normalizedQuery))
                .toList();
    }

    /**
     * Validates uniqueness of sipId and existence of fundCode, then creates and saves a new ACTIVE SipPlan.
     */
    public SipPlan createSip(
            String sipId,
            String userId,
            String fundCode,
            SipFrequency frequency,
            BigDecimal baseAmount,
            BigDecimal stepUpPercent,
            LocalDate startDate
    ) {
        if (sipRepository.findById(sipId).isPresent()) {
            throw new IllegalArgumentException("SIP already exists with id: " + sipId);
        }
        fundRepository.findByCode(fundCode)
                .orElseThrow(() -> new IllegalArgumentException("Unknown mutual fund code: " + fundCode));

        SipPlan plan = new SipPlan(sipId, userId, fundCode, frequency, baseAmount, stepUpPercent, startDate);
        sipRepository.save(plan);
        return plan;
    }

    /**
     * Pauses an ACTIVE SIP so SipExecutionEngine skips it.
     * Throws IllegalStateException if the plan is already STOPPED.
     */
    public void pauseSip(String sipId) {
        SipPlan plan = getSipOrThrow(sipId);
        synchronized (plan) {
            if (plan.getStatus() == SipStatus.STOPPED) {
                throw new IllegalStateException("Cannot pause a STOPPED SIP: " + sipId);
            }
            plan.setStatus(SipStatus.PAUSED);
        }
    }

    /**
     * Resumes a PAUSED SIP back to ACTIVE.
     * Throws IllegalStateException if STOPPED (design rule: STOPPED requires a lump sum to reinstate).
     */
    public void unpauseSip(String sipId) {
        SipPlan plan = getSipOrThrow(sipId);
        synchronized (plan) {
            if (plan.getStatus() == SipStatus.STOPPED) {
                throw new IllegalStateException("STOPPED SIP cannot be unpaused directly; pay a lump sum to reinstate: " + sipId);
            }
            plan.setStatus(SipStatus.ACTIVE);
        }
    }

    /** Permanently stops recurring runs for the SIP until reinstated by a lump-sum payment. */
    public void stopSip(String sipId) {
        SipPlan plan = getSipOrThrow(sipId);
        synchronized (plan) {
            plan.setStatus(SipStatus.STOPPED);
        }
    }

    /**
     * Initiates a manual one-time LUMP_SUM payment for a SIP (allowed on ACTIVE, PAUSED, or STOPPED plans).
     * On success, SipPaymentCallbackHandler reinstates the plan to ACTIVE and realigns nextExecutionDate.
     *
     * Example (Main.java Step 6):
     *   sipService.payLumpSum("SIP_W1", new BigDecimal("2500.00"), LocalDate.of(2026, 1, 22));
     */
    public void payLumpSum(String sipId, BigDecimal amount, LocalDate paymentDate) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Lump sum amount must be > 0");
        }
        Objects.requireNonNull(paymentDate, "paymentDate");

        SipPlan plan = getSipOrThrow(sipId);
        BigDecimal scaledAmount = amount.setScale(2, RoundingMode.HALF_UP);
        String paymentRef = "LUMP-" + plan.getSipId() + "-" + UUID.randomUUID();

        // Reserve single-flight lock before calling the gateway (throws IllegalStateException if already in flight).
        synchronized (plan) {
            plan.markPaymentInFlight(paymentRef);
        }

        try {
            paymentGateway.initiatePayment(
                    paymentRef,
                    plan.getSipId(),
                    plan.getUserId(),
                    PaymentType.LUMP_SUM,
                    paymentDate,
                    scaledAmount,
                    callbackHandler
            );
        } catch (RuntimeException ex) {
            // Release lock if gateway invocation fails synchronously.
            synchronized (plan) {
                plan.clearPaymentInFlight(paymentRef);
            }
            throw ex;
        }
    }

    /** Returns all SipPlans owned by userId. */
    public List<SipPlan> getPortfolio(String userId) {
        if (userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("userId must not be blank");
        }
        return sipRepository.findByUserId(userId);
    }

    /** Returns the full ExecutionRecord audit log for sipId after verifying the SIP exists. */
    public List<ExecutionRecord> getExecutionHistory(String sipId) {
        getSipOrThrow(sipId);
        return executionRepository.findBySipId(sipId);
    }

    /** Helper that resolves a SipPlan or throws IllegalArgumentException. */
    private SipPlan getSipOrThrow(String sipId) {
        return sipRepository.findById(sipId)
                .orElseThrow(() -> new IllegalArgumentException("SIP not found: " + sipId));
    }
}
