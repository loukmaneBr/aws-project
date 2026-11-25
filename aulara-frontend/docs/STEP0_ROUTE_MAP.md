# Step 0 — route plan: all 190 routes of backend version 7 and what the frontend covers today

Source: controllers of `aulara-main (7).zip` (read-only, extracted outside the backend folder), checked against the catalog. `Frontend today` = a call with the same verb and path exists in `src/api/<file>:<line>` (the screens that use that wrapper follow). It says nothing yet about field names, which is each step's job.

## Auth & my account (8)

| # | Method | Path | Controller.method | Who may call it | Frontend today |
|---|---|---|---|---|---|
| 1 | POST | `/api/users/login` | Auth.login | Open | auth.js:63 `login` ← context/AuthContext.jsx |
| 2 | POST | `/api/users/refresh` | Auth.refresh | Open | auth.js:65 `refresh` ← (no screen uses it) |
| 3 | POST | `/api/users/logout` | Auth.logout | Any signed-in | auth.js:67 `logout` ← context/AuthContext.jsx |
| 4 | POST | `/api/users/me/password` | Auth.changePassword | Any signed-in | auth.js:88 `changeMyPassword` ← pages/settings/PersonalSettings.jsx |
| 5 | POST | `/api/users/forgot-password` | Auth.forgotPassword | Open | auth.js:73 `forgotPassword` ← pages/auth/ForgotPasswordPage.jsx |
| 6 | POST | `/api/users/reset-password` | Auth.resetPassword | Open | auth.js:81 `resetPassword` ← pages/auth/ResetPasswordPage.jsx |
| 7 | GET | `/api/users/me` | Auth.me | Any signed-in | auth.js:69 `getMe` ← context/AuthContext.jsx |
| 8 | PATCH | `/api/users/me` | Auth.updateMe | Any signed-in | auth.js:84 `updateMyProfile` ← pages/settings/PersonalSettings.jsx |

## People (19)

| # | Method | Path | Controller.method | Who may call it | Frontend today |
|---|---|---|---|---|---|
| 9 | POST | `/api/users` | UserAdmin.create | By target role: OWNER (creates OWNER/ORG_ADMIN), admins (branch managers), BRANCH_MANAGER (teachers/staff in own branches), desk roles (parents/students) | users.js:34 `createUser` ← components/people/UserFormModal.jsx |
| 10 | PATCH | `/api/users/{id}` | UserAdmin.update | OWNER, ORG_ADMIN, BRANCH_MANAGER, STAFF (desk roles only on students/parents) | users.js:37 `updateUser` ← components/people/UserFormModal.jsx |
| 11 | PATCH | `/api/users/{id}/capabilities` | UserAdmin.updateCapabilities | OWNER, ORG_ADMIN | users.js:43 `setCapabilities` ← components/people/UserFormModal.jsx |
| 12 | DELETE | `/api/users/{id}` | UserAdmin.deactivate | OWNER, ORG_ADMIN, BRANCH_MANAGER, STAFF | users.js:46 `deactivateUser` ← pages/people/UsersPage.jsx |
| 13 | POST | `/api/users/{id}/reactivate` | UserAdmin.reactivate | OWNER, ORG_ADMIN, BRANCH_MANAGER, STAFF | users.js:48 `reactivateUser` ← pages/people/UsersPage.jsx |
| 14 | GET | `/api/users` | UserAdmin.search | OWNER, ORG_ADMIN; BRANCH_MANAGER/STAFF only with role=STUDENT|PARENT | users.js:18 `searchUsers` ← components/classes/ClassFormModal.jsx, components/enrollment/ClassRoster.jsx |
| 15 | GET | `/api/users/capabilities/catalog` | UserAdmin.capabilityCatalog | OWNER, ORG_ADMIN | users.js:40 `getCapabilityCatalog` ← components/people/UserFormModal.jsx |
| 16 | GET | `/api/users/{id}/detail` | UserAdmin.detail | OWNER, ORG_ADMIN, BRANCH_MANAGER, STAFF | users.js:21 `getUserDetail` ← components/people/UserFormModal.jsx, components/plans/lookups.js |
| 17 | PUT | `/api/users/students/{studentId}/guardians` | UserAdmin.replaceGuardians | OWNER, ORG_ADMIN | users.js:51 `replaceGuardians` ← components/people/UserFormModal.jsx |
| 18 | GET | `/api/users/stats` | UserAdmin.stats | RUN_REPORTS | users.js:23 `getUserStats` ← hooks/useSchoolDashboard.js, pages/reports/ReportsPage.jsx |
| 19 | POST | `/api/users/imports` | UserImport.upload | OWNER, ORG_ADMIN (bulk import: admins only) | users.js:59 `previewImport` ← components/people/ImportModal.jsx |
| 20 | GET | `/api/users/imports/{jobId}` | UserImport.get | OWNER, ORG_ADMIN (bulk import: admins only) | users.js:67 `getImport` ← components/people/ImportModal.jsx |
| 21 | POST | `/api/users/imports/{jobId}/confirm` | UserImport.confirm | OWNER, ORG_ADMIN (bulk import: admins only) | users.js:70 `confirmImport` ← components/people/ImportModal.jsx |
| 22 | GET | `/api/users/imports` | UserImport.history | OWNER, ORG_ADMIN (bulk import: admins only) | users.js:72 `listImports` ← components/people/ImportModal.jsx |
| 23 | GET | `/api/users/{id}` | UserLookup.getUser | Admins or self | **none** |
| 24 | GET | `/api/users/ids` | UserLookup.idsByRole | OWNER, ORG_ADMIN (mainly internal) | **none** |
| 25 | GET | `/api/users/parents/{parentId}/children` | UserLookup.listChildren | Admins or that parent | users.js:78 `listChildren` ← context/TenantContext.jsx |
| 26 | GET | `/api/users/students/{studentId}/guardians` | UserLookup.listGuardians | OWNER, ORG_ADMIN | **none** |
| 27 | GET | `/api/users/students/{studentId}/parent` | UserLookup.getStudentRecipients | OWNER, ORG_ADMIN (mainly internal) | **none** |

