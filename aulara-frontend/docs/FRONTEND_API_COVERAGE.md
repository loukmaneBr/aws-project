# Frontend API coverage — all 190 routes of backend v7

Generated 2026-10-10 by a script (`scripts/audit/`) that reads the Java controllers of the v7 zip, the frontend's `src/api` modules and the screens. **One row per backend route.**

- **Controller.method** — the Java class and method (the five audit controllers inherit `list` from `AbstractAuditController`).
- **Frontend function** — `object.method` in `src/api`, with the file and line of its definition. The function name equals the Java method name and the object is `<controller>Api` for every row (see the name check in `docs/STEP17_NAME_CHECK.txt`).
- **Screens** — the app routes whose pages (through the components and hooks they import) call the function. `/app/structure/:section` is Rooms, Holidays and History.
- **Roles tested** — who was measured on this route: the roles that have the screen in their sidebar (the Step 16 walk of 12 experiences) plus the principals the 85-probe backend matrix measured on exactly this route. Codes: PUB public visitor · OWN owner · ADM org admin · BM branch manager with capabilities · BM0 branch manager without · REC staff reception · FIN staff finance · STF0 staff without capabilities · TCH teacher · PAR parent · STU adult student · PLT platform operator.
- **Status** — `OK` wired and used by a screen · `OK (function only: …)` wrapped under its Java name but no screen needs it (reason given) · `OK (absolute URL …)` the picture route, used by the browser from the URLs the server sends · `OK, with limitation (Dn)` used by a screen, but part of it is deliberately not offered, said in one line (the decision is recorded in `docs/DEFERRED.md`) · `internal-not-called` refused to browsers, never called.

