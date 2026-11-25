# Coverage: course-service (8082) — API → Frontend

**First generated:** 2026-10-02. **Updated after "fix all miss":** 2026-10-03. **Backend:** the zip (`aulara-main (5).zip`, built 2026-10-01), live in Docker. `GET http://localhost:8082/v3/api-docs` returns 50 endpoints; 3 are internal (`/internal/export`, `/internal/purge`, `/api/internal/orgs/{orgId}/active-students/count`) and are skipped, leaving 47. **"Who can call it" comes from the zip's controller source and was checked live through the gateway as each demo role** — not from `docs/API_PERMISSIONS.md`, which still describes my earlier Phase L backend and is out of date.

Abbreviations: **Admin** = OWNER or ORG_ADMIN. **Any** = any signed-in user. **cap** = a capability (admins hold all implicitly). Branch-scoped callers (BRANCH_MANAGER / STAFF / TEACHER with campuses) only ever see their own campuses' classes and courses; another campus's class reads as 404.

**One backend edit was made for this round, with your approval:** the gateway now routes `/api/academic/**` to course-service (it 404'd for everyone before). `GatewayRouteTableTest` pins it. Nothing else in the backend changed.

---

## 1. Coverage table

| Method | Path | Who can call it (zip) | `api/*.js` function | Screen(s) | Gated correctly in UI? | Status |
|---|---|---|---|---|---|---|
| GET | /api/academic-years | Any | `listYears` | Structure → Academic years; Classes; Class detail; student profile (year names) | n/a (read) | DONE |
| POST | /api/academic-years | Admin | `createYear` | Structure → Academic years | yes | DONE |
| GET | /api/academic-years/{id} | Any | — | — | n/a | N/A (the list carries the same fields) |
| PATCH | /api/academic-years/{id} | Admin | `updateYear` | Structure → Academic years | yes | DONE |
| POST | /api/academic-years/{id}/activate | Admin | `activateYear` | Structure → Academic years | yes | DONE |
| POST | /api/academic-years/{id}/close | Admin | `closeYear` | Structure → Academic years | yes | DONE |
| GET | /api/academic-years/current | Any | — (unused wrapper removed) | — | n/a | N/A (screens pick the active year from the list) |
| GET | /api/academic/audit | Admin (**now routed through the gateway**) | `listAcademicAudit` | Structure → History tab (`AuditTrail`) | yes (admin-only tab) | DONE |
| GET | /api/classes | Any (branch-filtered) | `listClasses` | Classes; Class detail; Courses; My classes | n/a | DONE |
| POST | /api/classes | cap `MANAGE_COURSES` | `createClass` | Classes → Add class (`ClassFormModal`: level, capacity, campus, homeroom teacher) | yes (admin or `MANAGE_COURSES`; non-admin limited to own campuses, homeroom picker admin-only) | DONE |
| GET | /api/classes/{id} | Any | `getClass` | Class detail | n/a | DONE |
| PATCH | /api/classes/{id} | cap `MANAGE_COURSES` | `updateClass` | Class detail → Edit (sends only changed fields) | yes | DONE |
| POST | /api/classes/{id}/archive | cap `MANAGE_COURSES` | `archiveClass` | Classes (row action); Class detail | yes | DONE |
| GET | /api/classes/{id}/subjects | Any | `listClassSubjects` | Class detail → Subjects; Courses (class-subject badge); My classes | n/a | DONE |
| POST | /api/classes/{id}/subjects | cap `MANAGE_COURSES` | `addClassSubject` | Class detail → Add subject | UI offers it to **Admin only**, narrower than the server (§4.3: it needs the teacher list, admin-only) | DONE (admin only) |
| PATCH | /api/classes/{id}/subjects/{classSubjectId} | cap `MANAGE_COURSES` | `updateClassSubject` | Class detail → Subjects → Edit (teacher, hours, coefficient) | yes: teacher picker only for admin; hours and coefficient for any `MANAGE_COURSES` holder | DONE |
| DELETE | /api/classes/{id}/subjects/{classSubjectId} | cap `MANAGE_COURSES` | `removeClassSubject` | Class detail → Subjects | yes | DONE |
| POST | /api/classes/{classId}/enrollments | cap `MANAGE_ENROLLMENTS` | `enrollInClass` | Class detail → Roster → Add student | yes | DONE |
| DELETE | /api/classes/{classId}/enrollments/{studentId} | cap `MANAGE_ENROLLMENTS` | `withdrawFromClass` | Class detail → Roster | yes | DONE |
| POST | /api/classes/{classId}/transfers | cap `MANAGE_ENROLLMENTS` | `transferToClass` | Class detail → Roster | yes | DONE |
| GET | /api/classes/{classId}/roster | **Any** (no scoping, §4.1) | `getRoster` | Class detail → Roster | n/a | DONE |
| GET | /api/students/{studentId}/placements | **Any** (§4.1) | `getPlacements` | Student profile → "Classes and courses" (`StudentAcademics`); My courses | n/a (shown where the student is already shown) | DONE |
| GET | /api/courses | Any (`mine=true` = TEACHER only) | `listCourses` | Courses; Timetable; Fees → New plan; **My classes (`mine: true`)** | n/a | DONE |
| POST | /api/courses | cap `MANAGE_COURSES` | `createCourse` | Courses → New course | UI offers it to **Admin only** (the server needs a teacher id, and only admins can list teachers, §4.3) | DONE (admin only) |
| GET | /api/courses/{id} | Any (identity optional — also called service to service) | `getCourse` | Timetable; Attendance | n/a | DONE |
| PATCH | /api/courses/{id} | cap `MANAGE_COURSES` | `updateCourse` | Courses → Edit (teacher field hidden for non-admins) | yes | DONE |
| POST | /api/courses/{id}/archive | cap `MANAGE_COURSES` | `archiveCourse` | Courses → Archive (confirm dialog) | yes | DONE |
| POST | /api/courses/{courseId}/enrollments | cap `MANAGE_ENROLLMENTS` | `enrollInCourse` | Courses → Enrolments → add by name; **People → New person (Student): the course or courses are a required choice** (open courses only: not archived, a seat left; enrolled one after the other right after the account is created; a refused course is listed with the server's reason and can be retried). Whoever lacks `MANAGE_ENROLLMENTS` can still add the student, without the picker | yes | DONE |
| DELETE | /api/courses/{courseId}/enrollments/{studentId} | cap `MANAGE_ENROLLMENTS` | `withdrawFromCourse` | Courses → Enrolments → Withdraw | UI offers it to **Admin only** (needs the roster to pick from, §4.4) | DONE (admin only) |
| GET | /api/courses/{courseId}/roster | **Admin or that course's own teacher only** | `getCourseRoster` | Courses → Enrolments (admin); My classes → Students (teacher, with entitlement badges) | yes; non-admin staff see an explanation instead | DONE |
| GET | /api/courses/{courseId}/roster-ids | Internal only | — | — | n/a | N/A (service-to-service contract) |
| GET | /api/students/{studentId}/course-ids | Internal only | — | — | n/a | N/A (service-to-service contract) |
| GET | /api/students/{studentId}/courses | Admin, branch manager, staff; the student themselves; a guardian | `getStudentCourses` | Student profile → "Classes and courses"; My courses (student: self; parent: one block per child via `listChildren`) | yes | DONE |
| GET | /api/levels | Any | `listLevels` | Structure → Levels; Classes; Class detail | n/a | DONE |
| POST | /api/levels | Admin | `createLevel` | Structure → Levels | yes | DONE |
| PATCH | /api/levels/{id} | Admin | `updateLevel` | Structure → Levels | yes | DONE |
| GET | /api/subjects | Any | `listSubjects` | Structure → Subjects; Class detail | n/a | DONE |
| POST | /api/subjects | Admin | `createSubject` | Structure → Subjects | yes | DONE |
| PATCH | /api/subjects/{id} | Admin | `updateSubject` | Structure → Subjects | yes | DONE |
| GET | /api/teachers/{teacherId}/subjects | Any | `getQualifications` | People → edit a teacher; Class detail → subject edit | n/a | DONE |
| PUT | /api/teachers/{teacherId}/subjects | Admin | `setQualifications` | People → edit a teacher → "Subjects they can teach" (can now add **and remove**); also called when a subject edit assigns an unqualified teacher | yes (admin only) | DONE |
| GET | /api/terms | Any | `listTerms` | Structure → Academic years → Terms | n/a | DONE |
| POST | /api/terms | Admin | `createTerm` | Structure → Terms | yes | DONE |
| GET | /api/terms/{id} | Any | — | — | n/a | N/A (the year's term list carries the same fields) |
| PATCH | /api/terms/{id} | Admin | `updateTerm` | Structure → Terms | yes | DONE |
| POST | /api/terms/{id}/close | Admin | `closeTerm` | Structure → Terms | yes | DONE |
| POST | /api/terms/{id}/reopen | Admin | `reopenTerm` | Structure → Terms (reason required) | yes | DONE |

**Totals (47):** **42 DONE, 5 N/A, 0 MISSING.** No WRONG GATE and no SHAPE MISMATCH. Four DONE rows are deliberately narrower than the server (admin only), each for a reason in §4.

**Not course-service, and still MOCK:** the three dashboards (`SchoolAdminDashboard`, `TeacherDashboard`, `FamilyDashboard`) read mock collections (`useCollection('students')`, `'classes'`, `'invoices'`, …). They are not wired to any service. The real figures live on **Reports** (key figures, head counts, expiring plans, teacher load).

---

## 2. Request/response shape check

Every wired call was compared field by field against the live OpenAPI schemas.

- **Levels / subjects / years / terms:** unchanged and matching (`LevelRequest`, `LevelUpdate`, `SubjectRequest`, `SubjectUpdate`, year and term bodies, `reopenTerm {reason}`).
- **Classes:** `createClass {academicYearId, levelId, name, capacity, branchId?, homeroomTeacherId?}` = `ClassRequest`; the optional fields are now offered. `updateClass` = `ClassUpdate`, and sends only the fields that changed (the server treats `null` as "unchanged", so a campus or a homeroom teacher can be replaced but never cleared — the form says so). Capacity is floored at the number of students already placed, as the server enforces.
- **Class subjects:** `addClassSubject` / `updateClassSubject {teacherId?, weeklyHours?, coefficient?}` = `ClassSubjectRequest` / update; `min=0.5` hours and `min=0.01` coefficient mirror the schema.
- **Class roster / enrolment:** `{studentId}` = `EnrollStudentRequest`.
- **Courses:** `createCourse {name, level, capacity, teacherId, branchId?}` = `CourseRequest` (`level` is a free-text string, not a level id); `updateCourse` = `UpdateCourseRequest` (every field optional); rows read `id, name, level, capacity, teacherId, branchId, status, enrolledCount` = `CourseResponse`. `getCourseRoster` rows are `RosterEntry {studentId, name, enrolledAt, entitlement}`; `enrollInCourse` / `withdrawFromCourse` use `{studentId}` = `EnrollRequest`.
- **Student views:** `getStudentCourses` reads `CourseResponse` rows; `getPlacements` reads `PlacementResponse {studentId, classId, className, academicYearId, status, enrolledAt, endedAt}`.
- **Audit:** `listAcademicAudit` reads `{ items: [{ id, actorUserId, actorRole, action, entityType, entityId, summary, reason, at }], total, page, size }`, 0-based pages, `entity` and `entityId` filters.
- **Qualifications:** `setQualifications {subjectIds}` = `SubjectIdsRequest`.

No field the UI sends is unknown to the schema and no field it reads is missing.

---

## 3. Per role: should vs. does (after the fixes)

| Role | Should be able to do (zip) | UI now offers |
|---|---|---|
| **OWNER / ORG_ADMIN** | Everything: structure CRUD, classes, class subjects, class and course enrolment, courses, any student's courses and placements, academic audit. | All of it: Classes (create, edit, archive), class subjects (add, edit, remove), Courses page (create, edit, archive, roster, enrol, withdraw), teacher qualifications (add and remove), student "Classes and courses", Structure → History. |
| **BRANCH_MANAGER / STAFF** | Read structure and classes. With `MANAGE_COURSES`: create, edit, archive classes; change and remove subjects; create, edit, archive courses. With `MANAGE_ENROLLMENTS`: enrol, withdraw, transfer, course enrolment. Read any student's courses. | Read ✓. Class create, edit, archive ✓ and subject edit (hours, coefficient) and remove ✓ when `MANAGE_COURSES` is granted (campus limited to their own). Course edit and archive ✓. Class and course enrolment ✓ when `MANAGE_ENROLLMENTS` is granted. Student "Classes and courses" ✓. Not offered, because the zip refuses them: add subject, create course, change a subject's teacher, see or withdraw from a course roster (all need admin-only data, §4.3–4.4). |
| **TEACHER** | Read structure, classes, any class roster; `GET /api/courses?mine=true`; their own course's roster. | My classes is now real: own courses, class and Homeroom badge, enrolled/capacity, a Students button reading the course roster (entitlement badges), Attendance link. Structure and Classes read ✓. |
| **PARENT** | `GET /api/students/{child}/courses` for their children. | My courses: one block per child (`listChildren`), each with class history and current courses. |
| **STUDENT** | `GET /api/students/{self}/courses`. | My courses: their own block. |

---

## 4. Backend findings (reported only — the one gateway route aside, no backend change)

1. **Class roster and student placements are open to any signed-in user.** Live-checked on the zip: a PARENT and a STUDENT both got 200 on `GET /api/classes/1/roster` and on `GET /api/students/789/placements` (another student's history). The UI doesn't expose either to those roles, but the API does. This is the gap my earlier Phase L work closed; the zip does not have that fix. **Still open — needs your decision.**
2. ~~`/api/academic/audit` unreachable through the gateway~~ — **fixed with your approval** (route added, test pinned, gateway rebuilt; admin 200, staff 403, no token 401).
3. **Non-admins cannot list teachers.** `GET /api/users?role=TEACHER` is admin-only, so a `MANAGE_COURSES` holder who isn't an admin can't pick a teacher: add-subject, create-course and "change a subject's teacher" are admin-only in the UI, and non-admins see `#id` instead of teacher names on the Courses page. A staff teacher-directory endpoint would lift all of these.
4. **The zip's course roster excludes `MANAGE_ENROLLMENTS` holders.** Staff and branch managers get 403 on `GET /api/courses/{id}/roster` (admin or the course's own teacher only), though that capability lets them enrol on the same course. They can add a student by name but can't see who is enrolled, or withdraw.
5. **Class `campus` and `homeroomTeacherId` can be set but never cleared** (`null` = unchanged in the PATCH), and a class can't go back from a campus to "whole school".
6. **A class move does not update its class-subject courses' branch**, so a moved class's subject courses keep the old campus.
7. **Course PATCH has no enrolled-count floor** (class capacity does): a course's capacity can be set below its current enrolment.

---

## 5. What is left

1. **The three dashboards are mock** (above). The teacher dashboard was kept mock on purpose in this round; wiring it needs a decision on which numbers it should show.
2. Backend findings §4.1, §4.3 and §4.4 need your decision; §4.5–4.7 are notes.
3. `docs/API_PERMISSIONS.md` and `docs/COVERAGE_user-service.md` still describe the Phase L backend; regenerate them against the zip when you want.

Say "next service" and I'll do session-service the same way.
