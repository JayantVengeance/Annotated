package com.phonepe.sip;

import com.phonepe.sip.calculator.InstallmentAmountCalculator;
import com.phonepe.sip.calculator.ScheduleCalculator;
import com.phonepe.sip.enums.SipFrequency;
import com.phonepe.sip.model.ExecutionRecord;
import com.phonepe.sip.model.MutualFund;
import com.phonepe.sip.model.SipPlan;
import com.phonepe.sip.payment.DiceRollPaymentGateway;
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

/**
 * Composition root and end-to-end demo driver for the PhonePe SIP system.
 * Wires all concrete repositories, calculators, gateway, callback handler, and services,
 * then executes a 7-step simulation covering every core feature.
 */
public class Main {

    /**
     * Entry point running the 7-step SIP walkthrough.
     */
    public static void main(String[] args) {
        // --- 1. Instantiate storage, calculators, and simulated payment gateway ---
        MutualFundRepository fundRepository = new InMemoryMutualFundRepository();
        SipRepository sipRepository = new InMemorySipRepository();
        ExecutionRepository executionRepository = new InMemoryExecutionRepository();

        ScheduleCalculator scheduleCalculator = new ScheduleCalculator();
        InstallmentAmountCalculator amountCalculator = new InstallmentAmountCalculator();
        PaymentGateway paymentGateway = new DiceRollPaymentGateway();

        // --- 2. Wire the service layer via constructor dependency injection ---
        PaymentCallbackHandler callbackHandler = new SipPaymentCallbackHandler(
                fundRepository,
                sipRepository,
                executionRepository,
                scheduleCalculator
        );
        SipService sipService = new SipService(
                fundRepository,
                sipRepository,
                executionRepository,
                paymentGateway,
                callbackHandler
        );
        SipExecutionEngine executionEngine = new SipExecutionEngine(
                sipRepository,
                amountCalculator,
                paymentGateway,
                callbackHandler
        );

        // --- Step 1: Seed catalog and demonstrate list + search/filter ---
        seedMutualFunds(fundRepository);

        System.out.println("=== 1. Available Mutual Funds ===");
        sipService.listAllFunds().forEach(Main::printFund);

        System.out.println("\n=== Filtered EQUITY Funds matching 'Growth' ===");
        sipService.searchAndFilterFunds("Growth", "EQUITY").forEach(Main::printFund);

        // --- Step 2: Create a Monthly (10% step-up) and Weekly (0% step-up) SIP, then run 2026-01-10 ---
        String userId = "USER_101";
        sipService.createSip(
                "SIP_M1",
                userId,
                "MF_BLUECHIP",
                SipFrequency.MONTHLY,
                new BigDecimal("1000.00"),
                new BigDecimal("10"),
                LocalDate.of(2026, 1, 10)
        );
        sipService.createSip(
                "SIP_W1",
                userId,
                "MF_LIQUID",
                SipFrequency.WEEKLY,
                new BigDecimal("500.00"),
                BigDecimal.ZERO,
                LocalDate.of(2026, 1, 13)
        );

        System.out.println("\n=== 2. Run on 2026-01-10 (SIP_M1 due at NAV 50.00) ===");
        executionEngine.executeDueSips(LocalDate.of(2026, 1, 10));
        printPortfolio(sipService, userId);

        // --- Step 3: Update NAVs and run 2026-01-13 (SIP_W1 executes at updated NAV 102.50) ---
        fundRepository.findByCode("MF_BLUECHIP").ifPresent(f -> f.updateNav(new BigDecimal("55.00")));
        fundRepository.findByCode("MF_LIQUID").ifPresent(f -> f.updateNav(new BigDecimal("102.50")));

        System.out.println("\n=== 3. Run on 2026-01-13 (SIP_W1 due at NAV 102.50) ===");
        executionEngine.executeDueSips(LocalDate.of(2026, 1, 13));
        printPortfolio(sipService, userId);

        // --- Step 4: Pause SIP_M1 and verify it is skipped on 2026-02-10 ---
        System.out.println("\n=== 4. Pausing SIP_M1 & Running on 2026-02-10 (Should Skip) ===");
        sipService.pauseSip("SIP_M1");
        executionEngine.executeDueSips(LocalDate.of(2026, 2, 10));
        printPortfolio(sipService, userId);

        // --- Step 5: Unpause SIP_M1 and re-run 2026-02-10 ---
        System.out.println("\n=== 5. Unpausing SIP_M1 & Running on 2026-02-10 ===");
        sipService.unpauseSip("SIP_M1");
        executionEngine.executeDueSips(LocalDate.of(2026, 2, 10));
        printPortfolio(sipService, userId);

        // --- Step 6: Stop SIP_W1, then pay a Lump Sum of 2500.00 to demonstrate reinstatement ---
        System.out.println("\n=== 6. Stopping SIP_W1 & Paying Lump Sum of 2500.00 on 2026-01-22 ===");
        sipService.stopSip("SIP_W1");
        sipService.payLumpSum("SIP_W1", new BigDecimal("2500.00"), LocalDate.of(2026, 1, 22));
        printPortfolio(sipService, userId);

        // --- Step 7: Print full execution audit history for SIP_M1 ---
        System.out.println("\n=== 7. Execution Audit Log for SIP_M1 ===");
        sipService.getExecutionHistory("SIP_M1").forEach(Main::printExecution);
    }

    /** Seeds three sample mutual funds (2 EQUITY, 1 DEBT). */
    private static void seedMutualFunds(MutualFundRepository fundRepository) {
        fundRepository.save(new MutualFund("MF_BLUECHIP", "PhonePe Bluechip Growth", "EQUITY", new BigDecimal("50.00")));
        fundRepository.save(new MutualFund("MF_FLEXICAP", "PhonePe FlexiCap Value", "EQUITY", new BigDecimal("80.00")));
        fundRepository.save(new MutualFund("MF_LIQUID", "PhonePe Liquid Overnight", "DEBT", new BigDecimal("100.00")));
    }

    /** Prints a single mutual fund summary row. */
    private static void printFund(MutualFund fund) {
        System.out.printf(" %s | %s | %s | NAV: %s%n",
                fund.getCode(), fund.getName(), fund.getCategory(), fund.getCurrentNav());
    }

    /** Prints all SipPlans belonging to userId. */
    private static void printPortfolio(SipService sipService, String userId) {
        List<SipPlan> plans = sipService.getPortfolio(userId);
        for (SipPlan p : plans) {
            System.out.printf(" %s [Fund=%s, Freq=%s, Status=%s, NextDate=%s, Done=%d, Invested=%s, Units=%s]%n",
                    p.getSipId(), p.getFundCode(), p.getFrequency(), p.getStatus(),
                    p.getNextExecutionDate(), p.getCompletedInstallments(),
                    p.getTotalInvested(), p.getTotalUnits());
        }
    }

    /** Prints a single ExecutionRecord audit row. */
    private static void printExecution(ExecutionRecord r) {
        System.out.printf(" %s | Type=%s | Date=%s | Amt=%s | NAV=%s | Units=%s | Status=%s | Reason=%s%n",
                r.getPaymentRef(), r.getType(), r.getExecutionDate(), r.getAmount(),
                r.getNavAtExecution(), r.getUnitsAllotted(), r.getStatus(), r.getFailureReason());
    }
}
