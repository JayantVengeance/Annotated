package com.phonepe.sip.enums;

/**
 * Defines how often a recurring Systematic Investment Plan (SIP) executes.
 *
 * Used by:
 * - SipPlan (stores the user's chosen frequency)
 * - ScheduleCalculator (decides whether to advance by 1 week, 1 month, or 3 months)
 * - SipService.createSip (passed in when creating a new plan)
 *
 * Example:
 *   SipFrequency.MONTHLY -> executes once every month on the plan's anchor day.
 */
public enum SipFrequency {
    /** Executes every 7 days on the same DayOfWeek as startDate (e.g., every Tuesday). */
    WEEKLY,

    /** Executes once per month on the startDate's day of month (clamped to month length, e.g., Jan 31 -> Feb 28). */
    MONTHLY,

    /** Executes once every 3 months on the startDate's day of month (e.g., Jan 10 -> Apr 10 -> Jul 10). */
    QUARTERLY
}
