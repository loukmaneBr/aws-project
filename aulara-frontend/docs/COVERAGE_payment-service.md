# Coverage: payment-service (8085) — API → Frontend

**First generated:** 2026-10-04. **Updated after "fix all miss":** 2026-10-04. **Backend:** the zip (`aulara-main (5).zip`), live in Docker, plus two small edits of mine that you approved (session-service attendance clock, and subscription-service plan reads, §4.1). `GET http://localhost:8085/v3/api-docs` returns 20 endpoints; 2 are internal (`/internal/export`, `/internal/purge`) and are skipped, leaving **18**. **"Who can call it" comes from the zip's controller and service source and every row was checked live through the gateway as each demo role** (§5) — not from `docs/API_PERMISSIONS.md`, which still describes my earlier Phase L backend. **No change was made to payment-service itself.**

The capability model is **on** in this deployment (`aulara.rbac.capabilities`), so for the surfaces marked "staff-or" the caller must hold the capability; OWNER and ORG_ADMIN hold every capability implicitly. Demo desk accounts: the branch manager and front desk both hold `RECORD_PAYMENT` and `VIEW_FINANCE`.

Words used: a **charge** is what a student owes; a **payment** is money received (always recorded against a subscription); a payment is **allocated** to charges automatically; a **balance** is derived (charges − allocations); a **receipt** is an immutable proof of one payment.

---

## 1. Coverage table