## The center (17)

| # | Method | Path | Controller.method | Who may call it | Frontend today |
|---|---|---|---|---|---|
| 28 | PUT | `/api/organization/logo` | SchoolMedia.replaceLogo | OWNER, or ORG_ADMIN if the owner allowed it | organization.js:32 `uploadOrganizationMedia` ← components/settings/SchoolSettingsTab.jsx |
| 29 | DELETE | `/api/organization/logo` | SchoolMedia.removeLogo | OWNER, or ORG_ADMIN if the owner allowed it | organization.js:34 `removeOrganizationMedia` ← components/settings/SchoolSettingsTab.jsx |
| 30 | PUT | `/api/organization/cover` | SchoolMedia.replaceCover | OWNER, or ORG_ADMIN if the owner allowed it | organization.js:32 `uploadOrganizationMedia` ← components/settings/SchoolSettingsTab.jsx |
| 31 | DELETE | `/api/organization/cover` | SchoolMedia.removeCover | OWNER, or ORG_ADMIN if the owner allowed it | organization.js:34 `removeOrganizationMedia` ← components/settings/SchoolSettingsTab.jsx |
| 32 | POST | `/api/organization/gallery` | SchoolMedia.addPhoto | OWNER, or ORG_ADMIN if the owner allowed it | organization.js:32 `uploadOrganizationMedia` ← components/settings/SchoolSettingsTab.jsx |
| 33 | DELETE | `/api/organization/gallery/{file}` | SchoolMedia.removePhoto | OWNER, or ORG_ADMIN if the owner allowed it | organization.js:34 `removeOrganizationMedia` ← components/settings/SchoolSettingsTab.jsx |
| 34 | POST | `/api/organization/offboard` | TenantOrganization.offboard | OWNER | organization.js:76 `requestOffboarding` ← components/settings/DataSettingsTab.jsx |
| 35 | POST | `/api/organization/export` | TenantOrganization.export | OWNER | organization.js:73 `exportData` ← components/settings/DataSettingsTab.jsx |
| 36 | GET | `/api/organization` | TenantOrganization.get | Any signed-in | organization.js:19 `getOrganization` ← components/settings/DataSettingsTab.jsx, components/settings/SchoolSettingsTab.jsx |
| 37 | PATCH | `/api/organization` | TenantOrganization.update | OWNER, ORG_ADMIN (branding fields need the owner's permission for admins) | organization.js:22 `updateOrganization` ← components/settings/SchoolSettingsTab.jsx |
| 38 | GET | `/api/organization/subscription` | TenantOrganization.subscription | OWNER | organization.js:59 `getSubscription` ← components/plans/RequestsTab.jsx, components/settings/BillingSettingsTab.jsx |
| 39 | GET | `/api/organization/invoices` | TenantOrganization.invoices | OWNER | organization.js:68 `listInvoices` ← components/settings/BillingSettingsTab.jsx, components/superadmin/SchoolBillingTab.jsx |
| 40 | GET | `/api/organization/usage` | TenantOrganization.usage | OWNER, ORG_ADMIN | organization.js:62 `getUsage` ← components/settings/BillingSettingsTab.jsx |
| 41 | GET | `/api/organization/plans` | TenantOrganization.plans | OWNER, ORG_ADMIN | organization.js:65 `getPlanMenu` ← components/settings/BillingSettingsTab.jsx |
| 42 | GET | `/api/organization/branches` | TenantOrganization.branches | Any signed-in | users.js:81 `listBranches` ← components/classes/ClassFormModal.jsx, components/fees/FinanceSummary.jsx |
| 43 | POST | `/api/organization/branches` | TenantOrganization.createBranch | OWNER, ORG_ADMIN | organization.js:43 `createBranch` ← pages/management/BranchesPage.jsx |
| 44 | PUT | `/api/organization/branches/{branchId}` | TenantOrganization.updateBranch | OWNER, ORG_ADMIN | organization.js:46 `updateBranch` ← pages/management/BranchesPage.jsx |

## Courses, groups & enrollment (17)

| # | Method | Path | Controller.method | Who may call it | Frontend today |
|---|---|---|---|---|---|
| 45 | POST | `/api/courses` | Course.create | MANAGE_COURSES | courses.js:19 `createCourse` ← pages/management/CoursesPage.jsx |
| 46 | PATCH | `/api/courses/{id}` | Course.patch | MANAGE_COURSES | courses.js:20 `updateCourse` ← pages/management/CoursesPage.jsx |
| 47 | POST | `/api/courses/{id}/archive` | Course.archive | MANAGE_COURSES | courses.js:21 `archiveCourse` ← pages/management/CoursesPage.jsx |
| 48 | GET | `/api/courses/{id}` | Course.get | Any signed-in | courses.js:11 `getCourse` ← components/plans/lookups.js, components/timetable/FamilySchedule.jsx |
| 49 | GET | `/api/courses` | Course.list | Any signed-in (?mine=true: teachers) | courses.js:9 `listCourses` ← components/fees/StudentPlan.jsx, components/people/UserFormModal.jsx |
| 50 | POST | `/api/groups/{groupId}/enrollments` | Enrollment.enroll | MANAGE_ENROLLMENTS | **none** |
| 51 | DELETE | `/api/groups/{groupId}/enrollments/{studentId}` | Enrollment.withdraw | MANAGE_ENROLLMENTS | **none** |
| 52 | GET | `/api/groups/{groupId}/roster` | Enrollment.roster | OWNER, ORG_ADMIN or the group's teacher | **none** |
| 53 | GET | `/api/groups/{groupId}/roster-ids` | Enrollment.rosterIds | INTERNAL (refused to browsers) | not called (must stay so) |
| 54 | GET | `/api/students/{studentId}/course-ids` | Enrollment.courseIdsOfStudent | INTERNAL (refused to browsers) | not called (must stay so) |
| 55 | GET | `/api/students/{studentId}/group-ids` | Enrollment.groupIdsOfStudent | INTERNAL (refused to browsers) | not called (must stay so) |
| 56 | GET | `/api/students/{studentId}/courses` | Enrollment.coursesOfStudent | Desk roles, that student, or a guardian | courses.js:38 `getStudentCourses` ← components/people/StudentAcademics.jsx, components/timetable/FamilySchedule.jsx |
| 57 | POST | `/api/courses/{courseId}/groups` | Group.create | MANAGE_COURSES | **none** |
| 58 | GET | `/api/courses/{courseId}/groups` | Group.listByCourse | Any signed-in | **none** |
| 59 | PATCH | `/api/groups/{id}` | Group.patch | MANAGE_COURSES | **none** |
| 60 | POST | `/api/groups/{id}/archive` | Group.archive | MANAGE_COURSES | **none** |
| 61 | GET | `/api/groups/{id}` | Group.get | Any signed-in | **none** |

## Scheduling (28)

| # | Method | Path | Controller.method | Who may call it | Frontend today |
|---|---|---|---|---|---|
| 62 | POST | `/api/sessions/{sessionId}/change-requests` | ChangeRequest.create | The session's TEACHER | changeRequests.js:24 `createChangeRequest` ← components/timetable/RequestChangeModal.jsx |
| 63 | GET | `/api/change-requests` | ChangeRequest.list | DECIDE_CHANGE_REQUESTS | changeRequests.js:14 `listChangeRequests` ← hooks/useSchoolDashboard.js, pages/changeRequests/ChangeRequestsPage.jsx |
| 64 | POST | `/api/change-requests/{id}/approve` | ChangeRequest.approve | DECIDE_CHANGE_REQUESTS | changeRequests.js:15 `approveChangeRequest` ← pages/changeRequests/ChangeRequestsPage.jsx |
| 65 | POST | `/api/change-requests/{id}/reject` | ChangeRequest.reject | DECIDE_CHANGE_REQUESTS | changeRequests.js:16 `rejectChangeRequest` ← pages/changeRequests/ChangeRequestsPage.jsx |
| 66 | POST | `/api/generation/trigger` | Generation.trigger | MANAGE_SESSIONS | sessions.js:38 `triggerGeneration` ← pages/timetable/TimetablePage.jsx |
| 67 | GET | `/api/generation/ledger` | Generation.ledger | Desk roles | sessions.js:78 `getGenerationLedger` ← components/timetable/TemplatesTab.jsx |
| 68 | POST | `/api/holidays` | Holiday.create | MANAGE_SCHEDULE_TEMPLATES | holidays.js:13 `createHoliday` ← pages/structure/AcademicStructurePage.jsx |
| 69 | GET | `/api/holidays` | Holiday.list | Desk roles | holidays.js:12 `listHolidays` ← pages/structure/AcademicStructurePage.jsx |
| 70 | DELETE | `/api/holidays/{id}` | Holiday.delete | MANAGE_SCHEDULE_TEMPLATES | holidays.js:14 `deleteHoliday` ← pages/structure/AcademicStructurePage.jsx |
| 71 | POST | `/api/rooms` | Room.create | MANAGE_ROOMS | rooms.js:10 `createRoom` ← pages/structure/AcademicStructurePage.jsx |
| 72 | GET | `/api/rooms` | Room.list | OWNER, ORG_ADMIN, BRANCH_MANAGER, STAFF | rooms.js:9 `listRooms` ← pages/structure/AcademicStructurePage.jsx, pages/timetable/TimetablePage.jsx |
| 73 | GET | `/api/rooms/{id}` | Room.get | OWNER, ORG_ADMIN, BRANCH_MANAGER, STAFF | **none** |
| 74 | PUT | `/api/rooms/{id}` | Room.update | MANAGE_ROOMS | rooms.js:11 `updateRoom` ← pages/structure/AcademicStructurePage.jsx |
| 75 | POST | `/api/schedule-templates` | ScheduleTemplate.create | MANAGE_SCHEDULE_TEMPLATES | scheduleTemplates.js:18 `createTemplate` ← components/timetable/TemplatesTab.jsx |
| 76 | GET | `/api/schedule-templates` | ScheduleTemplate.list | Desk roles | scheduleTemplates.js:12 `listTemplates` ← components/timetable/TemplatesTab.jsx |
| 77 | GET | `/api/schedule-templates/{id}` | ScheduleTemplate.get | Desk roles | **none** |
| 78 | PUT | `/api/schedule-templates/{id}` | ScheduleTemplate.update | MANAGE_SCHEDULE_TEMPLATES | scheduleTemplates.js:24 `updateTemplate` ← components/timetable/TemplatesTab.jsx |
| 79 | POST | `/api/sessions` | Session.create | MANAGE_SESSIONS | sessions.js:23 `createSession` ← pages/timetable/TimetablePage.jsx |
| 80 | GET | `/api/sessions` | Session.list | Any signed-in (auto-scoped by role) | sessions.js:12 `listSessions` ← hooks/useSessionsBetween.js, pages/attendance/AttendancePage.jsx |
| 81 | GET | `/api/sessions/{id}` | Session.get | Any in scope | sessions.js:14 `getSession` ← components/plans/UnentitledTab.jsx, pages/attendance/MyAttendancePage.jsx |
| 82 | POST | `/api/sessions/{id}/cancel` | Session.cancel | MANAGE_SESSIONS | sessions.js:24 `cancelSession` ← pages/timetable/TimetablePage.jsx |
| 83 | POST | `/api/sessions/{id}/reschedule` | Session.reschedule | MANAGE_SESSIONS | sessions.js:25 `rescheduleSession` ← pages/timetable/TimetablePage.jsx |
| 84 | POST | `/api/sessions/{id}/substitute` | Session.substitute | MANAGE_SESSIONS | sessions.js:31 `substituteTeacher` ← pages/timetable/TimetablePage.jsx |
| 85 | GET | `/api/sessions/stats` | SessionStats.stats | RUN_REPORTS | sessions.js:45 `getSessionStats` ← hooks/useSchoolDashboard.js, pages/reports/ReportsPage.jsx |
| 86 | GET | `/api/sessions/my-stats` | SessionStats.myStats | TEACHER | sessions.js:54 `getMyStats` ← hooks/useTeacherDashboard.js |
| 87 | PUT | `/api/sessions/teachers/{id}/availability` | Teacher.setAvailability | Admins or that teacher | sessions.js:64 `setAvailability` ← components/timetable/AvailabilityModal.jsx |
| 88 | GET | `/api/sessions/teachers/{id}/availability` | Teacher.getAvailability | Admins or that teacher | sessions.js:63 `getAvailability` ← components/timetable/AvailabilityModal.jsx |
| 89 | GET | `/api/sessions/teachers/load` | Teacher.load | RUN_REPORTS | sessions.js:51 `getTeacherLoad` ← pages/reports/ReportsPage.jsx |

## Attendance (6)

| # | Method | Path | Controller.method | Who may call it | Frontend today |
|---|---|---|---|---|---|
| 90 | GET | `/api/sessions/{sessionId}/attendance` | Attendance.view | The session's teacher, admins, MARK_ATTENDANCE in branch | attendance.js:9 `getAttendance` ← pages/attendance/AttendancePage.jsx |
| 91 | PUT | `/api/sessions/{sessionId}/attendance` | Attendance.mark | The session's teacher, MARK_ATTENDANCE in branch | attendance.js:11 `markAttendance` ← pages/attendance/AttendancePage.jsx, utils/labels.js |
| 92 | POST | `/api/sessions/{sessionId}/attendance/submit` | Attendance.submit | Same (Idempotency-Key) | attendance.js:18 `submitAttendance` ← pages/attendance/AttendancePage.jsx |
| 93 | POST | `/api/sessions/{sessionId}/attendance/corrections` | Attendance.correct | OWNER, ORG_ADMIN, STAFF (not teachers) | attendance.js:29 `correctAttendance` ← pages/attendance/AttendancePage.jsx |
| 94 | GET | `/api/attendance/students/{studentId}/summary` | Attendance.summary | Admins, self, guardian | attendance.js:38 `getAttendanceSummary` ← hooks/useFamilyDashboard.js, pages/attendance/MyAttendancePage.jsx |
| 95 | GET | `/api/attendance/students/{studentId}` | Attendance.history | Admins, self, guardian | attendance.js:37 `getStudentAttendance` ← pages/attendance/MyAttendancePage.jsx |

## Student plans (13)

| # | Method | Path | Controller.method | Who may call it | Frontend today |
|---|---|---|---|---|---|
| 96 | GET | `/api/renewal-requests` | RenewalRequest.list | OWNER, ORG_ADMIN | subscriptions.js:61 `listRenewalRequests` ← components/plans/RequestsTab.jsx, pages/plans/StudentPlansPage.jsx |
| 97 | POST | `/api/renewal-requests/{id}/approve` | RenewalRequest.approve | OWNER, ORG_ADMIN | subscriptions.js:68 `approveRenewalRequest` ← components/plans/RequestsTab.jsx |
| 98 | POST | `/api/renewal-requests/{id}/reject` | RenewalRequest.reject | OWNER, ORG_ADMIN | subscriptions.js:69 `rejectRenewalRequest` ← components/plans/RequestsTab.jsx |
| 99 | POST | `/api/subscriptions` | Subscription.create | MANAGE_SUBSCRIPTIONS | subscriptions.js:16 `createSubscription` ← components/fees/StudentPlan.jsx |
| 100 | GET | `/api/subscriptions/stats` | Subscription.stats | RUN_REPORTS | subscriptions.js:28 `getSubscriptionStats` ← hooks/useSchoolDashboard.js, pages/reports/ReportsPage.jsx |
| 101 | GET | `/api/subscriptions` | Subscription.list | OWNER, ORG_ADMIN | subscriptions.js:36 `listSubscriptions` ← components/fees/StudentPlan.jsx, components/plans/AllPlansTab.jsx |
| 102 | GET | `/api/subscriptions/{id}` | Subscription.get | Admins, the student, a guardian | subscriptions.js:39 `getSubscription` ← components/plans/RequestsTab.jsx, components/settings/BillingSettingsTab.jsx |
| 103 | GET | `/api/subscriptions/student/{studentId}` | Subscription.currentOf | Admins, self, guardian | subscriptions.js:9 `getStudentSubscription` ← components/fees/StudentPlan.jsx, hooks/useFamilyDashboard.js |
| 104 | GET | `/api/subscriptions/entitlements` | Subscription.entitlements | INTERNAL (refused to browsers) | not called (must stay so) |
| 105 | POST | `/api/subscriptions/{id}/renew` | Subscription.renew | Admins (MANAGE_SUBSCRIPTIONS) -> 200; PARENT/STUDENT -> 202 | subscriptions.js:22 `renewSubscription` ← components/fees/StudentPlan.jsx |
| 106 | POST | `/api/subscriptions/plan-requests` | Subscription.requestPlan | PARENT, STUDENT | subscriptions.js:54 `requestPlan` ← pages/family/MyPlansPage.jsx |
| 107 | GET | `/api/subscriptions/unentitled` | UnentitledAttendance.queue | OWNER, ORG_ADMIN | subscriptions.js:77 `listUnentitled` ← components/plans/UnentitledTab.jsx, pages/plans/StudentPlansPage.jsx |
| 108 | POST | `/api/subscriptions/unentitled/{id}/resolve` | UnentitledAttendance.resolve | OWNER, ORG_ADMIN | subscriptions.js:78 `resolveUnentitled` ← components/plans/UnentitledTab.jsx |

## Family money (17)

| # | Method | Path | Controller.method | Who may call it | Frontend today |
|---|---|---|---|---|---|
| 109 | POST | `/api/charges` | Charge.create | RECORD_PAYMENT | finance.js:40 `createCharge` ← pages/fees/FeesPage.jsx |
| 110 | POST | `/api/charges/installment-plan` | Charge.createPlan | RECORD_PAYMENT | finance.js:65 `createInstallmentPlan` ← components/fees/InstallmentPlanModal.jsx |
| 111 | GET | `/api/charges` | Charge.list | VIEW_FINANCE | finance.js:48 `listCharges` ← components/fees/ChargesTable.jsx, hooks/useSchoolCurrency.js |
| 112 | GET | `/api/charges/{id}` | Charge.get | VIEW_FINANCE | **none** |
| 113 | POST | `/api/charges/{id}/void` | Charge.voidCharge | OWNER, ORG_ADMIN | finance.js:51 `voidCharge` ← pages/fees/FeesPage.jsx |
| 114 | POST | `/api/charges/{id}/allocations` | Charge.allocate | OWNER, ORG_ADMIN | finance.js:58 `allocatePayment` ← components/fees/AllocateModal.jsx |
| 115 | GET | `/api/finance/summary` | Finance.summary | OWNER, ORG_ADMIN | finance.js:27 `getFinanceSummary` ← components/fees/FinanceSummary.jsx, hooks/useSchoolCurrency.js |
| 116 | GET | `/api/finance/debtors` | Finance.debtors | VIEW_FINANCE | finance.js:31 `getDebtors` ← pages/fees/FeesPage.jsx, pages/reports/ReportsPage.jsx |
| 117 | POST | `/api/payments` | Payment.record | RECORD_PAYMENT (Idempotency-Key) | finance.js:76 `recordPayment` ← pages/fees/FeesPage.jsx, utils/labels.js |
| 118 | GET | `/api/payments/summary` | Payment.summary | VIEW_FINANCE | finance.js:83 `getPaymentSummary` ← hooks/useSchoolDashboard.js, pages/fees/FeesPage.jsx |
| 119 | GET | `/api/payments/{id}` | Payment.get | VIEW_FINANCE | **none** |
| 120 | GET | `/api/payments` | Payment.list | VIEW_FINANCE | finance.js:80 `listPayments` ← components/fees/AllocateModal.jsx, components/fees/PaymentsTable.jsx |
| 121 | POST | `/api/receipts` | Receipt.issue | RECORD_PAYMENT | finance.js:96 `issueReceipt` ← components/fees/ReceiptDialog.jsx |
| 122 | GET | `/api/receipts/{id}` | Receipt.get | RECORD_PAYMENT or VIEW_FINANCE, or the student/guardian | finance.js:104 `getReceipt` ← components/fees/ReceiptDialog.jsx |
| 123 | GET | `/api/receivables/students/{studentId}/balance` | Receivables.balance | VIEW_FINANCE | finance.js:88 `getStudentBalance` ← pages/fees/FeesPage.jsx |
| 124 | GET | `/api/receivables/students/{studentId}/family-balance` | Receivables.familyBalance | VIEW_FINANCE, or the student/guardian | finance.js:91 `getFamilyBalance` ← hooks/useFamilyDashboard.js, hooks/useSchoolCurrency.js |
| 125 | GET | `/api/receivables/debtors` | Receivables.debtors | VIEW_FINANCE | **none** |

## Notifications (7)

| # | Method | Path | Controller.method | Who may call it | Frontend today |
|---|---|---|---|---|---|
| 126 | GET | `/api/notifications` | Notification.list | Any signed-in (own) | notifications.js:20 `listNotifications` ← components/layout/NotificationsMenu.jsx, hooks/useFamilyDashboard.js |
| 127 | GET | `/api/notifications/unread-count` | Notification.unreadCount | Any signed-in | notifications.js:23 `getUnreadCount` ← hooks/useUnreadCount.js |
| 128 | POST | `/api/notifications/{id}/read` | Notification.markRead | Any signed-in (own) | notifications.js:26 `markNotificationRead` ← components/layout/NotificationsMenu.jsx, pages/notifications/NotificationsPage.jsx |
| 129 | POST | `/api/notifications/read-all` | Notification.markAllRead | Any signed-in | notifications.js:29 `markAllNotificationsRead` ← components/layout/NotificationsMenu.jsx, pages/notifications/NotificationsPage.jsx |
| 130 | POST | `/api/notifications/broadcast` | Notification.broadcast | OWNER, ORG_ADMIN | notifications.js:36 `broadcastNotice` ← components/notifications/NoticeComposer.jsx |
| 131 | GET | `/api/notifications/preferences` | Notification.preferences | Any signed-in | notifications.js:43 `getPreferences` ← components/settings/NotificationsSettingsTab.jsx |
| 132 | PUT | `/api/notifications/preferences` | Notification.updatePreferences | Any signed-in | notifications.js:44 `updatePreferences` ← components/settings/NotificationsSettingsTab.jsx |

## Audit trails (5)

| # | Method | Path | Controller.method | Who may call it | Frontend today |
|---|---|---|---|---|---|
| 133 | GET | `/api/users/audit` | UserAudit.list | OWNER, ORG_ADMIN | users.js:32 `listUserAudit` ← hooks/useSchoolDashboard.js, pages/people/UsersPage.jsx |
| 134 | GET | `/api/organization/audit` | OrganizationAudit.list | OWNER, ORG_ADMIN | organization.js:55 `listOrganizationAudit` ← components/settings/ActivitySettingsTab.jsx, hooks/useSchoolDashboard.js |
| 135 | GET | `/api/academic/audit` | CourseAudit.list | OWNER, ORG_ADMIN | structure.js:73 `listAcademicAudit` ← hooks/useSchoolDashboard.js, pages/structure/AcademicStructurePage.jsx |
| 136 | GET | `/api/sessions/audit` | SessionAudit.list | OWNER, ORG_ADMIN | sessions.js:71 `listSessionAudit` ← hooks/useSchoolDashboard.js, pages/timetable/TimetablePage.jsx |
| 137 | GET | `/api/finance/audit` | FinanceAudit.list | OWNER, ORG_ADMIN | finance.js:110 `listFinanceAudit` ← pages/fees/FeesPage.jsx |

## Public site & signup (8)

| # | Method | Path | Controller.method | Who may call it | Frontend today |
|---|---|---|---|---|---|
| 138 | GET | `/api/public/schools` | PublicDirectory.list | Open | schools.js:51 `listPublicSchools` ← hooks/useAsync.js, hooks/usePublicSchools.js |
| 139 | GET | `/api/public/schools/{slug}` | PublicDirectory.profile | Open | schools.js:57 `getPublicSchool` ← hooks/usePublicSchools.js |
| 140 | GET | `/api/public/schools/{slug}/login` | PublicDirectory.forLogin | Open | schools.js:70 `getSchoolForLogin` ← components/auth/SchoolSelect.jsx, hooks/useSchoolChoice.js |
| 141 | GET | `/api/public/media/schools/{slug}/{file:.+}` | PublicMedia.school | Open | **none** |
| 142 | GET | `/api/public/pricing` | PublicPricing.pricing | Open | pricing.js:10 `getPublicPricing` ← components/landing/PricingSection.jsx |
| 143 | POST | `/api/signup` | Signup.signup | Open | signup.js:20 `registerSchool` ← components/landing/Navbar.jsx, components/landing/PricingSection.jsx |
| 144 | POST | `/api/signup/verify` | Signup.verify | Open | signup.js:23 `verifySignupToken` ← pages/auth/VerifySignupPage.jsx |
| 145 | POST | `/api/signup/resend` | Signup.resend | Open | signup.js:25 `resendVerification` ← pages/auth/SignupPage.jsx, pages/auth/VerifySignupPage.jsx |

## Platform console (45)

| # | Method | Path | Controller.method | Who may call it | Frontend today |
|---|---|---|---|---|---|
| 146 | POST | `/api/platform/login` | PlatformAuth.login | Open (platform login) | auth.js:62 `login` ← context/AuthContext.jsx |
| 147 | GET | `/api/platform/organizations/{organizationId}/subscription` | PlatformCommercial.subscription | PLATFORM_ADMIN | **none** |
| 148 | PUT | `/api/platform/organizations/{organizationId}/subscription/band` | PlatformCommercial.assignBand | PLATFORM_ADMIN | platform.js:61 `assignBand` ← components/superadmin/SchoolBillingTab.jsx |
| 149 | PUT | `/api/platform/organizations/{organizationId}/subscription/interval` | PlatformCommercial.setInterval | PLATFORM_ADMIN | platform.js:64 `setBillingInterval` ← components/superadmin/SchoolBillingTab.jsx |
| 150 | POST | `/api/platform/organizations/{organizationId}/subscription/intro-price` | PlatformCommercial.setIntroPrice | PLATFORM_ADMIN | platform.js:66 `setIntroPrice` ← components/superadmin/SchoolBillingTab.jsx |
| 151 | POST | `/api/platform/organizations/{organizationId}/subscription/suspend` | PlatformCommercial.suspend | PLATFORM_ADMIN | platform.js:68 `suspendSubscription` ← components/superadmin/SchoolBillingTab.jsx |
| 152 | POST | `/api/platform/organizations/{organizationId}/subscription/restore` | PlatformCommercial.restore | PLATFORM_ADMIN | platform.js:70 `restoreSubscription` ← components/superadmin/SchoolBillingTab.jsx |
| 153 | POST | `/api/platform/organizations/{organizationId}/subscription/cancel` | PlatformCommercial.cancel | PLATFORM_ADMIN | platform.js:72 `cancelSubscription` ← components/superadmin/SchoolBillingTab.jsx |
| 154 | GET | `/api/platform/organizations/{organizationId}/invoices` | PlatformCommercial.listInvoices | PLATFORM_ADMIN | platform.js:74 `listInvoices` ← components/settings/BillingSettingsTab.jsx, components/superadmin/SchoolBillingTab.jsx |
| 155 | POST | `/api/platform/organizations/{organizationId}/invoices` | PlatformCommercial.draftInvoice | PLATFORM_ADMIN | platform.js:77 `draftInvoice` ← components/superadmin/SchoolBillingTab.jsx |
| 156 | POST | `/api/platform/organizations/{organizationId}/invoices/{invoiceId}/issue` | PlatformCommercial.issueInvoice | PLATFORM_ADMIN | platform.js:79 `issueInvoice` ← components/superadmin/SchoolBillingTab.jsx |
| 157 | POST | `/api/platform/organizations/{organizationId}/invoices/{invoiceId}/pay` | PlatformCommercial.markInvoicePaid | PLATFORM_ADMIN | platform.js:81 `markInvoicePaid` ← components/superadmin/SchoolBillingTab.jsx |
| 158 | POST | `/api/platform/organizations/{organizationId}/invoices/{invoiceId}/void` | PlatformCommercial.voidInvoice | PLATFORM_ADMIN | platform.js:83 `voidInvoice` ← components/superadmin/SchoolBillingTab.jsx |
| 159 | GET | `/api/platform/organizations/search` | PlatformConsole.search | PLATFORM_ADMIN | platform.js:25 `searchSchools` ← components/superadmin/PlatformNoticeModal.jsx, hooks/useServerTable.js |
| 160 | GET | `/api/platform/organizations/{id}/overview` | PlatformConsole.overview | PLATFORM_ADMIN | platform.js:27 `getSchoolOverview` ← components/ui/AsyncView.jsx, pages/superadmin/SchoolDetailPage.jsx |
| 161 | GET | `/api/platform/organizations/{id}/usage` | PlatformConsole.usage | PLATFORM_ADMIN | **none** |
| 162 | GET | `/api/platform/organizations/{id}/lifecycle` | PlatformConsole.lifecycle | PLATFORM_ADMIN | **none** |
| 163 | PATCH | `/api/platform/organizations/{id}` | PlatformConsole.update | PLATFORM_ADMIN | platform.js:36 `updateSchool` ← components/superadmin/SchoolProfileTab.jsx |
| 164 | PATCH | `/api/platform/organizations/{id}/slug` | PlatformConsole.changeSlug | PLATFORM_ADMIN | platform.js:38 `changeSlug` ← components/superadmin/SchoolProfileTab.jsx |
| 165 | PATCH | `/api/platform/organizations/{id}/directory` | PlatformConsole.directory | PLATFORM_ADMIN | platform.js:45 `controlDirectory` ← components/superadmin/SchoolLifecycleTab.jsx, pages/superadmin/DirectoryPage.jsx |
| 166 | PUT | `/api/platform/organizations/{id}/logo` | PlatformConsole.replaceLogo | PLATFORM_ADMIN | platform.js:55 `uploadSchoolMedia` ← components/superadmin/SchoolMediaSection.jsx |
| 167 | DELETE | `/api/platform/organizations/{id}/logo` | PlatformConsole.removeLogo | PLATFORM_ADMIN | platform.js:57 `removeSchoolMedia` ← components/superadmin/SchoolMediaSection.jsx |
| 168 | PUT | `/api/platform/organizations/{id}/cover` | PlatformConsole.replaceCover | PLATFORM_ADMIN | platform.js:55 `uploadSchoolMedia` ← components/superadmin/SchoolMediaSection.jsx |
| 169 | DELETE | `/api/platform/organizations/{id}/cover` | PlatformConsole.removeCover | PLATFORM_ADMIN | platform.js:57 `removeSchoolMedia` ← components/superadmin/SchoolMediaSection.jsx |
| 170 | POST | `/api/platform/organizations/{id}/gallery` | PlatformConsole.addPhoto | PLATFORM_ADMIN | platform.js:55 `uploadSchoolMedia` ← components/superadmin/SchoolMediaSection.jsx |
| 171 | DELETE | `/api/platform/organizations/{id}/gallery/{file}` | PlatformConsole.removePhoto | PLATFORM_ADMIN | platform.js:57 `removeSchoolMedia` ← components/superadmin/SchoolMediaSection.jsx |
| 172 | GET | `/api/platform/signups` | PlatformConsole.signupQueue | PLATFORM_ADMIN | platform.js:95 `listSignups` ← pages/superadmin/SignupsPage.jsx |
| 173 | POST | `/api/platform/signups/{id}/verify` | PlatformConsole.verifySignup | PLATFORM_ADMIN | platform.js:98 `verifySignup` ← pages/superadmin/SignupsPage.jsx |
| 174 | POST | `/api/platform/signups/{id}/approve` | PlatformConsole.approveSignup | PLATFORM_ADMIN | platform.js:100 `approveSignup` ← pages/superadmin/SignupsPage.jsx |
| 175 | POST | `/api/platform/signups/{id}/reject` | PlatformConsole.rejectSignup | PLATFORM_ADMIN | platform.js:102 `rejectSignup` ← pages/superadmin/SignupsPage.jsx |
| 176 | GET | `/api/platform/stats` | PlatformConsole.stats | PLATFORM_ADMIN | platform.js:117 `getPlatformStats` ← hooks/usePlatformAlerts.js, pages/superadmin/SignupsPage.jsx |
| 177 | GET | `/api/platform/stats/growth` | PlatformConsole.growth | PLATFORM_ADMIN | platform.js:119 `getGrowth` ← pages/dashboard/SuperAdminDashboard.jsx |
| 178 | GET | `/api/platform/audit` | PlatformConsole.audit | PLATFORM_ADMIN | platform.js:122 `searchAudit` ← components/superadmin/SchoolActivityTab.jsx, pages/superadmin/AuditPage.jsx |
| 179 | POST | `/api/platform/organizations/{id}/owner` | PlatformOrganization.provisionOwner | PLATFORM_ADMIN | platform.js:33 `provisionOwner` ← components/superadmin/CreateSchoolModal.jsx, components/superadmin/SchoolLifecycleTab.jsx |
| 180 | POST | `/api/platform/organizations/{id}/offboard/confirm` | PlatformOrganization.confirmOffboard | PLATFORM_ADMIN | platform.js:88 `confirmOffboarding` ← components/superadmin/SchoolLifecycleTab.jsx |
| 181 | POST | `/api/platform/organizations/{id}/purge` | PlatformOrganization.purge | PLATFORM_ADMIN | platform.js:90 `purgeSchool` ← components/superadmin/SchoolLifecycleTab.jsx |
| 182 | POST | `/api/platform/organizations` | PlatformOrganization.create | PLATFORM_ADMIN | platform.js:30 `createSchool` ← components/superadmin/CreateSchoolModal.jsx |
| 183 | PATCH | `/api/platform/organizations/{id}/status` | PlatformOrganization.updateStatus | PLATFORM_ADMIN | platform.js:41 `setSchoolStatus` ← components/superadmin/SchoolLifecycleTab.jsx, pages/superadmin/SchoolsPage.jsx |
| 184 | GET | `/api/platform/organizations` | PlatformOrganization.list | PLATFORM_ADMIN | **none** |
| 185 | GET | `/api/platform/organizations/{id}` | PlatformOrganization.get | PLATFORM_ADMIN | **none** |
| 186 | GET | `/api/platform/plans` | PlatformPlan.catalog | PLATFORM_ADMIN | platform.js:126 `listPlans` ← components/superadmin/SchoolBillingTab.jsx, pages/superadmin/PlansPage.jsx |
| 187 | POST | `/api/platform/plans/{planId}/bands` | PlatformPlan.createBand | PLATFORM_ADMIN | platform.js:128 `createBand` ← pages/superadmin/PlansPage.jsx |
| 188 | PATCH | `/api/platform/plans/bands/{bandId}` | PlatformPlan.editBand | PLATFORM_ADMIN | platform.js:130 `editBand` ← pages/superadmin/PlansPage.jsx |
| 189 | POST | `/api/platform/plans/bands/{bandId}/retire` | PlatformPlan.retireBand | PLATFORM_ADMIN | platform.js:132 `retireBand` ← pages/superadmin/PlansPage.jsx |
| 190 | POST | `/api/platform/plans/bands/{bandId}/default` | PlatformPlan.setDefault | PLATFORM_ADMIN | platform.js:134 `setDefaultBand` ← pages/superadmin/PlansPage.jsx |

## Frontend calls that hit a route version 7 does not have

| File:line | Wrapper | Call | Why it is stale |
|---|---|---|---|
| courses.js:28 | `getCourseRoster` | GET `/api/courses/{id}/roster` | moved to /api/groups/{groupId}/... |
| courses.js:31 | `enrollInCourse` | POST `/api/courses/{id}/enrollments` | moved to /api/groups/{groupId}/... |
| courses.js:32 | `withdrawFromCourse` | DELETE `/api/courses/{id}/enrollments/{id}` | moved to /api/groups/{groupId}/... |
| platform.js:113 | `sendPlatformNotice` | POST `/api/platform/notices` | no such route in v7 (was added to the old backend only) |
| structure.js:13 | `listLevels` | GET `/api/levels` | academic structure removed in v7 |
| structure.js:14 | `createLevel` | POST `/api/levels` | academic structure removed in v7 |
| structure.js:15 | `updateLevel` | PATCH `/api/levels/{id}` | academic structure removed in v7 |
| structure.js:19 | `listSubjects` | GET `/api/subjects` | academic structure removed in v7 |
| structure.js:20 | `createSubject` | POST `/api/subjects` | academic structure removed in v7 |
| structure.js:21 | `updateSubject` | PATCH `/api/subjects/{id}` | academic structure removed in v7 |
| structure.js:25 | `listYears` | GET `/api/academic-years` | academic structure removed in v7 |
| structure.js:28 | `getCurrentYear` | GET `/api/academic-years/current` | academic structure removed in v7 |
| structure.js:29 | `createYear` | POST `/api/academic-years` | academic structure removed in v7 |
| structure.js:30 | `updateYear` | PATCH `/api/academic-years/{id}` | academic structure removed in v7 |
| structure.js:31 | `activateYear` | POST `/api/academic-years/{id}/activate` | academic structure removed in v7 |
| structure.js:32 | `closeYear` | POST `/api/academic-years/{id}/close` | academic structure removed in v7 |
| structure.js:36 | `listTerms` | GET `/api/terms` | academic structure removed in v7 |
| structure.js:37 | `createTerm` | POST `/api/terms` | academic structure removed in v7 |
| structure.js:38 | `updateTerm` | PATCH `/api/terms/{id}` | academic structure removed in v7 |
| structure.js:39 | `closeTerm` | POST `/api/terms/{id}/close` | academic structure removed in v7 |
| structure.js:40 | `reopenTerm` | POST `/api/terms/{id}/reopen` | academic structure removed in v7 |
| structure.js:44 | `listClasses` | GET `/api/classes` | academic structure removed in v7 |
| structure.js:45 | `getClass` | GET `/api/classes/{id}` | academic structure removed in v7 |
| structure.js:46 | `createClass` | POST `/api/classes` | academic structure removed in v7 |
| structure.js:47 | `updateClass` | PATCH `/api/classes/{id}` | academic structure removed in v7 |
| structure.js:48 | `archiveClass` | POST `/api/classes/{id}/archive` | academic structure removed in v7 |
| structure.js:50 | `listClassSubjects` | GET `/api/classes/{id}/subjects` | academic structure removed in v7 |
| structure.js:51 | `addClassSubject` | POST `/api/classes/{id}/subjects` | academic structure removed in v7 |
| structure.js:53 | `updateClassSubject` | PATCH `/api/classes/{id}/subjects/{id}` | academic structure removed in v7 |
| structure.js:54 | `removeClassSubject` | DELETE `/api/classes/{id}/subjects/{id}` | academic structure removed in v7 |
| structure.js:58 | `getRoster` | GET `/api/classes/{id}/roster` | academic structure removed in v7 |
| structure.js:59 | `enrollInClass` | POST `/api/classes/{id}/enrollments` | academic structure removed in v7 |
| structure.js:60 | `withdrawFromClass` | DELETE `/api/classes/{id}/enrollments/{id}` | academic structure removed in v7 |
| structure.js:61 | `transferToClass` | POST `/api/classes/{id}/transfers` | academic structure removed in v7 |
| structure.js:62 | `getPlacements` | GET `/api/students/{id}/placements` | academic structure removed in v7 |
| structure.js:77 | `getQualifications` | GET `/api/teachers/{id}/subjects` | academic structure removed in v7 |
| structure.js:78 | `setQualifications` | PUT `/api/teachers/{id}/subjects` | academic structure removed in v7 |
