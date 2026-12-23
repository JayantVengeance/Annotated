package com.phonepe.sip;

import com.phonepe.sip.calculator.InstallmentAmountCalculator;
import com.phonepe.sip.calculator.ScheduleCalculator;
import com.phonepe.sip.enums.ExecutionStatus;
import com.phonepe.sip.enums.PaymentType;
import com.phonepe.sip.enums.SipFrequency;
import com.phonepe.sip.enums.SipStatus;
import com.phonepe.sip.model.ExecutionRecord;
import com.phonepe.sip.model.MutualFund;
import com.phonepe.sip.model.SipPlan;
import com.phonepe.sip.payment.PaymentCallbackHandler;
import com.phonepe.sip.payment.PaymentGateway;
import com.phonepe.sip.repository.ExecutionRepository;
import com.phonepe.sip.repository.InMemoryExecutionRepository;
import com.phonepe.sip.repository.InMemoryMutualFundRepository;
import com.phonepe.sip.repository.InMemorySipRepository;
import com.phonepe.sip.repository.MutualFundRepository;
import com.phonepe.sip.repository.SipRepository;
import com.phonepe.sip.service.SipExecutionEngine;
import com.phonepe.sip.service.SipPaymentCallbackHandler;
import com.phonepe.sip.service.SipService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Self-contained assertion test suite (run with `java -ea com.phonepe.sip.TestRunner`).
 * Verifies catalog filtering, month-end scheduling, step-up math, negative validations,
 * lump-sum reinstatement, and concurrent execution safety.
 */
public class TestRunner {

    /** Runs all test groups and prints confirmation on success. */
    public static void main(String[] args) throws Exception {
        testCatalogAndStepUpAndSchedule();
        testNegativeValidations();
        testEndToEndFlowsAndConcurrency();
        System.out.println("ALL ASSERTION TESTS PASSED!");
    }

    /**
     * Verifies fund listing/filtering, month-end anchor day clamping (Jan 31 -> Feb 28 -> Mar 31),
     * and compound step-up installment calculation (1000.00 -> 1100.00).
     */
    private static void testCatalogAndStepUpAndSchedule() {
        MutualFundRepository fundRepo = new InMemoryMutualFundRepository();
        SipRepository sipRepo = new InMemorySipRepository();
        ExecutionRepository execRepo = new InMemoryExecutionRepository();
        ScheduleCalculator scheduleCalc = new ScheduleCalculator();
        InstallmentAmountCalculator amountCalc = new InstallmentAmountCalculator();
        StubGateway gateway = new StubGateway();
        PaymentCallbackHandler cb = new SipPaymentCallbackHandler(fundRepo, sipRepo, execRepo, scheduleCalc);
        SipService service = new SipService(fundRepo, sipRepo, execRepo, gateway, cb);

        fundRepo.save(new MutualFund("MF_EQ", "Alpha Equity Growth", "EQUITY", new BigDecimal("50.00")));
        fundRepo.save(new MutualFund("MF_DB", "Safe Debt Liquid", "DEBT", new BigDecimal("100.00")));

        assert service.listAllFunds().size() == 2;
        assert service.searchAndFilterFunds("growth", "EQUITY").size() == 1;

        SipPlan jan31 = new SipPlan("S_JAN31", "U1", "MF_EQ", SipFrequency.MONTHLY,
                new BigDecimal("1000.00"), new BigDecimal("10"), LocalDate.of(2026, 1, 31));
        LocalDate feb = scheduleCalc.nextDateAfter(jan31, LocalDate.of(2026, 1, 31));
        assert feb.equals(LocalDate.of(2026, 2, 28)) : "Expected Feb 28, got " + feb;
        LocalDate mar = scheduleCalc.nextDateAfter(jan31, feb);
        assert mar.equals(LocalDate.of(2026, 3, 31)) : "Expected Mar 31, got " + mar;

        assert amountCalc.amountForInstallment(jan31, 1).compareTo(new BigDecimal("1000.00")) == 0;
        assert amountCalc.amountForInstallment(jan31, 2).compareTo(new BigDecimal("1100.00")) == 0;
    }

    /**
     * Verifies all guardrails throw the expected exception types:
     * - Duplicate sipId, unknown fundCode, zero lump sum -> IllegalArgumentException
     * - Pausing or unpausing a STOPPED SIP -> IllegalStateException
     */
    private static void testNegativeValidations() {
        MutualFundRepository fundRepo = new InMemoryMutualFundRepository();
        SipRepository sipRepo = new InMemorySipRepository();
        ExecutionRepository execRepo = new InMemoryExecutionRepository();
        ScheduleCalculator scheduleCalc = new ScheduleCalculator();
        StubGateway gateway = new StubGateway();
        PaymentCallbackHandler cb = new SipPaymentCallbackHandler(fundRepo, sipRepo, execRepo, scheduleCalc);
        SipService service = new SipService(fundRepo, sipRepo, execRepo, gateway, cb);

        fundRepo.save(new MutualFund("MF_EQ", "Alpha Equity", "EQUITY", new BigDecimal("50.00")));
        service.createSip("S1", "U1", "MF_EQ", SipFrequency.MONTHLY,
                new BigDecimal("1000"), BigDecimal.ZERO, LocalDate.of(2026, 1, 10));

        assertThrows(() -> service.createSip("S1", "U1", "MF_EQ", SipFrequency.MONTHLY,
                new BigDecimal("1000"), BigDecimal.ZERO, LocalDate.of(2026, 1, 10)), IllegalArgumentException.class);
        assertThrows(() -> service.createSip("S2", "U1", "BAD_FUND", SipFrequency.MONTHLY,
                new BigDecimal("1000"), BigDecimal.ZERO, LocalDate.of(2026, 1, 10)), IllegalArgumentException.class);
        assertThrows(() -> service.payLumpSum("S1", BigDecimal.ZERO, LocalDate.of(2026, 1, 15)), IllegalArgumentException.class);

        service.stopSip("S1");
        assertThrows(() -> service.pauseSip("S1"), IllegalStateException.class);
        assertThrows(() -> service.unpauseSip("S1"), IllegalStateException.class);
    }