| Method | Path | Who can call it (zip) | `api/*.js` function | Screen(s) | Gated correctly in UI? | Status |
|---|---|---|---|---|---|---|
| POST | /api/payments | cap `RECORD_PAYMENT`; needs `subscriptionId`; optional `Idempotency-Key`; refuses a future `paidAt` | `recordPayment` (now sends an `Idempotency-Key`) | Fees → student → Record payment, then an "Issue receipt?" prompt | yes; **works for the desk now** (§4.1) | DONE |
| GET | /api/payments | cap `VIEW_FINANCE`; `studentId, from, to`, paged | `listPayments` | Fees → student → Payments; Fees → **Payments** tab (by month) | yes (`VIEW_FINANCE`) | DONE |
| GET | /api/payments/{id} | cap `VIEW_FINANCE` | — | — | n/a | N/A (a list row carries the same fields) |
| GET | /api/payments/summary | cap `VIEW_FINANCE`; `month` | `getPaymentSummary` | Fees → Payments tab: "Collected in <month>: X · N payments" | yes | DONE |
| POST | /api/charges | staff-or `RECORD_PAYMENT`; optional discount, currency, branch | `createCharge` | Fees → student → New charge (**with discount amount and reason**) | yes | DONE (currency and branch not offered) |
| GET | /api/charges | staff-or `VIEW_FINANCE`; `status`, `overdue`, paged; without a student only the 1,000 oldest-due | `listCharges` | Fees → **Charges** tab (by state, default Overdue; a note appears at the 1,000 limit) | yes | DONE |
| GET | /api/charges/{id} | staff-or `VIEW_FINANCE` | — | — | n/a | N/A (the balance carries the same fields) |
| POST | /api/charges/{id}/void | **Admin only** | `voidCharge` | Fees → student → Void (reason required) | yes | DONE |
| POST | /api/charges/{id}/allocations | **Admin only**: put part of a payment on a charge | `allocatePayment` | Fees → student → charge → **Put on this charge** (pick a payment, an amount; the server's reason is shown if it refuses) | yes (OWNER/ORG_ADMIN, open charges only) | DONE |
| POST | /api/charges/installment-plan | staff-or `RECORD_PAYMENT` | `createInstallmentPlan` | Fees → student → **Installment plan** (total, count, first due date, weekly/monthly, with a preview of the split) | yes | DONE |
| GET | /api/receivables/students/{id}/balance | staff-or `VIEW_FINANCE` | `getStudentBalance` | Fees → student: charges now show gross, discount, paid and left, installment number, void reason | yes | DONE |
| GET | /api/receivables/students/{id}/family-balance | staff with `VIEW_FINANCE`, or the student, or a guardian (reason-free subset) | `getFamilyBalance` | **Payments** page for student and parent (one block per child) | yes | DONE |
| GET | /api/receivables/debtors | staff-or `VIEW_FINANCE` (unpaged) | — | — | n/a | N/A (superseded by `/api/finance/debtors`) |
| POST | /api/receipts | staff-or `RECORD_PAYMENT`; idempotent | `issueReceipt` | Payments lists → **Receipt**; after recording a payment (asks first) | yes | DONE |
| GET | /api/receipts/{id} | staff holding `RECORD_PAYMENT` or `VIEW_FINANCE`, or the student/guardian it belongs to | `getReceipt` | Receipt dialog (number, student, amount, method, date, the charges it covered, credit; **Print** prints only the receipt) | yes. A family can read one by id but has no way to learn the id (§4.3) | DONE |
| GET | /api/finance/summary | **Admin only** | `getFinanceSummary` | Fees → top of page: **month picker**, collected, outstanding, **three aging bands**, **by campus** when there are campus figures | yes (OWNER/ORG_ADMIN) | DONE |
| GET | /api/finance/debtors | staff-or `VIEW_FINANCE`; `branchId`, `minOutstanding`, paged | `getDebtors` | Fees → Who owes money (**paged, "owing at least"** filter) | yes | DONE (the campus filter is not offered) |
| GET | /api/finance/audit | **Admin only** | `listFinanceAudit` | Fees → **History** tab (`AuditTrail`) | yes (OWNER/ORG_ADMIN) | DONE |

**Totals (18):** **15 DONE, 3 N/A.** No MISSING, MOCK, WRONG GATE or SHAPE MISMATCH. The student/parent **Payments** page is now real and the fake "Pay now" is gone.

---

## 2. Request/response shape check

Compared field by field with the live OpenAPI schemas, including everything added this round.

- **`recordPayment`** `{subscriptionId, studentId, amount, method, paidAt}` = `RecordPaymentRequest`, now with the `Idempotency-Key` header (one key per payment being entered, kept across a retry and replaced after success; the browser preflight passes, §5). Unsent optional: `branchId`.
- **`createCharge`** `{studentId, type, amount, dueDate, discountAmount?, discountReason?}` = `CreateChargeRequest`. Unsent optionals: `currency`, `branchId`. The form refuses a discount above the amount, as the server does.
- **`createInstallmentPlan`** `{studentId, type, totalAmount, installmentCount, firstDueDate, cadence}` = `CreateInstallmentPlanRequest`; the form asks for at least 2 installments (the schema allows 1, which is just a charge) and previews the split the server makes (the last installment takes the rounding remainder). Unsent optionals: `currency`, `branchId`.
- **`ChargeResponse`** now read in full: `type, dueDate, amount, discountAmount, discountReason, payable, currency, status, covered, outstanding, voidReason, installmentNumber`. `status` `OPEN | PARTIAL | PAID | OVERDUE | VOID` fully labelled.
- **`StudentBalanceResponse`**, **`FamilyBalanceResponse {studentId, currency, totalOutstanding, creditOnAccount, items[{type, amount, dueDate, status, outstanding}]}`**, **`PaymentResponse`**, **`PaymentSummaryResponse {month, totalCollected, paymentCount}`**, **`ReceiptResponse {id, number, paymentId, studentId, amount, branchId, issuedAt, snapshot{payment, allocations[], allocatedTotal, unallocatedCredit}}`**, **`AllocateRequest {paymentId, amount}`**, **`DebtorResponse`**, **`AuditPage`**: all read as defined.
- **`FinanceSummaryResponse`** now read as `period, currency, collected, outstanding, aging{days0to30, days31to60, days61plus}, collectedByBranch[], outstandingByBranch[]`; the `period` parameter is sent from the month picker.
- **A formatting fix (app-wide):** currency used to be rounded to whole units everywhere, so a charge of 66.66 showed as "DZD 67" and a 200 plan in three read 67 + 67 + 67. `formatCurrency` now shows cents when there are some (`DZD 66.66`) and stays whole otherwise (`DZD 15,000`). Whole amounts anywhere in the app look exactly as before; any screen that displays a computed average will now show up to two decimals.

---

## 3. Per role: should vs. does (after the fixes)

| Role | Should be able to do (zip, live-checked) | UI now offers |
|---|---|---|
| **OWNER / ORG_ADMIN** | Record payments; raise charges (with discount) and installment plans; issue and print receipts; void a charge; override an allocation; read payments, charges, balances, debtors; the summary; the audit. | **All of it.** Fees page with the monthly summary, tabs Who owes money · Charges · Payments · History, and per student: balance with full charge detail, plan, payments with receipts, New charge, Installment plan, Record payment, Put on this charge, Void. |
| **BRANCH_MANAGER / STAFF** (`RECORD_PAYMENT` + `VIEW_FINANCE`) | Record payments, raise charges and installment plans, issue and read receipts; read payments, charges, balances, debtors and the month's payments total. Refused: void, allocation override, the finance summary, the audit. | The same minus the four admin-only things: tabs Who owes money · Charges · Payments, per-student balance, payments and receipts, New charge, Installment plan, **Record payment (now works)**. Student names show as numbers (reading a person is admin-only). |
| **TEACHER** | Nothing here. | Nothing, correctly. |
| **PARENT** | Their child's family balance; a receipt of their child's payment (by id). | **Payments** page: one block per child with the balance due, credit, and each charge (type, due date, amount, what is left, status). No pay button: it says payments are made at the school. |
| **STUDENT** | Their own family balance; receipts of their own payments. | Same page for themselves. |

---

## 4. Backend findings

1. **FIXED (your approval, subscription-service) — front desk could not record a payment or renew a plan.** Recording a payment needs the plan's id and the plan lookups refused branch managers and front desk, so the desk had no way to learn it. `SubscriptionService.assertViewAllowed` now also allows a **BRANCH_MANAGER or STAFF holding `MANAGE_SUBSCRIPTIONS` or `RECORD_PAYMENT`** to read a student's plan (only when capabilities are enforced, so nothing opens if they are not; teachers, and desk members with neither capability, are still refused). Six unit tests pin it (`PlanReadAccessTest`, all passing, with the service's existing unit tests). Only the subscription-service container was rebuilt and recreated. Live: the desk now gets 200 on `GET /student/{id}` and `/{id}` (was 403); teacher, parent and student are unchanged (own plan only); the list, requests and unentitled queue remain admin-only. **Not run:** the Testcontainers integration suite (it needs the whole stack stopped).
2. **A payment can never be undone.** There is no reverse or void for a payment, only a charge can be voided and an allocation overridden, so a mistaken payment stays as money received. The Record payment dialog now says so, and the request carries an idempotency key. **Still open (design decision).**
3. **A family cannot find its own receipts.** `GET /api/receipts/{id}` lets the student or a guardian read a receipt, but the only listing (`GET /api/payments`) needs `VIEW_FINANCE`, so a family can open a receipt only if it is handed the id. The Payments page tells them to ask the front desk. **Still open.**
4. **There is no online payment** in the backend, so the family page cannot offer one.
5. **Balances and debtors are not branch-confined** (source only: neither demo desk account has a branch scope, so I could not reproduce it). `finance/debtors` has a `branchId` filter that is not enforced for a branch-scoped caller. **Still open.**
6. **`GET /api/charges` without a student only scans the 1,000 oldest-due charges**, so a school-wide list is incomplete beyond that (the Charges tab says so when it reaches that size). **Still open.**
7. **"Today" is the server's date, not the school's** (`LocalDate.now()` in the balance, charge, finance and payment services): for the hour after midnight in Algiers a payment dated "today" is refused as future, and charges turn overdue an hour late. **Still open.**
8. A credit on the account is not applied to a new charge automatically: a charge raised for a student with credit stays open until paid or until an admin puts a payment on it by hand (what the new allocation screen is for).
9. Cosmetic: `POST /api/receipts` answers 201 even when it returns the receipt that already existed.

---

## 5. Live verification (through the gateway, 2026-10-04)

**Backend access matrix** (unchanged and re-confirmed): payments, charges, balances, debtors, receipts and the month's payments summary answer 200 for admin, branch manager and front desk and 403 for teacher, parent and student; `family-balance` answers 200 for the student themselves and a parent's own child (403 for anyone else's); the finance summary and audit are admin only. All denied writes were refused (403) for teacher, parent and student; void and allocation override were refused to the desk and answered 404 for an admin on a missing id (the guard runs first). After the subscription change: the desk reads plans (200), teacher, parent and student do not read others'.

**UI, tested live in the browser pane:**
- *Owner/admin:* the summary shows five figures (September showed 25,100 collected, matching the three payments); the debtors list pages and its "owing at least" filter narrowed it; the **Charges** tab listed charges with installment numbers, discounts (gross struck through), void reasons; the **Payments** tab's month picker gave "Collected in <month>: 25,100 · 3 payments" with one row per payment; the **Receipt** button opened an existing receipt (number, date, student, amount, method, the charge it covered) with a print-only copy that is hidden on screen; the **History** tab listed the voids with their reasons. On a student's page: **New charge** refused a discount above the amount, then created a discounted charge (50, discount 10, payable 40, open); **Put on this charge** showed the server's refusal inline for a payment with nothing left, then put 40 of a payment with credit on the charge (paid, credit down by 40); **Void** then restored the credit; **Installment plan** previewed and created three charges (66.66, 66.66, 66.68).
- *Student:* the Payments page showed their real balance (200) and its three installments with exact cents; no "Pay now".
- *Parent:* the Payments page showed the child's balance and charge (the 25 discount is not exposed).
- *Front desk:* tabs Who owes money · Charges · Payments, no summary and no History, no Void or Put-on-charge buttons; the student's plan now shows with **Renew**; **Record payment** opened with the plan loaded and Save enabled.
- **Idempotency header:** called through the app's own module with a deliberately invalid payment: the browser preflight passed and the server answered 404 (subscription not found), so the header is accepted and no payment was recorded.
- **Not tested live:** recording a real payment (it cannot be undone), so also the "Issue receipt?" prompt that follows it (the receipt dialog itself was tested from the Payments list); the idempotency replay; actually printing a receipt (I can't drive the print dialog here, only confirm the print rule is in the built stylesheet and the print copy is hidden on screen); the desk actually renewing a plan.

**Test data left behind:** voided charges for students 584, 653 and 789 (including a discounted one and installments), all with a reason and visible in the History; for student 789 one manual allocation and its reversal (his balance is as before: paid 15,000, credit 10,100). No payments were recorded.

---

## 6. What is left

1. **Decisions for you:** §4.2 (payments can never be undone), §4.3 (families cannot find receipts), §4.5 (branch confinement of balances and debtors), §4.7 (the server date).
2. **Not built, because the backend has nothing to build it on:** an online "Pay now" and a family list of their own receipts.
3. `docs/API_PERMISSIONS.md` and `docs/COVERAGE_user-service.md` still describe the Phase L backend.

Say "next service" and I'll do notification-service the same way.
