package com.phonepe.sip.calculator;

import com.phonepe.sip.model.SipPlan;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Objects;

/**
 * Pure date-calculation helper for computing the next due date of a SipPlan.
 *
 * Key concept — "Anchor Day Clamping":
 * If a monthly SIP starts on Jan 31, calling plusMonths(1) yields Feb 28. Calling plusMonths(1) again
 * naively would yield Mar 28 (date drift!). By clamping every target month to plan.getAnchorDayOfMonth()
 * (31), we correctly get: Jan 31 -> Feb 28 -> Mar 31.
 *
 * Used by:
 * - SipPaymentCallbackHandler.onPaymentSuccess (nextDateAfter for installments, nextDateOnOrAfter for lump sums)
 * - TestRunner.testCatalogAndStepUpAndSchedule
 */
public class ScheduleCalculator {

    /**
     * Advances from currentDueDate to the strictly following scheduled execution date.
     *
     * Example:
     *   MONTHLY plan starting 2026-01-31 -> nextDateAfter(plan, 2026-01-31) returns 2026-02-28.
     */
    public LocalDate nextDateAfter(SipPlan plan, LocalDate currentDueDate) {
        Objects.requireNonNull(plan, "plan");
        Objects.requireNonNull(currentDueDate, "currentDueDate");

        // Advance according to the plan's frequency while preserving anchorDayOfMonth.
        return switch (plan.getFrequency()) {
            case WEEKLY -> currentDueDate.plusWeeks(1);
            case MONTHLY -> clampToAnchorDay(currentDueDate.plusMonths(1), plan.getAnchorDayOfMonth());
            case QUARTERLY -> clampToAnchorDay(currentDueDate.plusMonths(3), plan.getAnchorDayOfMonth());
        };
    }

    /**
     * Finds the earliest valid schedule-grid date that is ON or AFTER fromDate.
     *
     * Used when a LUMP_SUM payment reinstates/realigns a SIP so the next recurring run snaps cleanly
     * back onto the user's original day-of-week or day-of-month schedule.
     *
     * Example (Main.java Step 6):
     *   SIP_W1 is WEEKLY starting Tuesday 2026-01-13.
     *   Lump sum paid on Thursday 2026-01-22 -> nextDateOnOrAfter returns Tuesday 2026-01-27.
     */
    public LocalDate nextDateOnOrAfter(SipPlan plan, LocalDate fromDate) {
        Objects.requireNonNull(plan, "plan");
        Objects.requireNonNull(fromDate, "fromDate");

        return switch (plan.getFrequency()) {
            case WEEKLY -> {
                // Compute how many days forward to reach anchorDayOfWeek (0..6).
                int dayDelta = plan.getAnchorDayOfWeek().getValue() - fromDate.getDayOfWeek().getValue();
                if (dayDelta < 0) {
                    dayDelta += 7;
                }
                yield fromDate.plusDays(dayDelta);
            }
            case MONTHLY -> {
                // Try the anchor day in fromDate's month; if already passed, move to next month.
                LocalDate candidate = clampToAnchorDay(fromDate, plan.getAnchorDayOfMonth());
                yield candidate.isBefore(fromDate)
                        ? clampToAnchorDay(fromDate.plusMonths(1), plan.getAnchorDayOfMonth())
                        : candidate;
            }
            case QUARTERLY -> {
                // Step forward quarter-by-quarter from startDate until candidate >= fromDate.
                LocalDate candidate = plan.getStartDate();
                int quarterStep = 0;
                while (candidate.isBefore(fromDate)) {
                    quarterStep++;
                    candidate = clampToAnchorDay(
                            plan.getStartDate().plusMonths(quarterStep * 3L),
                            plan.getAnchorDayOfMonth()
                    );
                }
                yield candidate;
            }
        };
    }

    /**
     * Clamps anchorDayOfMonth to the last valid day of targetMonthDate's month.
     *
     * Example:
     *   clampToAnchorDay(2026-02-01, 31) -> 2026-02-28 (2026 is not a leap year).
     */
    private LocalDate clampToAnchorDay(LocalDate targetMonthDate, int anchorDayOfMonth) {
        YearMonth yearMonth = YearMonth.from(targetMonthDate);
        int clampedDay = Math.min(anchorDayOfMonth, yearMonth.lengthOfMonth());
        return yearMonth.atDay(clampedDay);
    }
}