    /**
     * Exercises failed vs. succeeded payments, PAUSED skipping, STOPPED -> ACTIVE reinstatement
     * via lump sum, and 4 concurrent threads invoking executeDueSips simultaneously.
     */
    private static void testEndToEndFlowsAndConcurrency() throws Exception {
        MutualFundRepository fundRepo = new InMemoryMutualFundRepository();
        SipRepository sipRepo = new InMemorySipRepository();
        ExecutionRepository execRepo = new InMemoryExecutionRepository();
        ScheduleCalculator scheduleCalc = new ScheduleCalculator();
        InstallmentAmountCalculator amountCalc = new InstallmentAmountCalculator();
        StubGateway gateway = new StubGateway();
        PaymentCallbackHandler cb = new SipPaymentCallbackHandler(fundRepo, sipRepo, execRepo, scheduleCalc);
        SipService service = new SipService(fundRepo, sipRepo, execRepo, gateway, cb);
        SipExecutionEngine engine = new SipExecutionEngine(sipRepo, amountCalc, gateway, cb);

        fundRepo.save(new MutualFund("MF_EQ", "Alpha Equity", "EQUITY", new BigDecimal("50.00")));
        SipPlan plan = service.createSip("S1", "U1", "MF_EQ", SipFrequency.MONTHLY,
                new BigDecimal("1000.00"), new BigDecimal("10"), LocalDate.of(2026, 1, 10));

        // First attempt fails -> status stays ACTIVE, completedInstallments remains 0.
        gateway.succeed.set(false);
        engine.executeDueSips(LocalDate.of(2026, 1, 10));
        assert plan.getCompletedInstallments() == 0;
        assert plan.getTotalInvested().compareTo(BigDecimal.ZERO) == 0;

        // Second attempt succeeds -> completedInstallments = 1, nextExecutionDate = 2026-02-10.
        gateway.succeed.set(true);
        engine.executeDueSips(LocalDate.of(2026, 1, 10));
        assert plan.getCompletedInstallments() == 1;
        assert plan.getNextExecutionDate().equals(LocalDate.of(2026, 2, 10));

        // Pause -> 2026-02-10 run should skip.
        service.pauseSip("S1");
        engine.executeDueSips(LocalDate.of(2026, 2, 10));
        assert plan.getCompletedInstallments() == 1;

        // Stop + Lump Sum -> reinstates to ACTIVE and realigns nextExecutionDate.
        service.stopSip("S1");
        service.payLumpSum("S1", new BigDecimal("2000.00"), LocalDate.of(2026, 1, 20));
        assert plan.getStatus() == SipStatus.ACTIVE;

        // Concurrent execution: 4 threads trigger executeDueSips for the same date.
        ExecutorService pool = Executors.newFixedThreadPool(4);
        List<Callable<Void>> tasks = List.of(
                () -> { engine.executeDueSips(LocalDate.of(2026, 2, 10)); return null; },
                () -> { engine.executeDueSips(LocalDate.of(2026, 2, 10)); return null; },
                () -> { engine.executeDueSips(LocalDate.of(2026, 2, 10)); return null; },
                () -> { engine.executeDueSips(LocalDate.of(2026, 2, 10)); return null; }
        );
        for (Future<Void> f : pool.invokeAll(tasks)) {
            f.get();
        }
        pool.shutdown();

        List<ExecutionRecord> history = service.getExecutionHistory("S1");
        long failedCount = history.stream().filter(r -> r.getStatus() == ExecutionStatus.FAILED).count();
        assert failedCount == 1;
        assert plan.getCompletedInstallments() <= 3;
    }

    /** Helper assertion verifying that action throws expectedType. */
    private static void assertThrows(Runnable action, Class<? extends Throwable> expectedType) {
        try {
            action.run();
        } catch (Throwable t) {
            if (expectedType.isInstance(t)) {
                return;
            }
            throw new AssertionError("Expected " + expectedType.getSimpleName() + " but got " + t, t);
        }
        throw new AssertionError("Expected " + expectedType.getSimpleName() + " but nothing was thrown");
    }

    /** Deterministic PaymentGateway test double controlled by an AtomicBoolean flag. */
    private static class StubGateway implements PaymentGateway {
        final AtomicBoolean succeed = new AtomicBoolean(true);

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
            if (succeed.get()) {
                callbackHandler.onPaymentSuccess(paymentRef, sipId, type, executionDate, amount);
            } else {
                callbackHandler.onPaymentFailure(paymentRef, sipId, type, executionDate, amount, "stub decline");
            }
        }
    }
}
