# The school sidebar and where every feature lives (2026-10-11)

The school's own sidebar (owner, administrator, branch manager, front desk) is one fixed order. Every feature lives in exactly one place: what is a tab or a section of a page has no sidebar entry of its own, and the other way round. Teachers, parents, students and the platform console keep their own menus.

```
Dashboard
NETWORK      Organization · Branches · Users
TEACHING     Courses · Enrollments · Schedule · Attendance
REVENUE      Subscriptions · Payments · Billing
OVERSIGHT    Notifications (unread badge) · Reports · Audit log
Settings
—            user card (name and role) and Sign out
```

The section icons and entry icons are the app's usual set (lucide): Organization `School`, Branches `Building2`, Users `Users`, Courses `GraduationCap`, Enrollments `UserRoundCheck`, Schedule `CalendarDays`, Attendance `ClipboardCheck`, Subscriptions `Ticket`, Payments `Receipt`, Billing `CreditCard`, Notifications `Bell`, Reports `ChartColumn`, Audit log `ScrollText`, Settings `Settings`.

## Feature → where it lives → what was removed or merged

| Feature | Lives in | What was removed or merged |
|---|---|---|
| The school's details, colours, logo, gallery, public listing | **Organization** → "Details, branding and listing" | Was Settings → School profile (tab removed) |
| Take the data out, ask to leave (owner only) | **Organization** → "Data & exit" | Was Settings → Data & exit (tab removed) |
| Branches | **Branches** | Unchanged |
| People of every role, import | **Users** (called "Students and parents" for a branch manager and front desk, who may only list those) | The "Teachers" sidebar entry is gone: teachers are the Teacher tab of Users (`/app/teachers` is only another address of that tab). The "History" tab of People is gone (→ Audit log) |
| Courses and their groups (new, edit, archive, roster) | **Courses** (the Groups dialog of a course) | Unchanged |
| Putting students in groups | **Enrollments** | Renamed from Enrollment |
| The timetable (sessions, make-ups, substitutions, working hours) | **Schedule** → Timetable | The "Timetable" sidebar entry is gone for the school's staff (a teacher, a parent and a student keep theirs); `/app/timetable` sends staff to Schedule |
| Weekly templates | **Schedule** → Weekly templates | Was a tab inside the Timetable page, next to a History tab (both now Schedule / Audit log) |
| Rooms | **Schedule** → Rooms | The "School setup" sidebar section (Rooms, Holidays, History) is gone |
| Holidays | **Schedule** → Holidays | Same |
| Change requests (teachers' requests, the decisions) | **Schedule** → Change requests (whoever holds DECIDE_CHANGE_REQUESTS) | The Academics → Change requests entry is gone. A teacher *asks* for a change from their own timetable |
| Attendance | **Attendance** | Unchanged |
| Student plans, the plan requests families send, "to handle" (attendance no plan could cover) | **Subscriptions** (three tabs) | Renamed from Student plans |
| Charges, payments, receipts, who owes, a student's balance and plan | **Payments** | Renamed from Fees & payments. The finance History tab is gone (→ Audit log) |
| Record a payment | **Payments** → "Record payment" button (everyone holding RECORD_PAYMENT) | New button and dialog; before, a payment could only be recorded from inside one student's page |
| New student → group → plan → first payment | **Payments** → "New student + payment", and **Users** → New person (role Student) → "Create their plan now" | The same dialog both ways; resumable |
| The school's own plan with Aulara: limits, usage, plans on offer, subscription and invoices (the last two for the owner) | **Billing** | Was Settings → Plan & billing (tab removed) |
| What was done to the school itself (status changes, plan decisions, exports) | **Audit log** → Organization | Was Settings → Activity (tab removed) |
| The five audit trails (people, scheduling, finance, courses, organization) | **Audit log** (one page, a source filter) | Five History tabs removed from People, Timetable, Payments, the school structure and Settings |
| Notifications | **Notifications** (the entry shows the unread count) | Unchanged (the bell in the top bar stays) |
| Reports | **Reports** | Unchanged |
| My profile and password, how I am notified, language, appearance | **Settings** | The school-management tabs are gone from it: Settings is now personal for everyone |

## Who sees which entry

| Entry | Owner | Administrator | Branch manager | Front desk (staff) | Rule |
|---|---|---|---|---|---|
| Dashboard | ✓ | ✓ | ✓ | ✓ | everyone |
| Organization | ✓ | ✓ | – | – | OWNER, ORG_ADMIN (Data & exit: owner only) |
| Branches | ✓ | ✓ | – | – | OWNER, ORG_ADMIN |
| Users | ✓ (everyone) | ✓ (everyone) | ✓ (students and parents) | ✓ (students and parents) | every staff role |
| Courses | ✓ | ✓ | ✓ | ✓ | every staff role (changing needs MANAGE_COURSES) |
| Enrollments | ✓ | ✓ | with MANAGE_ENROLLMENTS | with MANAGE_ENROLLMENTS | capability |
| Schedule | ✓ | ✓ | ✓ | ✓ | every staff role (its tabs follow the capabilities; Change requests needs DECIDE_CHANGE_REQUESTS) |
| Attendance | ✓ | ✓ | with MARK_ATTENDANCE | with MARK_ATTENDANCE | capability |
| Subscriptions | ✓ | ✓ | – | – | OWNER, ORG_ADMIN (the server answers these to them only) |
| Payments | ✓ | ✓ | with RECORD_PAYMENT or VIEW_FINANCE | with RECORD_PAYMENT or VIEW_FINANCE | capability |
| Billing | ✓ (plan, usage, subscription, invoices) | ✓ (plan, usage, plans; no subscription or invoices) | – | – | OWNER, ORG_ADMIN |
| Notifications | ✓ | ✓ | ✓ | ✓ | everyone |
| Reports | ✓ | ✓ | with RUN_REPORTS or VIEW_FINANCE, and not limited to branches | same | capability |
| Audit log | ✓ | ✓ | – | – | OWNER, ORG_ADMIN |
| Settings | ✓ | ✓ | ✓ | ✓ | everyone |

An entry only appears when the person may use it, and the same rule guards its address (an address a person may not use sends them to their dashboard).

## The other menus (unchanged)

- **Teacher** (holds no capabilities): Dashboard · My classes · My timetable · Attendance · Notifications · Settings. Requesting a change to a session and "My working hours" are on My timetable.
- **Parent / adult student**: Dashboard · Schedule · My courses · My plans · Attendance · Payments · Notifications · Settings.
- **Platform operator**: Dashboard · Notifications · Schools · Signup requests · Subscription plans · Public directory · Audit log · Settings.

## Old addresses

| Old address | Goes to |
|---|---|
| `/app/structure`, `/app/structure/rooms` | `/app/schedule?tab=rooms` |
| `/app/structure/holidays` | `/app/schedule?tab=holidays` |
| `/app/structure/history` | `/app/schedule?tab=rooms` (the history is in the Audit log) |
| `/app/change-requests` | `/app/schedule?tab=requests` |
| `/app/student-plans` | `/app/subscriptions` |
| `/app/timetable` (a staff role) | `/app/schedule` |
| `/app/settings?tab=billing` (the plan-limit links) | `/app/billing` |