| # | Method | Path | Controller.method | Frontend function | File:line | Screens | Roles tested | Status |
|---|---|---|---|---|---|---|---|---|
| 1 | POST | `/api/users/login` | AuthController.login | `authApi.login` | api/authApi.js:127 | `sign-in` | PUB OWN ADM BM BM0 REC FIN STF0 TCH PAR STU PLT | OK |
| 2 | POST | `/api/users/refresh` | AuthController.refresh | `authApi.refresh` | api/authApi.js:135 | `sign-in` | PUB OWN ADM BM BM0 REC FIN STF0 TCH PAR STU PLT | OK |
| 3 | POST | `/api/users/logout` | AuthController.logout | `authApi.logout` | api/authApi.js:142 | `sign-in` | PUB OWN ADM BM BM0 REC FIN STF0 TCH PAR STU PLT | OK |
| 4 | POST | `/api/users/me/password` | AuthController.changePassword | `authApi.changePassword` | api/authApi.js:150 | `/app/settings` | OWN ADM BM BM0 REC FIN STF0 TCH PAR STU | OK |
| 5 | POST | `/api/users/forgot-password` | AuthController.forgotPassword | `authApi.forgotPassword` | api/authApi.js:157 | `/forgot-password` | PUB | OK |
| 6 | POST | `/api/users/reset-password` | AuthController.resetPassword | `authApi.resetPassword` | api/authApi.js:165 | `/reset` `/reset-password` | PUB | OK |
| 7 | GET | `/api/users/me` | AuthController.me | `authApi.me` | api/authApi.js:171 | `sign-in` | PUB OWN ADM BM BM0 REC FIN STF0 TCH PAR STU PLT | OK |
| 8 | PATCH | `/api/users/me` | AuthController.updateMe | `authApi.updateMe` | api/authApi.js:178 | `/app/settings` | OWN ADM BM BM0 REC FIN STF0 TCH PAR STU | OK |
| 9 | POST | `/api/users` | UserAdminController.create | `userAdminApi.create` | api/userAdminApi.js:113 | `/app/fees` `/app/users` `/app/teachers` | OWN ADM BM BM0 REC FIN STF0 | OK |
| 10 | PATCH | `/api/users/{id}` | UserAdminController.update | `userAdminApi.update` | api/userAdminApi.js:122 | `/app/fees` `/app/users` `/app/teachers` | OWN ADM BM BM0 REC FIN STF0 | OK |
| 11 | PATCH | `/api/users/{id}/capabilities` | UserAdminController.updateCapabilities | `userAdminApi.updateCapabilities` | api/userAdminApi.js:130 | `/app/fees` `/app/users` `/app/teachers` | OWN ADM | OK, with limitation (D41): offered for STAFF and BRANCH_MANAGER only: a teacher gets no capabilities (business rule) |
| 12 | DELETE | `/api/users/{id}` | UserAdminController.deactivate | `userAdminApi.deactivate` | api/userAdminApi.js:137 | `/app/users` `/app/teachers` | OWN ADM BM BM0 REC FIN STF0 | OK |
| 13 | POST | `/api/users/{id}/reactivate` | UserAdminController.reactivate | `userAdminApi.reactivate` | api/userAdminApi.js:144 | `/app/users` `/app/teachers` | OWN ADM BM BM0 REC FIN STF0 | OK |
| 14 | GET | `/api/users` | UserAdminController.search | `userAdminApi.search` | api/userAdminApi.js:154 | `/app/enrollment` `/app/courses` `/app/my-classes` `/app/notifications` +5 | OWN ADM BM BM0 REC FIN STF0 | OK |
| 15 | GET | `/api/users/capabilities/catalog` | UserAdminController.capabilityCatalog | `userAdminApi.capabilityCatalog` | api/userAdminApi.js:163 | `/app/fees` `/app/users` `/app/teachers` | OWN ADM | OK |
| 16 | GET | `/api/users/{id}/detail` | UserAdminController.detail | `userAdminApi.detail` | api/userAdminApi.js:171 | `/app/fees` `/app/users` `/app/teachers` | OWN ADM BM BM0 REC FIN STF0 | OK |
| 17 | PUT | `/api/users/students/{studentId}/guardians` | UserAdminController.replaceGuardians | `userAdminApi.replaceGuardians` | api/userAdminApi.js:180 | `/app/fees` `/app/users` `/app/teachers` | OWN ADM | OK |
| 18 | GET | `/api/users/stats` | UserAdminController.stats | `userAdminApi.stats` | api/userAdminApi.js:187 | `/app` `/app/reports` | OWN ADM BM FIN | OK, with limitation (D16): Reports and the dashboard figures are hidden from people limited to branches, so the school-wide numbers are never shown to them |
| 19 | POST | `/api/users/imports` | UserImportController.upload | `userImportApi.upload` | api/userImportApi.js:81 | `/app/users` `/app/teachers` | OWN ADM BM BM0 REC FIN STF0 | OK |
| 20 | GET | `/api/users/imports/{jobId}` | UserImportController.get | `userImportApi.get` | api/userImportApi.js:93 | `/app/users` `/app/teachers` | OWN ADM BM BM0 REC FIN STF0 | OK |
| 21 | POST | `/api/users/imports/{jobId}/confirm` | UserImportController.confirm | `userImportApi.confirm` | api/userImportApi.js:100 | `/app/users` `/app/teachers` | OWN ADM BM BM0 REC FIN STF0 | OK |
| 22 | GET | `/api/users/imports` | UserImportController.history | `userImportApi.history` | api/userImportApi.js:108 | `/app/users` `/app/teachers` | OWN ADM | OK |
| 23 | GET | `/api/users/{id}` | UserLookupController.getUser | `userLookupApi.getUser` | api/userLookupApi.js:32 | `/app/my-plans` `/app/fees` `/app/subscriptions` `/app/users` +3 | OWN ADM BM BM0 REC FIN STF0 PAR STU | OK |
| 24 | GET | `/api/users/ids` | UserLookupController.idsByRole | `userLookupApi.idsByRole` | api/userLookupApi.js:40 | — | OWN ADM (the other 9 school roles and PLT refused 403) | OK (function only: an id list the notification fan-out uses; no screen needs it) |
| 25 | GET | `/api/users/parents/{parentId}/children` | UserLookupController.listChildren | `userLookupApi.listChildren` | api/userLookupApi.js:48 | `every school page` | OWN ADM BM BM0 REC FIN STF0 TCH PAR STU | OK |
| 26 | GET | `/api/users/students/{studentId}/guardians` | UserLookupController.listGuardians | `userLookupApi.listGuardians` | api/userLookupApi.js:56 | `/app/fees` `/app/users` `/app/teachers` | OWN ADM BM BM0 REC FIN STF0 | OK |
| 27 | GET | `/api/users/students/{studentId}/parent` | UserLookupController.getStudentRecipients | `userLookupApi.getStudentRecipients` | api/userLookupApi.js:64 | — | OWN ADM (the other 9 school roles and PLT refused 403) | OK (function only: the recipients resolver; the screens show the guardians list (`listGuardians`)) |
| 28 | PUT | `/api/organization/logo` | SchoolMediaController.replaceLogo | `schoolMediaApi.replaceLogo` | api/schoolMediaApi.js:29 | `/app/organization` | OWN ADM | OK |
| 29 | DELETE | `/api/organization/logo` | SchoolMediaController.removeLogo | `schoolMediaApi.removeLogo` | api/schoolMediaApi.js:32 | `/app/organization` | OWN ADM | OK |
| 30 | PUT | `/api/organization/cover` | SchoolMediaController.replaceCover | `schoolMediaApi.replaceCover` | api/schoolMediaApi.js:38 | `/app/organization` | OWN ADM | OK |
| 31 | DELETE | `/api/organization/cover` | SchoolMediaController.removeCover | `schoolMediaApi.removeCover` | api/schoolMediaApi.js:41 | `/app/organization` | OWN ADM | OK |
| 32 | POST | `/api/organization/gallery` | SchoolMediaController.addPhoto | `schoolMediaApi.addPhoto` | api/schoolMediaApi.js:48 | `/app/organization` | OWN ADM | OK |
| 33 | DELETE | `/api/organization/gallery/{file}` | SchoolMediaController.removePhoto | `schoolMediaApi.removePhoto` | api/schoolMediaApi.js:54 | `/app/organization` | OWN ADM | OK |
| 34 | POST | `/api/organization/offboard` | TenantOrganizationController.offboard | `tenantOrganizationApi.offboard` | api/tenantOrganizationApi.js:256 | `/app/organization` | OWN | OK |
| 35 | POST | `/api/organization/export` | TenantOrganizationController.export | `tenantOrganizationApi.export` | api/tenantOrganizationApi.js:249 | `/app/organization` | OWN | OK |
| 36 | GET | `/api/organization` | TenantOrganizationController.get | `tenantOrganizationApi.get` | api/tenantOrganizationApi.js:185 | `/app/organization` `every school page` | OWN ADM BM BM0 REC FIN STF0 TCH PAR STU | OK |
| 37 | PATCH | `/api/organization` | TenantOrganizationController.update | `tenantOrganizationApi.update` | api/tenantOrganizationApi.js:193 | `/app/organization` | OWN ADM | OK |
| 38 | GET | `/api/organization/subscription` | TenantOrganizationController.subscription | `tenantOrganizationApi.subscription` | api/tenantOrganizationApi.js:200 | `/app/billing` | OWN | OK |
| 39 | GET | `/api/organization/invoices` | TenantOrganizationController.invoices | `tenantOrganizationApi.invoices` | api/tenantOrganizationApi.js:207 | `/app/billing` | OWN | OK |
| 40 | GET | `/api/organization/usage` | TenantOrganizationController.usage | `tenantOrganizationApi.usage` | api/tenantOrganizationApi.js:214 | `/app/billing` | OWN ADM | OK |
| 41 | GET | `/api/organization/plans` | TenantOrganizationController.plans | `tenantOrganizationApi.plans` | api/tenantOrganizationApi.js:221 | `/app/billing` | OWN ADM | OK |
| 42 | GET | `/api/organization/branches` | TenantOrganizationController.branches | `tenantOrganizationApi.branches` | api/tenantOrganizationApi.js:228 | `/app/fees` `/app/reports` `/app/schedule` `/app/enrollment` +4 | OWN ADM BM BM0 REC FIN STF0 TCH PAR STU | OK |
| 43 | POST | `/api/organization/branches` | TenantOrganizationController.createBranch | `tenantOrganizationApi.createBranch` | api/tenantOrganizationApi.js:235 | `/app/branches` | OWN ADM | OK |
| 44 | PUT | `/api/organization/branches/{branchId}` | TenantOrganizationController.updateBranch | `tenantOrganizationApi.updateBranch` | api/tenantOrganizationApi.js:243 | `/app/branches` | OWN ADM | OK |
| 45 | POST | `/api/courses` | CourseController.create | `courseApi.create` | api/courseApi.js:44 | `/app/courses` | OWN ADM BM BM0 REC FIN STF0 | OK |
| 46 | PATCH | `/api/courses/{id}` | CourseController.patch | `courseApi.patch` | api/courseApi.js:51 | `/app/courses` | OWN ADM BM | OK |
| 47 | POST | `/api/courses/{id}/archive` | CourseController.archive | `courseApi.archive` | api/courseApi.js:57 | `/app/courses` | OWN ADM BM BM0 REC FIN STF0 | OK |
| 48 | GET | `/api/courses/{id}` | CourseController.get | `courseApi.get` | api/courseApi.js:65 | `/app/fees` `/app/users` `/app/teachers` `/app/my-plans` +5 | OWN ADM BM BM0 REC FIN STF0 TCH PAR STU | OK |
| 49 | GET | `/api/courses` | CourseController.list | `courseApi.list` | api/courseApi.js:72 | `/app/fees` `/app/attendance` `/app/enrollment` `/app/my-classes` +5 | OWN ADM BM BM0 REC FIN STF0 TCH PAR STU | OK |
| 50 | POST | `/api/groups/{groupId}/enrollments` | EnrollmentController.enroll | `enrollmentApi.enroll` | api/enrollmentApi.js:41 | `/app/enrollment` `/app/my-classes` `/app/courses` `/app/fees` +2 | OWN ADM BM REC | OK |
| 51 | DELETE | `/api/groups/{groupId}/enrollments/{studentId}` | EnrollmentController.withdraw | `enrollmentApi.withdraw` | api/enrollmentApi.js:49 | `/app/enrollment` `/app/my-classes` `/app/courses` | OWN ADM BM BM0 REC FIN STF0 TCH | OK |
| 52 | GET | `/api/groups/{groupId}/roster` | EnrollmentController.roster | `enrollmentApi.roster` | api/enrollmentApi.js:58 | `/app/enrollment` `/app/my-classes` `/app/courses` `/app/fees` +5 | OWN ADM TCH | OK |
| 53 | GET | `/api/groups/{groupId}/roster-ids` | EnrollmentController.rosterIds | — | — | — | none: all 12 principals refused 403, anonymous 401 | internal-not-called |
| 54 | GET | `/api/students/{studentId}/course-ids` | EnrollmentController.courseIdsOfStudent | — | — | — | none: all 12 principals refused 403, anonymous 401 | internal-not-called |
| 55 | GET | `/api/students/{studentId}/group-ids` | EnrollmentController.groupIdsOfStudent | — | — | — | none: all 12 principals refused 403, anonymous 401 | internal-not-called |
| 56 | GET | `/api/students/{studentId}/courses` | EnrollmentController.coursesOfStudent | `enrollmentApi.coursesOfStudent` | api/enrollmentApi.js:66 | `/app/my-courses` `/app/fees` `/app/users` `/app/teachers` +3 | OWN ADM BM BM0 REC FIN STF0 TCH PAR STU | OK |
| 57 | POST | `/api/courses/{courseId}/groups` | GroupController.create | `groupApi.create` | api/groupApi.js:50 | `/app/enrollment` `/app/courses` | OWN ADM BM BM0 REC FIN STF0 | OK, with limitation (D24): only owners and administrators add a group (a branch manager or front desk cannot list teachers to choose one) |
| 58 | GET | `/api/courses/{courseId}/groups` | GroupController.listByCourse | `groupApi.listByCourse` | api/groupApi.js:58 | `/app/enrollment` `/app/courses` `/app/fees` `/app/users` +5 | OWN ADM BM BM0 REC FIN STF0 TCH PAR STU | OK |
| 59 | PATCH | `/api/groups/{id}` | GroupController.patch | `groupApi.patch` | api/groupApi.js:65 | `/app/enrollment` `/app/courses` | OWN ADM BM | OK |
| 60 | POST | `/api/groups/{id}/archive` | GroupController.archive | `groupApi.archive` | api/groupApi.js:71 | `/app/enrollment` `/app/courses` | OWN ADM BM BM0 REC FIN STF0 | OK |
| 61 | GET | `/api/groups/{id}` | GroupController.get | `groupApi.get` | api/groupApi.js:78 | `/app/enrollment` `/app/my-classes` `/app/courses` `/app/attendance` +5 | OWN ADM BM BM0 REC FIN STF0 TCH PAR STU | OK |
| 62 | POST | `/api/sessions/{sessionId}/change-requests` | ChangeRequestController.create | `changeRequestApi.create` | api/changeRequestApi.js:46 | `/app/timetable` | TCH PAR STU | OK, with limitation (D26): CANCEL and RESCHEDULE are offered, SUBSTITUTION is not (a teacher cannot list colleagues to propose one) |
| 63 | GET | `/api/change-requests` | ChangeRequestController.list | `changeRequestApi.list` | api/changeRequestApi.js:53 | `/app` `/app/schedule` | OWN ADM BM | OK |
| 64 | POST | `/api/change-requests/{id}/approve` | ChangeRequestController.approve | `changeRequestApi.approve` | api/changeRequestApi.js:59 | `/app/schedule` | OWN ADM BM | OK |
| 65 | POST | `/api/change-requests/{id}/reject` | ChangeRequestController.reject | `changeRequestApi.reject` | api/changeRequestApi.js:65 | `/app/schedule` | OWN ADM BM BM0 REC FIN STF0 | OK |
| 66 | POST | `/api/generation/trigger` | GenerationController.trigger | `generationApi.trigger` | api/generationApi.js:36 | `/app/timetable` | TCH PAR STU | OK |
| 67 | GET | `/api/generation/ledger` | GenerationController.ledger | `generationApi.ledger` | api/generationApi.js:44 | `/app/timetable` | OWN ADM BM BM0 REC FIN STF0 | OK |
| 68 | POST | `/api/holidays` | HolidayController.create | `holidayApi.create` | api/holidayApi.js:32 | `/app/schedule` | OWN ADM BM BM0 REC FIN STF0 | OK |
| 69 | GET | `/api/holidays` | HolidayController.list | `holidayApi.list` | api/holidayApi.js:39 | `/app/schedule` | OWN ADM BM BM0 REC FIN STF0 | OK |
| 70 | DELETE | `/api/holidays/{id}` | HolidayController.delete | `holidayApi.delete` | api/holidayApi.js:45 | `/app/schedule` | OWN ADM BM | OK |
| 71 | POST | `/api/rooms` | RoomController.create | `roomApi.create` | api/roomApi.js:40 | `/app/schedule` | OWN ADM BM BM0 REC FIN STF0 | OK |
| 72 | GET | `/api/rooms` | RoomController.list | `roomApi.list` | api/roomApi.js:46 | `/app/schedule` `/app/timetable` | OWN ADM BM BM0 REC FIN STF0 | OK |
| 73 | GET | `/api/rooms/{id}` | RoomController.get | `roomApi.get` | api/roomApi.js:53 | `/app/schedule` | OWN ADM BM BM0 REC FIN STF0 | OK |
| 74 | PUT | `/api/rooms/{id}` | RoomController.update | `roomApi.update` | api/roomApi.js:60 | `/app/schedule` | OWN ADM BM | OK |
| 75 | POST | `/api/schedule-templates` | ScheduleTemplateController.create | `scheduleTemplateApi.create` | api/scheduleTemplateApi.js:63 | `/app/timetable` | TCH PAR STU | OK |
| 76 | GET | `/api/schedule-templates` | ScheduleTemplateController.list | `scheduleTemplateApi.list` | api/scheduleTemplateApi.js:69 | `/app/timetable` | OWN ADM BM BM0 REC FIN STF0 | OK |
| 77 | GET | `/api/schedule-templates/{id}` | ScheduleTemplateController.get | `scheduleTemplateApi.get` | api/scheduleTemplateApi.js:76 | `/app/timetable` | TCH PAR STU | OK |
| 78 | PUT | `/api/schedule-templates/{id}` | ScheduleTemplateController.update | `scheduleTemplateApi.update` | api/scheduleTemplateApi.js:83 | `/app/timetable` | TCH PAR STU | OK |
| 79 | POST | `/api/sessions` | SessionController.create | `sessionApi.create` | api/sessionApi.js:66 | `/app/timetable` | TCH PAR STU | OK |
| 80 | GET | `/api/sessions` | SessionController.list | `sessionApi.list` | api/sessionApi.js:73 | `/app/timetable` `/app` `/app/attendance` | OWN ADM BM BM0 REC FIN STF0 TCH PAR STU | OK |
| 81 | GET | `/api/sessions/{id}` | SessionController.get | `sessionApi.get` | api/sessionApi.js:81 | `/app/subscriptions` `/app/my-attendance` `/app/schedule` | OWN ADM BM BM0 REC FIN STF0 PAR STU | OK |
| 82 | POST | `/api/sessions/{id}/cancel` | SessionController.cancel | `sessionApi.cancel` | api/sessionApi.js:87 | `/app/timetable` | OWN ADM BM | OK |
| 83 | POST | `/api/sessions/{id}/reschedule` | SessionController.reschedule | `sessionApi.reschedule` | api/sessionApi.js:95 | `/app/timetable` | OWN ADM BM | OK |
| 84 | POST | `/api/sessions/{id}/substitute` | SessionController.substitute | `sessionApi.substitute` | api/sessionApi.js:103 | `/app/timetable` | OWN ADM BM | OK, with limitation (D17): offered to owners and administrators only (choosing the substitute needs the teacher list) |
| 85 | GET | `/api/sessions/stats` | SessionStatsController.stats | `sessionStatsApi.stats` | api/sessionStatsApi.js:22 | `/app` `/app/reports` | OWN ADM BM FIN | OK, with limitation (D16): same as 18: hidden from people limited to branches |
| 86 | GET | `/api/sessions/my-stats` | SessionStatsController.myStats | `sessionStatsApi.myStats` | api/sessionStatsApi.js:29 | `/app` | TCH | OK |
| 87 | PUT | `/api/sessions/teachers/{id}/availability` | TeacherController.setAvailability | `teacherApi.setAvailability` | api/teacherApi.js:51 | `/app/timetable` | TCH PAR STU | OK |
| 88 | GET | `/api/sessions/teachers/{id}/availability` | TeacherController.getAvailability | `teacherApi.getAvailability` | api/teacherApi.js:58 | `/app/timetable` | OWN ADM TCH | OK |
| 89 | GET | `/api/sessions/teachers/load` | TeacherController.load | `teacherApi.load` | api/teacherApi.js:65 | `/app/reports` | OWN ADM BM FIN | OK, with limitation (D16): same as 18: hidden from people limited to branches |
| 90 | GET | `/api/sessions/{sessionId}/attendance` | AttendanceController.view | `attendanceApi.view` | api/attendanceApi.js:99 | `/app/attendance` | OWN ADM BM REC TCH | OK |
| 91 | PUT | `/api/sessions/{sessionId}/attendance` | AttendanceController.mark | `attendanceApi.mark` | api/attendanceApi.js:107 | `/app/attendance` | OWN ADM BM REC TCH | OK |
| 92 | POST | `/api/sessions/{sessionId}/attendance/submit` | AttendanceController.submit | `attendanceApi.submit` | api/attendanceApi.js:116 | `/app/attendance` | OWN ADM BM REC TCH | OK |
| 93 | POST | `/api/sessions/{sessionId}/attendance/corrections` | AttendanceController.correct | `attendanceApi.correct` | api/attendanceApi.js:126 | `/app/attendance` | OWN ADM REC FIN STF0 | OK, with limitation (D40): a staff member without MARK_ATTENDANCE cannot reach the attendance sheet, so cannot reach corrections |
| 94 | GET | `/api/attendance/students/{studentId}/summary` | AttendanceController.summary | `attendanceApi.summary` | api/attendanceApi.js:133 | `/app` `/app/my-attendance` | OWN ADM BM BM0 REC FIN STF0 PAR STU | OK |
| 95 | GET | `/api/attendance/students/{studentId}` | AttendanceController.history | `attendanceApi.history` | api/attendanceApi.js:141 | `/app/my-attendance` | PAR STU | OK |
| 96 | GET | `/api/renewal-requests` | RenewalRequestController.list | `renewalRequestApi.list` | api/renewalRequestApi.js:45 | `/app/subscriptions` | OWN ADM | OK |
| 97 | POST | `/api/renewal-requests/{id}/approve` | RenewalRequestController.approve | `renewalRequestApi.approve` | api/renewalRequestApi.js:53 | `/app/subscriptions` | OWN ADM | OK |
| 98 | POST | `/api/renewal-requests/{id}/reject` | RenewalRequestController.reject | `renewalRequestApi.reject` | api/renewalRequestApi.js:59 | `/app/subscriptions` | OWN ADM | OK |
| 99 | POST | `/api/subscriptions` | SubscriptionController.create | `subscriptionApi.create` | api/subscriptionApi.js:89 | `/app/fees` `/app/users` `/app/teachers` | OWN ADM BM REC | OK |
| 100 | GET | `/api/subscriptions/stats` | SubscriptionController.stats | `subscriptionApi.stats` | api/subscriptionApi.js:95 | `/app` `/app/reports` | OWN ADM BM FIN | OK, with limitation (D16): same as 18: hidden from people limited to branches |
| 101 | GET | `/api/subscriptions` | SubscriptionController.list | `subscriptionApi.list` | api/subscriptionApi.js:102 | `/app/subscriptions` `/app/my-plans` `/app/fees` `/app/users` +1 | OWN ADM | OK |
| 102 | GET | `/api/subscriptions/{id}` | SubscriptionController.get | `subscriptionApi.get` | api/subscriptionApi.js:109 | `/app/fees` `/app/users` `/app/teachers` `/app/subscriptions` | OWN ADM BM BM0 REC FIN STF0 | OK |
| 103 | GET | `/api/subscriptions/student/{studentId}` | SubscriptionController.currentOf | `subscriptionApi.currentOf` | api/subscriptionApi.js:117 | `/app/fees` `/app/users` `/app/teachers` `/app` +1 | OWN ADM BM REC FIN PAR STU | OK |
| 104 | GET | `/api/subscriptions/entitlements` | SubscriptionController.entitlements | — | — | — | none: all 12 principals refused 403, anonymous 401 | internal-not-called |
| 105 | POST | `/api/subscriptions/{id}/renew` | SubscriptionController.renew | `subscriptionApi.renew` | api/subscriptionApi.js:125 | `/app/fees` `/app/my-plans` | OWN ADM BM REC FIN PAR STU | OK |
| 106 | POST | `/api/subscriptions/plan-requests` | SubscriptionController.requestPlan | `subscriptionApi.requestPlan` | api/subscriptionApi.js:132 | `/app/my-plans` | PAR | OK |
| 107 | GET | `/api/subscriptions/unentitled` | UnentitledAttendanceController.queue | `unentitledAttendanceApi.queue` | api/unentitledAttendanceApi.js:28 | `/app/subscriptions` | OWN ADM | OK |
| 108 | POST | `/api/subscriptions/unentitled/{id}/resolve` | UnentitledAttendanceController.resolve | `unentitledAttendanceApi.resolve` | api/unentitledAttendanceApi.js:34 | `/app/subscriptions` | OWN ADM | OK |
| 109 | POST | `/api/charges` | ChargeController.create | `chargeApi.create` | api/chargeApi.js:100 | `/app/fees` | OWN ADM BM REC FIN | OK |
| 110 | POST | `/api/charges/installment-plan` | ChargeController.createPlan | `chargeApi.createPlan` | api/chargeApi.js:106 | `/app/fees` | OWN ADM BM REC FIN | OK |
| 111 | GET | `/api/charges` | ChargeController.list | `chargeApi.list` | api/chargeApi.js:114 | `/app/fees` `/app` `/app/my-plans` `/app/reports` +3 | OWN ADM BM FIN | OK |
| 112 | GET | `/api/charges/{id}` | ChargeController.get | `chargeApi.get` | api/chargeApi.js:121 | `/app/fees` | OWN ADM BM REC FIN | OK |
| 113 | POST | `/api/charges/{id}/void` | ChargeController.voidCharge | `chargeApi.voidCharge` | api/chargeApi.js:129 | `/app/fees` | OWN ADM | OK |
| 114 | POST | `/api/charges/{id}/allocations` | ChargeController.allocate | `chargeApi.allocate` | api/chargeApi.js:138 | `/app/fees` | OWN ADM BM REC FIN | OK |
| 115 | GET | `/api/finance/summary` | FinanceController.summary | `financeApi.summary` | api/financeApi.js:60 | `/app/fees` `/app/reports` `/app` `/app/my-plans` +3 | OWN ADM | OK |
| 116 | GET | `/api/finance/debtors` | FinanceController.debtors | `financeApi.debtors` | api/financeApi.js:67 | `/app/fees` | OWN ADM BM FIN | OK |
| 117 | POST | `/api/payments` | PaymentController.record | `paymentApi.record` | api/paymentApi.js:53 | `/app/fees` `/app/users` `/app/teachers` | OWN ADM BM REC FIN | OK |
| 118 | GET | `/api/payments/summary` | PaymentController.summary | `paymentApi.summary` | api/paymentApi.js:60 | `/app` `/app/fees` `/app/reports` | OWN ADM BM FIN | OK |
| 119 | GET | `/api/payments/{id}` | PaymentController.get | `paymentApi.get` | api/paymentApi.js:67 | `/app/fees` `/app/users` `/app/teachers` | OWN ADM BM BM0 REC FIN STF0 | OK |
| 120 | GET | `/api/payments` | PaymentController.list | `paymentApi.list` | api/paymentApi.js:74 | `/app/fees` | OWN ADM BM FIN | OK |
| 121 | POST | `/api/receipts` | ReceiptController.issue | `receiptApi.issue` | api/receiptApi.js:63 | `/app/fees` `/app/users` `/app/teachers` | OWN ADM BM BM0 REC FIN STF0 | OK |
| 122 | GET | `/api/receipts/{id}` | ReceiptController.get | `receiptApi.get` | api/receiptApi.js:70 | `/app/fees` `/app/users` `/app/teachers` | OWN ADM BM BM0 REC FIN STF0 | OK |
| 123 | GET | `/api/receivables/students/{studentId}/balance` | ReceivablesController.balance | `receivablesApi.balance` | api/receivablesApi.js:50 | `/app/fees` `/app/users` `/app/teachers` | OWN ADM BM FIN | OK |
| 124 | GET | `/api/receivables/students/{studentId}/family-balance` | ReceivablesController.familyBalance | `receivablesApi.familyBalance` | api/receivablesApi.js:57 | `/app/fees` `/app/users` `/app/teachers` `/app` +4 | OWN ADM BM FIN PAR STU | OK |
| 125 | GET | `/api/receivables/debtors` | ReceivablesController.debtors | `receivablesApi.debtors` | api/receivablesApi.js:64 | `/app/reports` | OWN ADM FIN | OK |
| 126 | GET | `/api/notifications` | NotificationController.list | `notificationApi.list` | api/notificationApi.js:84 | `app shell` `/app` `/app/notifications` | OWN ADM BM BM0 REC FIN STF0 TCH PAR STU | OK |
| 127 | GET | `/api/notifications/unread-count` | NotificationController.unreadCount | `notificationApi.unreadCount` | api/notificationApi.js:92 | `app shell` `/app/notifications` | OWN ADM BM BM0 REC FIN STF0 TCH PAR STU PLT | OK |
| 128 | POST | `/api/notifications/{id}/read` | NotificationController.markRead | `notificationApi.markRead` | api/notificationApi.js:98 | `app shell` `/app/notifications` | OWN ADM BM BM0 REC FIN STF0 TCH PAR STU PLT | OK |
| 129 | POST | `/api/notifications/read-all` | NotificationController.markAllRead | `notificationApi.markAllRead` | api/notificationApi.js:103 | `app shell` `/app/notifications` | OWN ADM BM BM0 REC FIN STF0 TCH PAR STU PLT | OK |
| 130 | POST | `/api/notifications/broadcast` | NotificationController.broadcast | `notificationApi.broadcast` | api/notificationApi.js:110 | `/app/notifications` | OWN ADM | OK |
| 131 | GET | `/api/notifications/preferences` | NotificationController.preferences | `notificationApi.preferences` | api/notificationApi.js:116 | `/app/settings` | OWN ADM BM BM0 REC FIN STF0 TCH PAR STU | OK |
| 132 | PUT | `/api/notifications/preferences` | NotificationController.updatePreferences | `notificationApi.updatePreferences` | api/notificationApi.js:122 | `/app/settings` | OWN ADM BM BM0 REC FIN STF0 TCH PAR STU | OK |
| 133 | GET | `/api/users/audit` | UserAuditController.list | `userAuditApi.list` | api/userAuditApi.js:14 | `/app` `/app/audit-log` | OWN ADM | OK |
| 134 | GET | `/api/organization/audit` | OrganizationAuditController.list | `organizationAuditApi.list` | api/organizationAuditApi.js:15 | `/app` `/app/audit-log` | OWN ADM | OK |
| 135 | GET | `/api/academic/audit` | CourseAuditController.list | `courseAuditApi.list` | api/courseAuditApi.js:15 | `/app` `/app/audit-log` | OWN ADM | OK |
| 136 | GET | `/api/sessions/audit` | SessionAuditController.list | `sessionAuditApi.list` | api/sessionAuditApi.js:15 | `/app` `/app/audit-log` | OWN ADM | OK |
| 137 | GET | `/api/finance/audit` | FinanceAuditController.list | `financeAuditApi.list` | api/financeAuditApi.js:14 | `/app/audit-log` | OWN ADM | OK |
| 138 | GET | `/api/public/schools` | PublicDirectoryController.list | `publicDirectoryApi.list` | api/publicDirectoryApi.js:78 | `/schools/:slug` `/` `/forgot-password` `/login` | PUB | OK |
| 139 | GET | `/api/public/schools/{slug}` | PublicDirectoryController.profile | `publicDirectoryApi.profile` | api/publicDirectoryApi.js:87 | `/schools/:slug` `/` `/forgot-password` `/login` | PUB | OK |
| 140 | GET | `/api/public/schools/{slug}/login` | PublicDirectoryController.forLogin | `publicDirectoryApi.forLogin` | api/publicDirectoryApi.js:96 | `/forgot-password` `/login` | PUB | OK |
| 141 | GET | `/api/public/media/schools/{slug}/{file:.+}` | PublicMediaController.school | — | — | — | PUB (any visitor) | OK (absolute URL in `<img src>`, no script call) |
| 142 | GET | `/api/public/pricing` | PublicPricingController.pricing | `publicPricingApi.pricing` | api/publicPricingApi.js:27 | `/` | PUB | OK |
| 143 | POST | `/api/signup` | SignupController.signup | `signupApi.signup` | api/signupApi.js:49 | `/signup` | PUB | OK |
| 144 | POST | `/api/signup/verify` | SignupController.verify | `signupApi.verify` | api/signupApi.js:56 | `/verify` | PUB | OK |
| 145 | POST | `/api/signup/resend` | SignupController.resend | `signupApi.resend` | api/signupApi.js:63 | `/signup` `/verify` | PUB | OK |
| 146 | POST | `/api/platform/login` | PlatformAuthController.login | `platformAuthApi.login` | api/platformAuthApi.js:29 | `sign-in` | PUB OWN ADM BM BM0 REC FIN STF0 TCH PAR STU PLT | OK |
| 147 | GET | `/api/platform/organizations/{organizationId}/subscription` | PlatformCommercialController.subscription | `platformCommercialApi.subscription` | api/platformCommercialApi.js:67 | — | PLT (OWN refused 403) | OK (function only: the same subscription arrives inside `overview`) |
| 148 | PUT | `/api/platform/organizations/{organizationId}/subscription/band` | PlatformCommercialController.assignBand | `platformCommercialApi.assignBand` | api/platformCommercialApi.js:74 | `/app/schools/:id` | PLT | OK |
| 149 | PUT | `/api/platform/organizations/{organizationId}/subscription/interval` | PlatformCommercialController.setInterval | `platformCommercialApi.setInterval` | api/platformCommercialApi.js:81 | `/app/schools/:id` | PLT | OK |
| 150 | POST | `/api/platform/organizations/{organizationId}/subscription/intro-price` | PlatformCommercialController.setIntroPrice | `platformCommercialApi.setIntroPrice` | api/platformCommercialApi.js:88 | `/app/schools/:id` | PLT | OK |
| 151 | POST | `/api/platform/organizations/{organizationId}/subscription/suspend` | PlatformCommercialController.suspend | `platformCommercialApi.suspend` | api/platformCommercialApi.js:95 | `/app/schools/:id` | PLT | OK |
| 152 | POST | `/api/platform/organizations/{organizationId}/subscription/restore` | PlatformCommercialController.restore | `platformCommercialApi.restore` | api/platformCommercialApi.js:102 | `/app/schools/:id` | PLT | OK |
| 153 | POST | `/api/platform/organizations/{organizationId}/subscription/cancel` | PlatformCommercialController.cancel | `platformCommercialApi.cancel` | api/platformCommercialApi.js:109 | `/app/schools/:id` | PLT | OK |
| 154 | GET | `/api/platform/organizations/{organizationId}/invoices` | PlatformCommercialController.listInvoices | `platformCommercialApi.listInvoices` | api/platformCommercialApi.js:117 | `/app/schools/:id` | PLT | OK |
| 155 | POST | `/api/platform/organizations/{organizationId}/invoices` | PlatformCommercialController.draftInvoice | `platformCommercialApi.draftInvoice` | api/platformCommercialApi.js:124 | `/app/schools/:id` | PLT | OK |
| 156 | POST | `/api/platform/organizations/{organizationId}/invoices/{invoiceId}/issue` | PlatformCommercialController.issueInvoice | `platformCommercialApi.issueInvoice` | api/platformCommercialApi.js:131 | `/app/schools/:id` | PLT | OK |
| 157 | POST | `/api/platform/organizations/{organizationId}/invoices/{invoiceId}/pay` | PlatformCommercialController.markInvoicePaid | `platformCommercialApi.markInvoicePaid` | api/platformCommercialApi.js:139 | `/app/schools/:id` | PLT | OK |
| 158 | POST | `/api/platform/organizations/{organizationId}/invoices/{invoiceId}/void` | PlatformCommercialController.voidInvoice | `platformCommercialApi.voidInvoice` | api/platformCommercialApi.js:147 | `/app/schools/:id` | PLT | OK |
| 159 | GET | `/api/platform/organizations/search` | PlatformConsoleController.search | `platformConsoleApi.search` | api/platformConsoleApi.js:201 | `/app/directory` `/app/schools` | PLT | OK |
| 160 | GET | `/api/platform/organizations/{id}/overview` | PlatformConsoleController.overview | `platformConsoleApi.overview` | api/platformConsoleApi.js:209 | `/app/schools/:id` | PLT | OK |
| 161 | GET | `/api/platform/organizations/{id}/usage` | PlatformConsoleController.usage | `platformConsoleApi.usage` | api/platformConsoleApi.js:216 | — | PLT (OWN refused 403) | OK (function only: the same usage arrives inside `overview`) |
| 162 | GET | `/api/platform/organizations/{id}/lifecycle` | PlatformConsoleController.lifecycle | `platformConsoleApi.lifecycle` | api/platformConsoleApi.js:223 | — | PLT (OWN refused 403) | OK (function only: the same lifecycle arrives inside `overview`) |
| 163 | PATCH | `/api/platform/organizations/{id}` | PlatformConsoleController.update | `platformConsoleApi.update` | api/platformConsoleApi.js:231 | `/app/organization` `/app/schools/:id` | OWN ADM PLT | OK |
| 164 | PATCH | `/api/platform/organizations/{id}/slug` | PlatformConsoleController.changeSlug | `platformConsoleApi.changeSlug` | api/platformConsoleApi.js:239 | `/app/organization` `/app/schools/:id` | OWN ADM PLT | OK |
| 165 | PATCH | `/api/platform/organizations/{id}/directory` | PlatformConsoleController.directory | `platformConsoleApi.directory` | api/platformConsoleApi.js:246 | `/app/schools/:id` `/app/directory` | PLT | OK |
| 166 | PUT | `/api/platform/organizations/{id}/logo` | PlatformConsoleController.replaceLogo | `platformConsoleApi.replaceLogo` | api/platformConsoleApi.js:253 | `/app/organization` `/app/schools/:id` | OWN ADM PLT | OK |
| 167 | DELETE | `/api/platform/organizations/{id}/logo` | PlatformConsoleController.removeLogo | `platformConsoleApi.removeLogo` | api/platformConsoleApi.js:256 | `/app/organization` `/app/schools/:id` | OWN ADM PLT | OK |
| 168 | PUT | `/api/platform/organizations/{id}/cover` | PlatformConsoleController.replaceCover | `platformConsoleApi.replaceCover` | api/platformConsoleApi.js:263 | `/app/organization` `/app/schools/:id` | OWN ADM PLT | OK |
| 169 | DELETE | `/api/platform/organizations/{id}/cover` | PlatformConsoleController.removeCover | `platformConsoleApi.removeCover` | api/platformConsoleApi.js:266 | `/app/organization` `/app/schools/:id` | OWN ADM PLT | OK |
| 170 | POST | `/api/platform/organizations/{id}/gallery` | PlatformConsoleController.addPhoto | `platformConsoleApi.addPhoto` | api/platformConsoleApi.js:273 | `/app/organization` `/app/schools/:id` | OWN ADM PLT | OK |
| 171 | DELETE | `/api/platform/organizations/{id}/gallery/{file}` | PlatformConsoleController.removePhoto | `platformConsoleApi.removePhoto` | api/platformConsoleApi.js:280 | `/app/organization` `/app/schools/:id` | OWN ADM PLT | OK |
| 172 | GET | `/api/platform/signups` | PlatformConsoleController.signupQueue | `platformConsoleApi.signupQueue` | api/platformConsoleApi.js:288 | `/app/signups` | PLT | OK |
| 173 | POST | `/api/platform/signups/{id}/verify` | PlatformConsoleController.verifySignup | `platformConsoleApi.verifySignup` | api/platformConsoleApi.js:296 | `/app/signups` | PLT | OK |
| 174 | POST | `/api/platform/signups/{id}/approve` | PlatformConsoleController.approveSignup | `platformConsoleApi.approveSignup` | api/platformConsoleApi.js:303 | `/app/signups` | PLT | OK |
| 175 | POST | `/api/platform/signups/{id}/reject` | PlatformConsoleController.rejectSignup | `platformConsoleApi.rejectSignup` | api/platformConsoleApi.js:311 | `/app/signups` | PLT | OK |
| 176 | GET | `/api/platform/stats` | PlatformConsoleController.stats | `platformConsoleApi.stats` | api/platformConsoleApi.js:317 | `app shell` `/app` `/app/platform-notifications` `/app/signups` | PLT | OK |
| 177 | GET | `/api/platform/stats/growth` | PlatformConsoleController.growth | `platformConsoleApi.growth` | api/platformConsoleApi.js:324 | `/app` | PLT | OK |
| 178 | GET | `/api/platform/audit` | PlatformConsoleController.audit | `platformConsoleApi.audit` | api/platformConsoleApi.js:332 | `/app/schools/:id` `/app/audit` | PLT | OK |
| 179 | POST | `/api/platform/organizations/{id}/owner` | PlatformOrganizationController.provisionOwner | `platformOrganizationApi.provisionOwner` | api/platformOrganizationApi.js:51 | `/app/schools` `/app/schools/:id` | PLT | OK |
| 180 | POST | `/api/platform/organizations/{id}/offboard/confirm` | PlatformOrganizationController.confirmOffboard | `platformOrganizationApi.confirmOffboard` | api/platformOrganizationApi.js:58 | `/app/schools/:id` | PLT | OK |
| 181 | POST | `/api/platform/organizations/{id}/purge` | PlatformOrganizationController.purge | `platformOrganizationApi.purge` | api/platformOrganizationApi.js:65 | `/app/schools/:id` | PLT | OK |
| 182 | POST | `/api/platform/organizations` | PlatformOrganizationController.create | `platformOrganizationApi.create` | api/platformOrganizationApi.js:71 | `/app/schools` | PLT | OK |
| 183 | PATCH | `/api/platform/organizations/{id}/status` | PlatformOrganizationController.updateStatus | `platformOrganizationApi.updateStatus` | api/platformOrganizationApi.js:79 | `/app/schools/:id` `/app/schools` | PLT | OK |
| 184 | GET | `/api/platform/organizations` | PlatformOrganizationController.list | `platformOrganizationApi.list` | api/platformOrganizationApi.js:85 | — | PLT (OWN refused 403) | OK (function only: `search` is the paged, filtered, sorted superset) |
| 185 | GET | `/api/platform/organizations/{id}` | PlatformOrganizationController.get | `platformOrganizationApi.get` | api/platformOrganizationApi.js:92 | — | PLT (OWN refused 403) | OK (function only: the same organization arrives inside `overview`) |
| 186 | GET | `/api/platform/plans` | PlatformPlanController.catalog | `platformPlanApi.catalog` | api/platformPlanApi.js:69 | `/app/schools/:id` `/app/plans` `/app/schools` | PLT | OK |
| 187 | POST | `/api/platform/plans/{planId}/bands` | PlatformPlanController.createBand | `platformPlanApi.createBand` | api/platformPlanApi.js:76 | `/app/plans` | PLT | OK |
| 188 | PATCH | `/api/platform/plans/bands/{bandId}` | PlatformPlanController.editBand | `platformPlanApi.editBand` | api/platformPlanApi.js:83 | `/app/plans` | PLT | OK |
| 189 | POST | `/api/platform/plans/bands/{bandId}/retire` | PlatformPlanController.retireBand | `platformPlanApi.retireBand` | api/platformPlanApi.js:89 | `/app/plans` | PLT | OK |
| 190 | POST | `/api/platform/plans/bands/{bandId}/default` | PlatformPlanController.setDefault | `platformPlanApi.setDefault` | api/platformPlanApi.js:95 | `/app/plans` | PLT | OK |

## Totals

| Status | Routes |
|---|---|
| OK (wired, used by a screen) | 169 |
| OK (function only, no screen needs it) | 7 |
| OK (absolute URL, no script call) | 1 |
| OK, with limitation (used by a screen; part of it deliberately not offered) | 9 |
| internal-not-called | 4 |
| **Total** | **190** |

The statuses add up to **190** (186 reachable from a browser + 4 internal). Of the 186 reachable routes, 178 are used by a screen, 7 are wrapped without a screen and 1 is the picture URL.

Routes OK with a limitation: 11 (D41), 18 (D16), 57 (D24), 62 (D26), 84 (D17), 85 (D16), 89 (D16), 93 (D40), 100 (D16).
