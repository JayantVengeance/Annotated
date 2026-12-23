package com.phonepe.sip.calculator;

import com.phonepe.sip.model.SipPlan;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Computes the monetary amount due for a specific installment number using compound step-up growth.
 *
 * Formula:
 *   amount(n) = baseAmount * (1 + stepUpPercent / 100)^(n - 1)
 * rounded to 2 decimal places using HALF_UP.
 *
 * Used by:
 * - SipExecutionEngine.executeDueSips (calculates installmentAmount for completedInstallments + 1)
 * - TestRunner.testCatalogAndStepUpAndSchedule
 */
public class InstallmentAmountCalculator {
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final int CURRENCY_SCALE = 2;

    /**
     * Calculates the installment amount for a 1-based installment index.
     *
     * Example (SIP_M1: base=1000.00, stepUp=10%):
     *   amountForInstallment(plan, 1) -> 1000.00
     *   amountForInstallment(plan, 2) -> 1100.00
     *   amountForInstallment(plan, 3) -> 1210.00
     */
    public BigDecimal amountForInstallment(SipPlan plan, int installmentNumberOneBased) {
        // Validate inputs.
        Objects.requireNonNull(plan, "plan");
        if (installmentNumberOneBased < 1) {
            throw new IllegalArgumentException("installmentNumberOneBased must be >= 1");
        }

        // Fast path: first installment or 0% step-up returns baseAmount rounded to 2 decimals.
        if (installmentNumberOneBased == 1 || plan.getStepUpPercent().compareTo(BigDecimal.ZERO) == 0) {
            return plan.getBaseAmount().setScale(CURRENCY_SCALE, RoundingMode.HALF_UP);
        }

        // Compound growth rate: e.g., 10 / 100 = 0.10, then (1 + 0.10)^(n - 1).
        BigDecimal growthRate = plan.getStepUpPercent().divide(HUNDRED, MathContext.DECIMAL64);
        BigDecimal multiplier = BigDecimal.ONE.add(growthRate)
                .pow(installmentNumberOneBased - 1, MathContext.DECIMAL64);

        // Apply multiplier to baseAmount and round to standard currency scale (2 decimals).
        return plan.getBaseAmount()
                .multiply(multiplier)
                .setScale(CURRENCY_SCALE, RoundingMode.HALF_UP);
    }
}
