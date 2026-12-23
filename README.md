https://share.gemini.google/JIpxcbB0iqAI

Low-Level Design (LLD) & Revision Sheet
PhonePe SIP System Architecture
Package: com.phonepe.sip  |  Concurrency, Domain Invariants, UML Class Diagram & SDE-2 Interview Guide
1. System Overview & Package Layout
The SIP (Systematic Investment Plan) system models mutual fund discovery, recurring investment lifecycle management (weekly, monthly, quarterly with step-up compounding), one-time lump-sum top-ups, and thread-safe payment orchestration with immutable execution auditing.

Package	Classes / Interfaces	Core Responsibility
enums	SipFrequency, SipStatus, PaymentType, ExecutionStatus	Compile-time vocabulary locking valid frequencies, lifecycle states, payment types, and execution outcomes.
model	MutualFund, SipPlan, ExecutionRecord	Core entities: lock-free NAV catalog item, stateful SIP aggregate with single-flight guard, and immutable audit snapshot.
calculator	ScheduleCalculator, InstallmentAmountCalculator	Pure, stateless rules for anchor-day date clamping and compound step-up installment math.
repository	MutualFundRepository, SipRepository, ExecutionRepository + InMemory*	Storage abstractions backed by ConcurrentHashMap (and CopyOnWriteArrayList for per-SIP audit buckets).
payment	PaymentGateway, PaymentCallbackHandler, DiceRollPaymentGateway	Inversion-of-control boundary decoupling external debit simulation from domain settlement.
service	SipService, SipExecutionEngine, SipPaymentCallbackHandler	User-facing commands, batch execution of due plans, and callback reconciliation.
PhonePe SIP System — LLD & UML Revision Guide
Page 1 of 4
2. UML Class Diagram
SipService
+ listAllFunds(), searchAndFilterFunds()
+ createSip(), pauseSip(), unpauseSip()
+ stopSip(), payLumpSum()
+ getPortfolio(), getExecutionHistory()
SipExecutionEngine
- sipRepository, amountCalculator
- paymentGateway, callbackHandler
+ executeDueSips(LocalDate runDate)
SipPaymentCallbackHandler
- fundRepo, sipRepo, execRepo, schedCalc
+ onPaymentSuccess(...)
+ onPaymentFailure(...)
«interface»
PaymentGateway
+ initiatePayment(ref, sipId, ..., cb)
DiceRollPaymentGateway
Even roll -> success | Odd -> failure
«interface»
PaymentCallbackHandler
+ onPaymentSuccess(...)
+ onPaymentFailure(...)
InstallmentAmountCalculator
+ amountForInstallment(plan, n)
base * (1 + stepUp/100)^(n-1)
ScheduleCalculator
+ nextDateAfter(plan, dueDate)
+ nextDateOnOrAfter(plan, fromDate)
SipPlan
anchorDayOfWeek, anchorDayOfMonth
status, nextExecutionDate, inFlightPaymentRef
completedInstallments, totalInvested, totalUnits
+ recordInstallmentSuccess() / LumpSum()
+ markPaymentInFlight() / clearPaymentInFlight()
MutualFund
code, name, category (final)
currentNav: AtomicReference<BigDecimal>
+ getCurrentNav(), updateNav(newNav)
ExecutionRecord (immutable)
paymentRef, sipId, type, executionDate
amount, navAtExecution, unitsAllotted
status (SUCCESS|FAILED), failureReason
InMemory*Repository (ConcurrentHashMap)
FundRepo | SipRepo | ExecRepo (+CopyOnWriteArrayList)
Figure 1 — Core class relationships, interface implementations (dashed), and orchestration flow in com.phonepe.sip.
3. Domain State Machine & Core Invariants
Current State	Action / Event	Next State / Result	Invariant / Guard Enforced
ACTIVE	executeDueSips(runDate)	ACTIVE (advances date)	Runs only if !hasInFlightPayment() and !nextExecutionDate.isAfter(runDate).
ACTIVE	pauseSip(sipId)	PAUSED	Guarded inside synchronized (plan).
PhonePe SIP System — LLD & UML Revision Guide
Page 2 of 4
Current State	Action / Event	Next State / Result	Invariant / Guard Enforced
PAUSED	unpauseSip(sipId)	ACTIVE	Resumes recurring execution on next due run.
STOPPED	pauseSip / unpauseSip	Throws IllegalStateException	Cannot unpause a stopped SIP directly; must pay a lump sum to reinstate.
PAUSED / STOPPED	payLumpSum(...) succeeds	ACTIVE (realigned)	Adds funds/units without incrementing completedInstallments; realigns nextExecutionDate via nextDateOnOrAfter.
4. Concurrency & Thread-Safety Design
Mechanism	Where Used	Why Chosen & Exact Guarantee
AtomicReference<BigDecimal>	MutualFund.currentNav	Lock-free visibility for frequent single-field reads and idempotent last-writer-wins NAV updates.
synchronized (plan)	SipPlan, SipService, SipExecutionEngine, SipPaymentCallbackHandler	Per-plan monitor protecting multi-field invariants (completedInstallments, totalInvested, totalUnits, nextExecutionDate) and check-then-act transitions.
Single-flight lock (inFlightPaymentRef)	SipPlan + Engine / Service / Callback	Prevents overlapping gateway calls for the same plan. Cleared via Objects.equals in finally (callbacks) and catch (sync gateway throws).
ConcurrentHashMap	All 3 InMemory*Repository classes	Fine-grained bucket-level concurrency; disallows nulls; weakly consistent iterators; atomic computeIfAbsent.
CopyOnWriteArrayList	InMemoryExecutionRepository buckets	Lock-free snapshot iteration for small lists. Trade-off: O(n) copy on writes — replace with DB append-only table in production.
5. Key Algorithms & Edge Cases
Anchor Day Clamping (ScheduleCalculator): anchorDayOfMonth = startDate.getDayOfMonth() (an int 1–31 with no month memory). clampToAnchorDay applies Math.min(anchorDayOfMonth, yearMonth.lengthOfMonth()) to both MONTHLY (Jan 31 → Feb 28 → Mar 31) and QUARTERLY (Jan 31 → Apr 30 → Jul 31) schedules. Note: starting on Feb 28 anchors to day 28, not "last day of month."
Compound Step-Up Math (InstallmentAmountCalculator): amount(n) = baseAmount × (1 + stepUpPercent / 100)n−1, rounded to 2 decimal places (HALF_UP). Example: 1000.00 at 10% yields 1000.00 → 1100.00 → 1210.00.
PhonePe SIP System — LLD & UML Revision Guide
Page 3 of 4
Lock Release Before I/O (SipExecutionEngine): Acquires synchronized (plan) only to check eligibility and call markPaymentInFlight(paymentRef); releases the lock before invoking paymentGateway.initiatePayment(...).
Failure Handling (No Auto-Refund): On onPaymentFailure, balances, installment count, status, and schedule stay untouched; a FAILED audit record is saved with 0.000000 units; inFlightPaymentRef is cleared in finally.
6. SDE-2 Interview Talking Points (Production Upgrades)
Keep these 4 trade-offs ready when asked “How would you take this to production?”:
Distributed single-flight & idempotency: Replace JVM-local inFlightPaymentRef with a DB unique idempotency key / conditional update (WHERE in_flight_ref IS NULL) so multiple nodes cannot double-debit.
Batch query scalability: Replace sipRepository.findAll() in executeDueSips with a partitioned, indexed DB query (WHERE status = 'ACTIVE' AND next_execution_date <= :runDate) run daily.
Ambiguous payment reconciliation & refunds: Add a PENDING state, webhook/polling reconciliation, and refund/compensation workflows for cases where a debit succeeds after timeout or allotment fails.
Durable audit storage: Replace CopyOnWriteArrayList (O(n) writes) with an append-only transactional ledger table and an outbox pattern for downstream notifications.
