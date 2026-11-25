# Step 15: enum coverage

Every enum of backend 7 (read from the Java sources of the v7 zip extracted in the scratch folder, `backend7/aulara-main` — nothing was read from the old v6 backend: 37 of them, 35 top-level plus 2 nested, `ScheduleConflictException.Resource` and the private `SchoolMediaService.Kind`) against every hard-coded status string in `src/` (translation files excluded). Method: every ALL_CAPS string literal and object key in `src/` was collected (`scratchpad/enum-scan15.mjs`); each one is a value of a backend enum, or is explained under "Not enums" below. The sites for a value shared by several enums (`ACTIVE`, `PENDING`, `PAID`, `VOID`, `MONTHLY`, `PACK`, …) list every use of that word, and each was read in context.

Results: **37 enums, 0 wrong values, 0 fixes needed in the code.** The removed enums (`ClassStatus`, `ClassEnrollmentStatus`, `YearStatus`, `TermStatus`) and their values appear nowhere in `src/`, `docs/` or the README. Display labels exist only as translated text (`labels.js`, `platformUi.jsx`, `fees/labels.js`, `plans/labels.js`…): the value stays the backend's, the label is looked up from it.

| Enum | Value | Used at (file:line) | Result |
|---|---|---|---|
| **AttendanceStatus** | `PRESENT` | pages/attendance/AttendancePage.jsx:28, pages/attendance/AttendancePage.jsx:325, pages/attendance/AttendancePage.jsx:30, pages/attendance/AttendancePage.jsx:35, … (+3) | OK |
|  | `ABSENT` | pages/attendance/AttendancePage.jsx:28, pages/attendance/AttendancePage.jsx:31, pages/attendance/AttendancePage.jsx:36, pages/attendance/AttendancePage.jsx:346, … (+2) |  |
|  | `LATE` | pages/attendance/AttendancePage.jsx:28, pages/attendance/AttendancePage.jsx:32, pages/attendance/AttendancePage.jsx:37, pages/attendance/AttendancePage.jsx:346, … (+2) |  |
| **AuthErrorCode** | `refresh_invalid` | api/client.js | OK — sent lowercase in the error `code` (client.js:21-24, 49); proved live in Step 2 |
|  | `refresh_expired` | api/client.js |  |
|  | `refresh_reused` | api/client.js |  |
|  | `refresh_revoked` | api/client.js |  |
| **BillingInterval** | `MONTHLY` | components/fees/InstallmentPlanModal.jsx:29, components/fees/InstallmentPlanModal.jsx:91, components/landing/PricingSection.jsx:27, components/landing/PricingSection.jsx:47, … (+2) | OK |
|  | `ANNUAL` | components/landing/PricingSection.jsx:30, components/landing/PricingSection.jsx:48, components/settings/BillingSettingsTab.jsx:99, components/superadmin/SchoolBillingTab.jsx:84, … (+3) |  |
| **Capability** | `RECORD_PAYMENT` | api/subscriptionApi.js:117, App.jsx:152, components/layout/navConfig.js:66, components/layout/navConfig.js:139, … (+4) | OK — MANAGE_USERS is only in docs: nothing in the app is gated by it (people screens follow the role) |
|  | `VIEW_FINANCE` | App.jsx:152, App.jsx:157, components/layout/navConfig.js:62, components/layout/navConfig.js:66, … (+8) |  |
|  | `MARK_ATTENDANCE` | api/attendanceApi.js:99, api/attendanceApi.js:107, api/attendanceApi.js:117, components/layout/navConfig.js:65, … (+3) |  |
|  | `MANAGE_SESSIONS` | pages/timetable/TimetablePage.jsx:49, utils/labels.js:30 |  |
|  | `MANAGE_SCHEDULE_TEMPLATES` | App.jsx:135, components/layout/navConfig.js:126, pages/structure/AcademicStructurePage.jsx:40, pages/structure/AcademicStructurePage.jsx:60, … (+2) |  |
|  | `DECIDE_CHANGE_REQUESTS` | App.jsx:162, components/layout/navConfig.js:63, components/layout/navConfig.js:132, hooks/useSchoolDashboard.js:39, … (+2) |  |
|  | `MANAGE_ENROLLMENTS` | App.jsx:118, components/layout/navConfig.js:59, components/layout/navConfig.js:119, components/people/UserFormModal.jsx:154, … (+5) |  |
|  | `MANAGE_COURSES` | App.jsx:111, components/layout/navConfig.js:120, pages/enrollment/EnrollmentPage.jsx:161, pages/management/CoursesPage.jsx:30, … (+1) |  |
|  | `MANAGE_ROOMS` | App.jsx:135, components/layout/navConfig.js:126, pages/structure/AcademicStructurePage.jsx:39, pages/structure/AcademicStructurePage.jsx:50, … (+1) |  |
|  | `MANAGE_USERS` | docs only |  |
|  | `RUN_REPORTS` | App.jsx:157, components/layout/navConfig.js:62, components/layout/navConfig.js:133, hooks/useSchoolDashboard.js:37, … (+2) |  |
|  | `MANAGE_SUBSCRIPTIONS` | api/subscriptionApi.js:117, pages/fees/FeesPage.jsx:56, utils/labels.js:37 |  |
| **CapabilityPreset** | `RECEPTION` | utils/labels.js:41 | OK — the form's extra "NONE" choice is NOT sent as a preset (UserFormModal.jsx:221 sends `capabilities: []`) |
|  | `FINANCE` | utils/labels.js:42 |  |
|  | `BRANCH_LEAD` | utils/labels.js:43 |  |
| **ChangeRequestStatus** | `PENDING` | components/plans/RequestsTab.jsx:33, components/plans/RequestsTab.jsx:71, components/plans/RequestsTab.jsx:111, hooks/useSchoolDashboard.js:53, … (+11) | OK |
|  | `APPROVED` | components/plans/RequestsTab.jsx:72, pages/changeRequests/ChangeRequestsPage.jsx:109, components/plans/RequestsTab.jsx:21, components/plans/RequestsTab.jsx:97, … (+3) |  |
|  | `REJECTED` | components/plans/RequestsTab.jsx:73, pages/changeRequests/ChangeRequestsPage.jsx:110, components/plans/RequestsTab.jsx:21, components/plans/RequestsTab.jsx:97, … (+3) |  |
| **ChangeRequestType** | `CANCEL` | components/timetable/RequestChangeModal.jsx:19, components/timetable/RequestChangeModal.jsx:74, pages/changeRequests/ChangeRequestsPage.jsx:186, pages/changeRequests/ChangeRequestsPage.jsx:20, … (+1) | OK — SUBSTITUTION is shown and decided but not offered to create (D26) |
|  | `RESCHEDULE` | components/timetable/RequestChangeModal.jsx:20, components/timetable/RequestChangeModal.jsx:29, components/timetable/RequestChangeModal.jsx:75, components/timetable/RequestChangeModal.jsx:78, … (+4) |  |
|  | `SUBSTITUTION` | pages/changeRequests/ChangeRequestsPage.jsx:142, pages/changeRequests/ChangeRequestsPage.jsx:190, pages/changeRequests/ChangeRequestsPage.jsx:20, pages/changeRequests/ChangeRequestsPage.jsx:24 |  |
| **Channel** | `IN_APP` | pages/notifications/NotificationsPage.jsx:129 | OK |
|  | `EMAIL` | pages/notifications/NotificationsPage.jsx:146, pages/notifications/NotificationsPage.jsx:43 |  |
|  | `PUSH` | pages/notifications/NotificationsPage.jsx:43 |  |
| **ChargeStatus** | `OPEN` | components/fees/ChargeRow.jsx:32, components/fees/ChargesTable.jsx:46, components/fees/labels.js:2, components/fees/labels.js:5 | OK |
|  | `PARTIAL` | components/fees/ChargeRow.jsx:14, components/fees/ChargesTable.jsx:47, components/fees/labels.js:2, components/fees/labels.js:6 |  |
|  | `PAID` | components/fees/AllocateModal.jsx:37, components/fees/ChargesTable.jsx:48, components/fees/labels.js:2, components/fees/labels.js:7, … (+4) |  |
|  | `OVERDUE` | components/fees/ChargeRow.jsx:14, components/fees/ChargesTable.jsx:25, components/fees/ChargesTable.jsx:45, pages/dashboard/FamilyDashboard.jsx:72, … (+2) |  |
|  | `VOID` | components/fees/AllocateModal.jsx:37, components/fees/ChargeRow.jsx:31, components/fees/ChargesTable.jsx:49, pages/fees/FeesPage.jsx:471, … (+6) |  |
| **ChargeType** | `REGISTRATION` | components/fees/labels.js:13 | OK |
|  | `TUITION` | components/fees/InstallmentPlanModal.jsx:29, pages/fees/FeesPage.jsx:540, components/fees/labels.js:14 |  |
|  | `PACK` | components/plans/labels.js:4, components/plans/labels.js:10, components/plans/PlanTerms.jsx:10, components/plans/PlanTerms.jsx:15, … (+5) |  |
|  | `OTHER` | components/fees/labels.js:16 |  |
| **CourseStatus** | `ACTIVE` | components/enrollment/GroupRoster.jsx:184, components/fees/StudentPlan.jsx:168, components/notifications/NoticeComposer.jsx:15, components/people/GroupPicker.jsx:8, … (+28) | OK |
|  | `ARCHIVED` | components/enrollment/GroupRoster.jsx:49, components/superadmin/SchoolLifecycleTab.jsx:59, pages/superadmin/SchoolsPage.jsx:32, pages/superadmin/SchoolsPage.jsx:107, … (+3) |  |
| **EnrollmentStatus** | `ACTIVE` | components/enrollment/GroupRoster.jsx:184, components/fees/StudentPlan.jsx:168, components/notifications/NoticeComposer.jsx:15, components/people/GroupPicker.jsx:8, … (+28) | OK — the roster only lists ACTIVE rows; WITHDRAWN is never shown, so no screen names it |
|  | `WITHDRAWN` | — |  |
| **EntitlementStatus** | `UNKNOWN` | components/enrollment/GroupRoster.jsx:103 | OK |
|  | `NONE` | components/people/UserFormModal.jsx:221, components/people/UserFormModal.jsx:432, components/superadmin/SchoolLifecycleTab.jsx:185, components/enrollment/GroupRoster.jsx:23, … (+1) |  |
|  | `ACTIVE` | components/enrollment/GroupRoster.jsx:184, components/fees/StudentPlan.jsx:168, components/notifications/NoticeComposer.jsx:15, components/people/GroupPicker.jsx:8, … (+28) |  |
|  | `EXPIRING_SOON` | components/plans/AllPlansTab.jsx:47, components/plans/AllPlansTab.jsx:47, components/enrollment/GroupRoster.jsx:23, components/enrollment/GroupRoster.jsx:105, … (+2) |  |
|  | `EXPIRED` | components/people/ImportModal.jsx:133, components/people/ImportModal.jsx:180, components/plans/AllPlansTab.jsx:48, components/plans/AllPlansTab.jsx:48, … (+5) |  |
| **GenerationOutcome** | `CREATED` | components/timetable/TemplatesTab.jsx:265, components/timetable/TemplatesTab.jsx:276 | OK |
|  | `SKIPPED_HOLIDAY` | components/timetable/TemplatesTab.jsx:265, components/timetable/TemplatesTab.jsx:277 |  |
|  | `CONFLICT` | components/timetable/TemplatesTab.jsx:265, components/timetable/TemplatesTab.jsx:278 |  |
| **GroupStatus** | `ACTIVE` | components/enrollment/GroupRoster.jsx:184, components/fees/StudentPlan.jsx:168, components/notifications/NoticeComposer.jsx:15, components/people/GroupPicker.jsx:8, … (+28) | OK |
|  | `ARCHIVED` | components/enrollment/GroupRoster.jsx:49, components/superadmin/SchoolLifecycleTab.jsx:59, pages/superadmin/SchoolsPage.jsx:32, pages/superadmin/SchoolsPage.jsx:107, … (+3) |  |
| **ImportRowStatus** | `VALID` | components/people/ImportModal.jsx:214, components/people/ImportModal.jsx:19, components/people/ImportModal.jsx:218 | OK |
|  | `INVALID` | components/people/ImportModal.jsx:19, components/people/ImportModal.jsx:218 |  |
|  | `DUPLICATE` | components/people/ImportModal.jsx:19, components/people/ImportModal.jsx:218 |  |
| **ImportStatus** | `PREVIEWED` | docs only | OK — PREVIEWED is the state the preview screen is already in, so no check names it |
|  | `COMMITTED` | components/people/ImportModal.jsx:94, components/people/ImportModal.jsx:118, components/people/ImportModal.jsx:141, components/people/ImportModal.jsx:154, … (+1) |  |
|  | `FAILED` | components/people/ImportModal.jsx:133, pages/notifications/NotificationsPage.jsx:146, pages/notifications/NotificationsPage.jsx:25, pages/notifications/NotificationsPage.jsx:47 |  |
|  | `EXPIRED` | components/people/ImportModal.jsx:133, components/people/ImportModal.jsx:180, components/plans/AllPlansTab.jsx:48, components/plans/AllPlansTab.jsx:48, … (+5) |  |
| **ImportType** | `STAFF` | App.jsx:105, App.jsx:111, App.jsx:118, App.jsx:135, … (+18) | OK |
|  | `PARENT` | components/notifications/NoticeComposer.jsx:12, components/people/GuardianPicker.jsx:28, components/people/ImportModal.jsx:260, components/people/UserFormModal.jsx:27, … (+17) |  |
|  | `STUDENT` | components/enrollment/GroupRoster.jsx:184, components/notifications/NoticeComposer.jsx:12, components/people/ImportModal.jsx:261, components/people/UserFormModal.jsx:27, … (+22) |  |
| **InstallmentCadence** | `WEEKLY` | components/fees/InstallmentPlanModal.jsx:92 | OK |
|  | `MONTHLY` | components/fees/InstallmentPlanModal.jsx:29, components/fees/InstallmentPlanModal.jsx:91, components/landing/PricingSection.jsx:27, components/landing/PricingSection.jsx:47, … (+2) |  |
| **InvoiceStatus** | `DRAFT` | components/superadmin/SchoolBillingTab.jsx:115, components/superadmin/SchoolBillingTab.jsx:117, components/superadmin/SchoolBillingTab.jsx:18, components/superadmin/SchoolBillingTab.jsx:146 | OK — the owner's own list never shows DRAFT (the server does not send it) |
|  | `ISSUED` | components/superadmin/SchoolBillingTab.jsx:116, components/superadmin/SchoolBillingTab.jsx:117, components/settings/BillingSettingsTab.jsx:14, components/settings/BillingSettingsTab.jsx:119, … (+2) |  |
|  | `PAID` | components/fees/AllocateModal.jsx:37, components/fees/ChargesTable.jsx:48, components/fees/labels.js:2, components/fees/labels.js:7, … (+4) |  |
|  | `VOID` | components/fees/AllocateModal.jsx:37, components/fees/ChargeRow.jsx:31, components/fees/ChargesTable.jsx:49, pages/fees/FeesPage.jsx:471, … (+6) |  |
| **MediaKind (Kind)** | `LOGO` | — | OK — never sent: the routes are `/logo`, `/cover`, `/gallery`; the screens' own kinds `logo`/`cover`/`gallery` only pick a route |
|  | `COVER` | — |  |
|  | `PHOTO` | — |  |
| **NotificationType** | `INFO` | components/notifications/NoticeComposer.jsx:32, components/notifications/NoticeComposer.jsx:50, components/notifications/NoticeComposer.jsx:98, pages/superadmin/PlatformNotificationsPage.jsx:17, … (+4) | OK |
|  | `ALERT` | components/notifications/NoticeComposer.jsx:100, pages/superadmin/PlatformNotificationsPage.jsx:17, pages/notifications/NotificationsPage.jsx:50, pages/superadmin/PlatformNotificationsPage.jsx:29, … (+1) |  |
|  | `WARNING` | components/notifications/NoticeComposer.jsx:99, pages/superadmin/PlatformNotificationsPage.jsx:17, pages/notifications/NotificationsPage.jsx:50, pages/superadmin/PlatformNotificationsPage.jsx:29, … (+1) |  |
| **OrganizationStatus** | `PENDING_VERIFICATION` | components/superadmin/SchoolLifecycleTab.jsx:60, components/superadmin/platformUi.jsx:5, components/superadmin/platformUi.jsx:15 | OK — the Schools filter lists the five live ones; unverified signups have their own page |
|  | `TRIAL` | pages/superadmin/SchoolsPage.jsx:32, pages/superadmin/SchoolsPage.jsx:107, pages/superadmin/SchoolsPage.jsx:172, components/superadmin/platformUi.jsx:5, … (+2) |  |
|  | `ACTIVE` | components/enrollment/GroupRoster.jsx:184, components/fees/StudentPlan.jsx:168, components/notifications/NoticeComposer.jsx:15, components/people/GroupPicker.jsx:8, … (+28) |  |
|  | `PAST_DUE` | components/superadmin/SchoolBillingTab.jsx:191, pages/superadmin/SchoolsPage.jsx:32, pages/superadmin/SchoolsPage.jsx:107, pages/superadmin/SchoolsPage.jsx:172, … (+6) |  |
|  | `SUSPENDED` | components/superadmin/SchoolBillingTab.jsx:188, components/superadmin/SchoolBillingTab.jsx:191, components/superadmin/SchoolLifecycleTab.jsx:58, components/superadmin/SchoolLifecycleTab.jsx:200, … (+14) |  |
|  | `ARCHIVED` | components/enrollment/GroupRoster.jsx:49, components/superadmin/SchoolLifecycleTab.jsx:59, pages/superadmin/SchoolsPage.jsx:32, pages/superadmin/SchoolsPage.jsx:107, … (+3) |  |
| **PaymentMethod** | `CASH` | pages/fees/FeesPage.jsx:646, pages/fees/FeesPage.jsx:649, pages/fees/FeesPage.jsx:662, components/fees/labels.js:20 | OK |
|  | `CARD` | components/fees/labels.js:21 |  |
|  | `TRANSFER` | components/fees/labels.js:22 |  |
| **RelatedEntityType** | `SESSION` | utils/notifications.js:21 | OK — BROADCAST has no page to open, so `notificationTarget` returns null for it (utils/notifications.js) |
|  | `SUBSCRIPTION` | utils/notifications.js:26 |  |
|  | `PAYMENT` | utils/notifications.js:24 |  |
|  | `CHARGE` | utils/notifications.js:23 |  |
|  | `CHANGE_REQUEST` | utils/notifications.js:29 |  |
|  | `ORGANIZATION` | utils/notifications.js:31 |  |
|  | `BROADCAST` | docs only |  |
| **RenewalStatus** | `PENDING` | components/plans/RequestsTab.jsx:33, components/plans/RequestsTab.jsx:71, components/plans/RequestsTab.jsx:111, hooks/useSchoolDashboard.js:53, … (+11) | OK |
|  | `APPROVED` | components/plans/RequestsTab.jsx:72, pages/changeRequests/ChangeRequestsPage.jsx:109, components/plans/RequestsTab.jsx:21, components/plans/RequestsTab.jsx:97, … (+3) |  |
|  | `REJECTED` | components/plans/RequestsTab.jsx:73, pages/changeRequests/ChangeRequestsPage.jsx:110, components/plans/RequestsTab.jsx:21, components/plans/RequestsTab.jsx:97, … (+3) |  |
| **Resource** | `TEACHER` | App.jsx:111, App.jsx:118, App.jsx:125, App.jsx:135, … (+30) | OK |
|  | `ROOM` | components/timetable/ScheduleFailure.jsx:23 |  |
| **Role** | `OWNER` | App.jsx:105, App.jsx:111, App.jsx:118, App.jsx:123, … (+15) | OK — mapped to the screens' own roles only in `ROLE_MAP` (utils/session.js:9-17); those lowercase names (`school_admin`, `teacher`, `student`, `parent`, `super_admin`) are the app's, never sent |
|  | `ORG_ADMIN` | App.jsx:105, App.jsx:111, App.jsx:118, App.jsx:123, … (+15) |  |
|  | `BRANCH_MANAGER` | App.jsx:105, App.jsx:111, App.jsx:118, App.jsx:135, … (+13) |  |
|  | `STAFF` | App.jsx:105, App.jsx:111, App.jsx:118, App.jsx:135, … (+18) |  |
|  | `TEACHER` | App.jsx:111, App.jsx:118, App.jsx:125, App.jsx:135, … (+30) |  |
|  | `PARENT` | components/notifications/NoticeComposer.jsx:12, components/people/GuardianPicker.jsx:28, components/people/ImportModal.jsx:260, components/people/UserFormModal.jsx:27, … (+17) |  |
|  | `STUDENT` | components/enrollment/GroupRoster.jsx:184, components/notifications/NoticeComposer.jsx:12, components/people/ImportModal.jsx:261, components/people/UserFormModal.jsx:27, … (+22) |  |
| **SaasSubscriptionStatus** | `TRIALING` | components/settings/BillingSettingsTab.jsx:106, components/superadmin/SchoolBillingTab.jsx:169, components/superadmin/SchoolOverviewTab.jsx:147, components/superadmin/platformUi.jsx:25, … (+1) | OK |
|  | `ACTIVE` | components/enrollment/GroupRoster.jsx:184, components/fees/StudentPlan.jsx:168, components/notifications/NoticeComposer.jsx:15, components/people/GroupPicker.jsx:8, … (+28) |  |
|  | `PAST_DUE` | components/superadmin/SchoolBillingTab.jsx:191, pages/superadmin/SchoolsPage.jsx:32, pages/superadmin/SchoolsPage.jsx:107, pages/superadmin/SchoolsPage.jsx:172, … (+6) |  |
|  | `SUSPENDED` | components/superadmin/SchoolBillingTab.jsx:188, components/superadmin/SchoolBillingTab.jsx:191, components/superadmin/SchoolLifecycleTab.jsx:58, components/superadmin/SchoolLifecycleTab.jsx:200, … (+14) |  |
|  | `CANCELLED` | components/superadmin/SchoolBillingTab.jsx:188, components/superadmin/SchoolBillingTab.jsx:194, pages/dashboard/SchoolAdminDashboard.jsx:132, pages/timetable/TimetablePage.jsx:458, … (+5) |  |
| **SendState** | `PENDING` | components/plans/RequestsTab.jsx:33, components/plans/RequestsTab.jsx:71, components/plans/RequestsTab.jsx:111, hooks/useSchoolDashboard.js:53, … (+11) | OK |
|  | `SENT` | pages/notifications/NotificationsPage.jsx:25, pages/notifications/NotificationsPage.jsx:46 |  |
|  | `FAILED` | components/people/ImportModal.jsx:133, pages/notifications/NotificationsPage.jsx:146, pages/notifications/NotificationsPage.jsx:25, pages/notifications/NotificationsPage.jsx:47 |  |
|  | `SKIPPED` | pages/notifications/NotificationsPage.jsx:25, pages/notifications/NotificationsPage.jsx:48 |  |
| **SessionStatus** | `PLANNED` | pages/attendance/AttendancePage.jsx:196, pages/attendance/AttendancePage.jsx:197, pages/dashboard/FamilyDashboard.jsx:21, pages/dashboard/FamilyDashboard.jsx:66, … (+12) | OK |
|  | `COMPLETED` | pages/attendance/AttendancePage.jsx:200, pages/dashboard/FamilyDashboard.jsx:21, pages/dashboard/TeacherDashboard.jsx:21, pages/timetable/TimetablePage.jsx:170, … (+3) |  |
|  | `CANCELLED` | components/superadmin/SchoolBillingTab.jsx:188, components/superadmin/SchoolBillingTab.jsx:194, pages/dashboard/SchoolAdminDashboard.jsx:132, pages/timetable/TimetablePage.jsx:458, … (+5) |  |
|  | `RESCHEDULED` | components/timetable/calendar.jsx:20, utils/labels.js:85, utils/labels.js:90 |  |
| **SignupReview** | `NONE` | components/people/UserFormModal.jsx:221, components/people/UserFormModal.jsx:432, components/superadmin/SchoolLifecycleTab.jsx:185, components/enrollment/GroupRoster.jsx:23, … (+1) | OK |
|  | `PENDING` | components/plans/RequestsTab.jsx:33, components/plans/RequestsTab.jsx:71, components/plans/RequestsTab.jsx:111, hooks/useSchoolDashboard.js:53, … (+11) |  |
|  | `APPROVED` | components/plans/RequestsTab.jsx:72, pages/changeRequests/ChangeRequestsPage.jsx:109, components/plans/RequestsTab.jsx:21, components/plans/RequestsTab.jsx:97, … (+3) |  |
|  | `REJECTED` | components/plans/RequestsTab.jsx:73, pages/changeRequests/ChangeRequestsPage.jsx:110, components/plans/RequestsTab.jsx:21, components/plans/RequestsTab.jsx:97, … (+3) |  |
| **StudentType** | `MINOR` | components/people/UserFormModal.jsx:165, components/people/UserFormModal.jsx:172, components/people/UserFormModal.jsx:175, components/people/UserFormModal.jsx:189, … (+1) | OK |
|  | `ADULT` | components/people/UserFormModal.jsx:359 |  |
| **SubscriptionStatus** | `ACTIVE` | components/enrollment/GroupRoster.jsx:184, components/fees/StudentPlan.jsx:168, components/notifications/NoticeComposer.jsx:15, components/people/GroupPicker.jsx:8, … (+28) | OK |
|  | `EXPIRING_SOON` | components/plans/AllPlansTab.jsx:47, components/plans/AllPlansTab.jsx:47, components/enrollment/GroupRoster.jsx:23, components/enrollment/GroupRoster.jsx:105, … (+2) |  |
|  | `EXPIRED` | components/people/ImportModal.jsx:133, components/people/ImportModal.jsx:180, components/plans/AllPlansTab.jsx:48, components/plans/AllPlansTab.jsx:48, … (+5) |  |
| **SubscriptionType** | `PACK` | components/plans/labels.js:4, components/plans/labels.js:10, components/plans/PlanTerms.jsx:10, components/plans/PlanTerms.jsx:15, … (+5) | OK |
|  | `MONTHLY` | components/fees/InstallmentPlanModal.jsx:29, components/fees/InstallmentPlanModal.jsx:91, components/landing/PricingSection.jsx:27, components/landing/PricingSection.jsx:47, … (+2) |  |
| **UserStatus** | `ACTIVE` | components/enrollment/GroupRoster.jsx:184, components/fees/StudentPlan.jsx:168, components/notifications/NoticeComposer.jsx:15, components/people/GroupPicker.jsx:8, … (+28) | OK |
|  | `INACTIVE` | pages/people/UsersPage.jsx:74, pages/people/UsersPage.jsx:80, pages/people/UsersPage.jsx:83, pages/people/UsersPage.jsx:141 |  |
| **WriteRejectionCode** | `duplicate_operation` | api/client.js | OK — sent lowercase in the error `code` (client.js:29-36, 51-58); proved live in Step 9 |
|  | `version_conflict` | api/client.js |  |
|  | `occurred_at_invalid` | api/client.js |  |
|  | `op_expired` | api/client.js |  |
|  | `session_locked` | api/client.js |  |
|  | `roster_mismatch` | api/client.js |  |
|  | `subscription_inactive` | api/client.js |  |

## Not enums (also matched by the scan, all correct)

- **Signup queue state** `AWAITING_REVIEW`, `UNVERIFIED`, `LIVE` (`SignupRow.state`, a plain string; `LIVE` appears after a verify with approval off) — SignupsPage.jsx:28, 80; platformConsoleApi.js:141.
- **Platform alert `kind`** `TRIAL_ENDING`, `PAST_DUE`, `SUSPENDED`, `SIGNUP_REVIEW`, `OFFBOARDING` (strings written by `PlatformSchoolService`) and the one the console adds itself, `UNVERIFIED_SIGNUPS` (made from the `unverifiedSignups` counter) — platformUi.jsx:53-54, usePlatformAlerts.js:76, PlatformNotificationsPage.jsx:33,43.
- **Signup answers** `pending_verification`, `pending_review`, `trialing` (`SignupResponse.status`, lowercase as the server writes them) — VerifySignupPage.jsx:29.
- **Unentitled-attendance reason** `NO_PLAN` / `EXPIRED` (a string on the event, not an enum) — unentitledAttendanceApi.js:13.
- **Day names** `MONDAY` … `SUNDAY` (`java.time.DayOfWeek`, as the templates and availability use them) — TemplatesTab.jsx:23-29.
- **Others:** HTTP methods (client.js), `PLATFORM_ADMIN` (the platform token's role, AuthContext.jsx:34), `DZD` (a currency code), `UTC`, `NFD`, constant names such as `PLATFORM_SLUG` in comments.
