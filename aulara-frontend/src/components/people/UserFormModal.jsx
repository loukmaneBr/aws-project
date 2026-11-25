import { useEffect, useId, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import { enrollmentApi } from '@/api/enrollmentApi';
import { paymentApi } from '@/api/paymentApi';
import { subscriptionApi } from '@/api/subscriptionApi';
import { userAdminApi } from '@/api/userAdminApi';
import { userLookupApi } from '@/api/userLookupApi';
import { paymentMethodLabels } from '@/components/fees/labels';
import { ReceiptDialog } from '@/components/fees/ReceiptDialog';
import { PlanTermsFields, initialTerms, termsBody, validateTerms } from '@/components/plans/PlanTerms';
import { GroupPicker } from '@/components/people/GroupPicker';
import { GuardianPicker } from '@/components/people/GuardianPicker';
import { StudentAcademics } from '@/components/people/StudentAcademics';
import { Button } from '@/components/ui/Button';
import { ErrorState } from '@/components/ui/ErrorState';
import { Checkbox, CheckboxGroup, Field, Input, Select } from '@/components/ui/Input';
import { Modal } from '@/components/ui/Modal';
import { Skeleton } from '@/components/ui/Skeleton';
import { useAsync } from '@/hooks/useAsync';
import { useAuth } from '@/hooks/useAuth';
import { useForm } from '@/hooks/useForm';
import { useGroups } from '@/hooks/useGroups';
import { useI18n } from '@/hooks/useI18n';
import { apiRoleLabels, capabilityLabels, presetLabels } from '@/utils/labels';
import { todayISO } from '@/utils/dates';
import { upgradeMessage } from '@/utils/upgrade';
import { hasCapability, isAdminLevel } from '@/utils/permissions';

const EMAIL = /^\S+@\S+\.\S+$/;
const CAMPUS_SCOPED = ['BRANCH_MANAGER', 'STAFF', 'TEACHER'];
/**
 * The roles the form offers delegated capabilities to: BRANCH_MANAGER and STAFF (owners and administrators hold all). Business rule:
 * a TEACHER works only on their own sessions and never gets capabilities or a preset, so for a teacher the picker is not shown and
 * nothing about capabilities is sent (the server would accept them, see docs/BACKEND_ISSUES.md).
 */
const DELEGATED = ['BRANCH_MANAGER', 'STAFF'];
const BY_ADMIN = ['BRANCH_MANAGER', 'STAFF', 'TEACHER', 'PARENT', 'STUDENT'];
const BY_OWNER = ['ORG_ADMIN', 'OWNER', ...BY_ADMIN];
const FAMILY = ['STUDENT', 'PARENT'];

/**
 * Who each caller may create (the server enforces the same): an owner appoints anyone; an administrator anyone but owners
 * and administrators; a branch manager families, plus front desk and teachers for their OWN branches only (so only one
 * with a branch assigned); front desk families only.
 */
function creatableRoles(apiRole, ownCampuses) {
  if (apiRole === 'OWNER') return BY_OWNER;
  if (apiRole === 'ORG_ADMIN') return BY_ADMIN;
  if (apiRole === 'BRANCH_MANAGER') return ownCampuses > 0 ? [...FAMILY, 'STAFF', 'TEACHER'] : FAMILY;
  return FAMILY;
}

const sameSet = (a, b) => a.length === b.length && a.every((value) => b.includes(value));

/**
 * Enrols a new student in each group, one after the other (a student the plan has not counted yet is checked once, on the
 * first). A group that refuses — it filled up since the list loaded, say, or the plan has no room left (422 `upgrade_required`) — never stops
 * the others: the answer lists the ones that did not take, with the server's reason, so they can be tried again.
 */
async function enrolInGroups(studentId, groups, t) {
  const failed = [];
  for (const group of groups) {
    try {
      await enrollmentApi.enroll(group.id, { studentId });
    } catch (error) {
      failed.push({ ...group, reason: upgradeMessage(t, error) ?? error.message });
    }
  }
  return failed;
}

/**
 * Create a person, or edit one. Who can be created is decided by who is asking (only an owner appoints owners and
 * administrators); the server enforces the same rule. An edit loads the person's full detail first — guardians of a
 * minor, branches and delegated powers of staff — and saves only what it must, in order, telling you which step failed.
 * A new student must be enrolled in at least one course (for whoever may enrol: `MANAGE_ENROLLMENTS`); if some enrolments are
 * refused after the account exists, the dialog stays on those (`outcome`) with a "Try again".
 *
 * Registering a student can go on past the account: whoever may (MANAGE_ENROLLMENTS, MANAGE_SUBSCRIPTIONS, RECORD_PAYMENT) can also create the student's
 * plan and record their first payment in the same dialog — student → group → plan → payment, in that order, because a payment needs the plan's id. Each step
 * that went through is remembered in `outcome`: if one fails the dialog stays on it, says where it stopped and "Continue" resumes from there, never creating
 * the student, the plan or the payment twice (the payment carries one Idempotency-Key for the whole flow). `flow` opens it for that purpose: students only,
 * plan and payment on.
 */
export function UserFormModal({ open, person, campuses, onClose, onSaved, flow = false }) {
  const { t } = useI18n();
  const formId = useId();
  const [busy, setBusy] = useState(false);
  const [outcome, setOutcome] = useState(null); // { student, failed: [{ id, name, reason }], plan, payment, stop, message, key } once the account exists but a later step did not go through
  const [receipt, setReceipt] = useState(null); // { payment, student } once a first payment was recorded: offered a receipt to print
  useEffect(() => {
    if (!open) setOutcome(null);
  }, [open]);
  const { user: me } = useAuth();
  const isAdmin = isAdminLevel(me);
  const editing = Boolean(person);
  const detail = useAsync((signal) => (open && person ? userAdminApi.detail(person.id, { signal }) : Promise.resolve(null)), [open, person?.id]);
  // The capability catalog is an owner/administrator resource; nobody else edits capabilities, so nobody else loads it.
  const catalog = useAsync((signal) => (open && isAdmin ? userAdminApi.capabilityCatalog({ signal }) : Promise.resolve(null)), [open, isAdmin]);
  // An owner or administrator reads a student's guardians from their own route (`GET /api/users/students/{id}/guardians`); the detail's list is
  // what a branch manager or front desk sees, who may not call it.
  const guardianEdit = isAdmin && editing && person.role === 'STUDENT';
  const guardians = useAsync((signal) => (open && guardianEdit ? userLookupApi.listGuardians(person.id, { signal }) : Promise.resolve(null)), [open, guardianEdit, person?.id]);
  const waitingForGuardians = guardianEdit && guardians.data === null && !guardians.error;
  // Once the student exists, closing the dialog is "finished" (the list must reload), not "cancelled".
  const close = () => {
    if (busy) return;
    if (outcome) onSaved(outcome.student, true);
    else onClose();
  };

  return (
    <>
    <Modal
      open={open}
      onClose={close}
      size="lg"
      title={editing ? t('users.editTitle', 'Edit {name}', { name: person.name }) : flow ? t('users.addStudentFlow', 'New student, plan and payment') : t('users.add', 'New person')}
      description={editing ? undefined : t('users.createHint', 'Creates the account. The person signs in with their email and the password you set.')}
      footer={
        <>
          <Button variant="outline" onClick={close} disabled={busy}>
            {outcome ? t('common.close', 'Close') : t('common.cancel', 'Cancel')}
          </Button>
          <Button type="submit" form={formId} loading={busy} disabled={editing && !detail.data}>
            {outcome ? (outcome.stop === 'plan' || outcome.stop === 'payment' ? t('users.continueFlow', 'Continue') : t('common.retry', 'Try again')) : editing ? t('users.saveChanges', 'Save changes') : t('users.create', 'Create account')}
          </Button>
        </>
      }
    >
      {editing && detail.error ? (
        <ErrorState error={detail.error} onRetry={detail.reload} />
      ) : (editing && !detail.data) || waitingForGuardians ? (
        <div className="space-y-3" aria-busy="true">
          {Array.from({ length: 4 }, (_, index) => (
            <Skeleton key={index} className="h-11 w-full" />
          ))}
        </div>
      ) : (
        <UserForm
          key={person?.id ?? 'new'}
          formId={formId}
          detail={detail.data}
          guardians={guardians.data}
          campuses={campuses}
          catalog={catalog.data}
          setBusy={setBusy}
          outcome={outcome}
          setOutcome={setOutcome}
          flow={flow}
          onSaved={(student, created, count, extras) => {
            if (extras?.payment) setReceipt({ payment: extras.payment, student, groupName: extras.groupName });
            onSaved(student, created, count, extras);
          }}
        />
      )}
    </Modal>
    <ReceiptDialog open={Boolean(receipt)} onClose={() => setReceipt(null)} paymentId={receipt?.payment.id} confirmIssue studentName={receipt?.student.name} groupName={receipt?.groupName} isOwnerOrAdmin={isAdmin} />
    </>
  );
}

function UserForm({ formId, detail, guardians: guardiansRead, campuses, catalog, setBusy, outcome, setOutcome, flow, onSaved }) {
  const { t } = useI18n();
  const { user: me } = useAuth();
  const editing = Boolean(detail);
  const [failure, setFailure] = useState(null);
  const roles = apiRoleLabels(t);
  const capabilities = capabilityLabels(t);
  const presets = presetLabels(t);
  const isAdmin = isAdminLevel(me);
  const ownCampusIds = (me.branchIds ?? []).map(String);
  // A branch manager can only place new staff/teachers on their own branches — the form offers nothing else.
  const campusChoices = isAdmin ? (campuses ?? []) : (campuses ?? []).filter((campus) => ownCampusIds.includes(String(campus.id)));
  const creatable = flow ? ['STUDENT'] : creatableRoles(me.apiRole, ownCampusIds.length);
  // Enrolling needs MANAGE_ENROLLMENTS (an owner or administrator always has it). Whoever has it must enrol a new student in
  // a course; whoever does not can still add the student, who is then enrolled by someone who can.
  const canEnrol = hasCapability(me, 'MANAGE_ENROLLMENTS');
  // The plan needs MANAGE_SUBSCRIPTIONS and the first payment RECORD_PAYMENT (an owner or administrator holds both).
  const canPlan = hasCapability(me, 'MANAGE_SUBSCRIPTIONS');
  const canPay = hasCapability(me, 'RECORD_PAYMENT');
  const paymentKey = useRef(crypto.randomUUID()); // one key for the whole flow: a repeat of the same submit comes back as the same payment

  const knownGuardians = guardiansRead ?? detail?.guardians;
  const initial = editing
    ? {
        role: detail.role,
        name: detail.name ?? '',
        email: detail.email ?? '',
        password: '',
        phone: detail.phone ?? '',
        subjectArea: detail.subjectArea ?? '',
        studentType: detail.studentType ?? 'MINOR',
        dateOfBirth: detail.dateOfBirth ?? '',
        guardians: (knownGuardians ?? []).map((guardian) => ({ id: guardian.userId, name: guardian.name, email: guardian.email })),
        branchIds: (detail.branchIds ?? []).map(String),
        capabilities: detail.capabilities ?? [],
        preset: '',
      }
    : { role: creatable.includes('TEACHER') ? 'TEACHER' : creatable[0], name: '', email: '', password: '', phone: '', subjectArea: '', studentType: 'MINOR', dateOfBirth: '', guardians: [], branchIds: [], capabilities: [], preset: '', courseIds: [], ...initialTerms(), planCourseId: '', withPlan: Boolean(flow && canEnrol && canPlan), withPayment: Boolean(flow && canEnrol && canPlan && canPay), payAmount: '', payMethod: 'CASH', payDate: todayISO() };

  const validate = (v) => {
    const minor = v.role === 'STUDENT' && v.studentType === 'MINOR';
    const managerPlacesStaff = !isAdmin && !editing && (v.role === 'STAFF' || v.role === 'TEACHER');
    const planOn = !editing && v.role === 'STUDENT' && canEnrol && canPlan && v.withPlan;
    const payOn = planOn && canPay && v.withPayment;
    return {
      ...(planOn ? validateTerms(v, t) : {}),
      payAmount: payOn && !(Number(v.payAmount) > 0) ? t('form.required', 'This field is required') : '',
      payDate: payOn && !v.payDate ? t('form.required', 'This field is required') : '',
      courseIds: !editing && v.role === 'STUDENT' && canEnrol && v.courseIds.length === 0 ? t('users.courseRequired', 'Choose at least one group.') : '',
      branchIds: managerPlacesStaff && v.branchIds.length === 0 ? t('users.branchRequired', 'Choose at least one of your branches.') : '',
      name: v.name.trim() ? '' : t('form.required', 'This field is required'),
      email: minor ? '' : EMAIL.test(v.email.trim()) ? '' : t('form.emailInvalid', 'Enter a valid email address.'),
      password: editing || minor || v.password.length >= 8 ? '' : t('form.passwordShort', 'Use at least 8 characters.'),
      dateOfBirth: v.role === 'STUDENT' && !v.dateOfBirth ? t('form.required', 'This field is required') : '',
      guardians: minor && v.guardians.length === 0 ? t('users.needGuardian', 'A minor needs at least one guardian.') : '',
    };
  };
  const form = useForm(initial, validate);
  const v = form.values;
  const minor = v.role === 'STUDENT' && v.studentType === 'MINOR';
  const scoped = CAMPUS_SCOPED.includes(v.role);
  const delegated = DELEGATED.includes(v.role);
  const needsCourses = !editing && v.role === 'STUDENT' && canEnrol;
  const groups = useGroups({ enabled: needsCourses });
  const wantsPlan = needsCourses && canPlan && v.withPlan;
  const wantsPayment = wantsPlan && canPay && v.withPayment;
  // The first payment is the plan's price until the clerk types another amount.
  const amountTouched = useRef(false);
  useEffect(() => {
    if (wantsPayment && !amountTouched.current) form.setValue('payAmount', v.price);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [wantsPayment, v.price]);
  // The plan is for one course: those of the groups chosen above (a single one is taken as it is).
  const chosenCourses = [...new Map((groups.data ?? []).filter((group) => v.courseIds.includes(String(group.id))).map((group) => [group.courseId, group.courseName])).entries()];

  /**
   * The steps after the student exists and is enrolled: the plan, then the first payment. Whatever `state` says is done is never done again; when a
   * step fails the dialog stays on it (`stop`) with the server's message, and "Continue" calls this again with the same state.
   */
  const finishSteps = async (student, state, values) => {
    const base = { student, failed: [], key: paymentKey.current, enrolledCount: values.courseIds.length };
    let { plan = null, payment = null } = state;
    if (values.withPlan && canPlan && !plan) {
      try {
        const courseId = Number(values.planCourseId || chosenCourses[0]?.[0]);
        plan = await subscriptionApi.create({ studentId: student.id, courseId, ...termsBody(values) });
      } catch (error) {
        setOutcome({ ...base, plan: null, payment: null, stop: 'plan', message: upgradeMessage(t, error) ?? error.message });
        return;
      }
    }
    if (values.withPlan && values.withPayment && canPay && plan && !payment) {
      try {
        payment = await paymentApi.record({ subscriptionId: plan.id, studentId: student.id, amount: Number(values.payAmount), method: values.payMethod, paidAt: values.payDate }, { idempotencyKey: paymentKey.current });
      } catch (error) {
        setOutcome({ ...base, plan, payment: null, stop: 'payment', message: error.message });
        return;
      }
    }
    // The paper receipt names the group; a desk clerk cannot read rosters afterwards, so the group chosen here travels with it.
    const groupName = plan ? (groups.data ?? []).filter((group) => values.courseIds.includes(String(group.id)) && group.courseId === plan.courseId).map((group) => group.name).join(', ') || undefined : undefined;
    onSaved(student, true, values.courseIds.length, { plan, payment, groupName });
  };

  const submit = form.handleSubmit(async (values) => {
    setBusy(true);
    setFailure(null);
    let step = 'save';
    try {
      if (outcome) {
        // The account already exists: only the courses that refused are tried again.
        const failed = outcome.failed.length ? await enrolInGroups(outcome.student.id, outcome.failed, t) : [];
        if (failed.length) {
          setOutcome({ ...outcome, failed, stop: 'enroll' });
          return;
        }
        if (!values.withPlan) onSaved(outcome.student, true, outcome.enrolledCount);
        else await finishSteps(outcome.student, outcome, values);
        return;
      }
      if (!editing) {
        const body = { name: values.name.trim(), role: values.role, phone: values.phone.trim() || undefined };
        if (!minor) {
          body.email = values.email.trim();
          body.password = values.password;
        }
        if (values.role === 'TEACHER' && values.subjectArea.trim()) body.subjectArea = values.subjectArea.trim();
        if (values.role === 'STUDENT') {
          body.studentType = values.studentType;
          body.dateOfBirth = values.dateOfBirth;
          if (minor) body.guardianUserIds = values.guardians.map((guardian) => guardian.id);
        }
        if (scoped && values.branchIds.length) body.branchIds = values.branchIds.map(Number);
        if (delegated && isAdmin) {
          if (values.preset === 'NONE') body.capabilities = [];
          else if (values.preset) body.capabilityPreset = values.preset;
        }
        const created = await userAdminApi.create(body);
        if (needsCourses) {
          const chosen = (groups.data ?? []).filter((group) => values.courseIds.includes(String(group.id)));
          const failed = await enrolInGroups(created.id, chosen, t);
          if (failed.length) {
            setOutcome({ student: created, failed, plan: null, payment: null, stop: 'enroll', key: paymentKey.current, enrolledCount: values.courseIds.length });
            return;
          }
          if (values.withPlan && canPlan) {
            await finishSteps(created, { plan: null, payment: null }, values);
            return;
          }
        }
        onSaved(created, true, needsCourses ? values.courseIds.length : 0);
        return;
      }

      const changes = { name: values.name.trim(), phone: values.phone.trim() };
      if (detail.email && values.email.trim().toLowerCase() !== detail.email.toLowerCase()) changes.email = values.email.trim();
      if (values.role === 'TEACHER' && values.subjectArea.trim()) changes.subjectArea = values.subjectArea.trim();
      if (values.role === 'STUDENT' && values.dateOfBirth) changes.dateOfBirth = values.dateOfBirth;
      if (scoped && isAdmin) changes.branchIds = values.branchIds.map(Number);
      const saved = await userAdminApi.update(detail.id, changes);
      if (delegated && isAdmin && !sameSet(values.capabilities, detail.capabilities ?? [])) {
        step = 'capabilities';
        await userAdminApi.updateCapabilities(detail.id, { capabilities: values.capabilities });
      }
      if (minor && isAdmin && !sameSet(values.guardians.map((guardian) => guardian.id), (knownGuardians ?? []).map((guardian) => guardian.userId))) {
        step = 'guardians';
        await userAdminApi.replaceGuardians(detail.id, { guardianUserIds: values.guardians.map((guardian) => guardian.id) });
      }
      onSaved(saved, false);
    } catch (error) {
      error.step = step;
      setFailure(error);
    } finally {
      setBusy(false);
    }
  });

  const fieldError = (name) => form.errors[name] || failure?.fieldMessage?.(name) || '';
  const emailTaken = failure?.status === 409 ? failure.message : '';
  const upgrade = upgradeMessage(t, failure);
  const headline = failure && !failure.fieldErrors?.length && !emailTaken ? (upgrade ?? failure.message) : '';
  const partial = failure && failure.step && failure.step !== 'save';

  const applyPreset = (code) => {
    const preset = catalog?.presets?.find((entry) => entry.code === code);
    form.setValue('capabilities', preset ? preset.capabilities : []);
  };

  const campusOptions = campusChoices.map((campus) => ({
    value: String(campus.id),
    label: campus.active ? campus.name : t('users.branchInactive', '{name} (closed)', { name: campus.name }),
  }));

  return (
    <form id={formId} onSubmit={submit} noValidate className="space-y-6">
      {headline && (
        <p role="alert" className="rounded-lg border border-danger-200 bg-danger-50 px-4 py-3 text-sm text-danger-800 dark:border-danger-500/30 dark:bg-danger-500/10 dark:text-danger-200">
          {partial
            ? t('users.partial', 'The details were saved, but this step failed: {message}', { message: headline })
            : headline}
          {upgrade && isAdmin && (
            <>
              {' '}
              <Link to="/app/billing" className="font-semibold underline">
                {t('plan.seePlan', 'See your plan')}
              </Link>
            </>
          )}
        </p>
      )}

      {outcome && (
        <div role="alert" className="rounded-lg border border-warning-200 bg-warning-50 px-4 py-3 text-sm text-warning-900 dark:border-warning-500/30 dark:bg-warning-500/10 dark:text-warning-200">
          {outcome.failed.length > 0 ? (
            <>
              <p className="font-medium">{t('users.enrolPartial', '{name} was added, but could not be enrolled in:', { name: outcome.student.name })}</p>
              <ul className="mt-1.5 list-inside list-disc">
                {outcome.failed.map((group) => (
                  <li key={group.id}>
                    {group.courseName} · {group.name} — {group.reason}
                  </li>
                ))}
              </ul>
              <p className="mt-1.5">{t('users.enrolPartialHint', 'Try again, or close this window and enrol them from Enrollment.')}</p>
            </>
          ) : (
            <p className="font-medium">{t('users.flowStopped', '{name} was added, but a later step did not go through:', { name: outcome.student.name })} {outcome.message}</p>
          )}
          {v.withPlan && (
            <>
              <ol className="mt-2 space-y-0.5">
                <li>{'✓ '}{t('users.stepStudent', 'Student created')}</li>
                <li>{outcome.failed.length ? '✗ ' : '✓ '}{t('users.stepEnrol', 'Enrolled in the group')}</li>
                <li>{outcome.plan ? '✓ ' : outcome.stop === 'plan' ? '✗ ' : '… '}{t('users.stepPlan', 'Plan created')}</li>
                {v.withPayment && <li>{outcome.payment ? '✓ ' : outcome.stop === 'payment' ? '✗ ' : '… '}{t('users.stepPayment', 'Payment recorded')}</li>}
              </ol>
              <p className="mt-1.5">{t('users.flowContinueHint', 'Correct the details below if needed and press Continue: what is already done is not repeated.')}</p>
            </>
          )}
        </div>
      )}

      <fieldset disabled={Boolean(outcome)} className="min-w-0 space-y-6 border-0 p-0">
        <div className="grid gap-4 sm:grid-cols-2">
          <Select
            label={t('users.role', 'Role')}
            required
            value={v.role}
            disabled={editing}
            onChange={(event) => form.setValue('role', event.target.value)}
            options={(editing ? [v.role] : creatable).map((role) => ({ value: role, label: roles[role] }))}
          />
          <Input label={t('users.fullName', 'Full name')} required {...form.bind('name')} error={fieldError('name')} autoComplete="off" />

          {!minor && (
            <Input
              label={t('common.email', 'Email')}
              type="email"
              required
              dir="ltr"
              {...form.bind('email')}
              error={fieldError('email') || emailTaken}
              hint={t('users.emailHint', 'This is what they sign in with.')}
              autoComplete="off"
            />
          )}
          {!editing && !minor && (
            <Input
              label={t('users.password', 'Password')}
              type="password"
              required
              {...form.bind('password')}
              error={fieldError('password')}
              hint={t('users.passwordHint', 'At least 8 characters. They can change it in Settings.')}
              autoComplete="new-password"
            />
          )}
          <Input label={t('common.phone', 'Phone')} type="tel" dir="ltr" {...form.bind('phone')} error={fieldError('phone')} />

          {v.role === 'TEACHER' && <Input label={t('users.subjectArea', 'Subject area')} {...form.bind('subjectArea')} error={fieldError('subjectArea')} />}
        </div>

        {v.role === 'STUDENT' && (
          <fieldset className="space-y-4">
            <legend className="mb-3 text-sm font-semibold text-slate-900">{t('users.studentDetails', 'Student')}</legend>
            <div className="grid gap-4 sm:grid-cols-2">
              <Select
                label={t('users.studentType', 'Kind of student')}
                value={v.studentType}
                disabled={editing}
                onChange={(event) => form.setValue('studentType', event.target.value)}
                options={[
                  { value: 'MINOR', label: t('users.minor', 'Minor — no login, reached through a parent') },
                  { value: 'ADULT', label: t('users.adult', 'Adult learner — has a login') },
                ]}
                hint={editing ? undefined : t('users.studentTypeHint', 'A minor never has an account of their own.')}
              />
              <Input label={t('users.dateOfBirth', 'Date of birth')} type="date" required {...form.bind('dateOfBirth')} error={fieldError('dateOfBirth')} />
            </div>
            {minor && <GuardianPicker value={v.guardians} onChange={(next) => form.setValue('guardians', next)} error={fieldError('guardians')} disabled={editing && !isAdmin} />}
            {minor && editing && !isAdmin && (
              <p className="-mt-2 text-xs text-slate-500">{t('users.guardiansLocked', 'Only an owner or an administrator can change a minor’s guardians.')}</p>
            )}
            {needsCourses &&
              (groups.error ? (
                <ErrorState error={groups.error} onRetry={groups.reload} />
              ) : (
                <GroupPicker
                  groups={groups.data}
                  loading={groups.loading && !groups.data?.length}
                  value={v.courseIds}
                  onChange={(next) => form.setValue('courseIds', next)}
                  error={fieldError('courseIds')}
                  extra={
                    <>
                      {t('users.noCourses', 'No group has a free seat. Add a group to a course first, then add the student.')}{' '}
                      {isAdmin && (
                        <Link to="/app/courses" className="font-semibold text-primary-700 hover:underline dark:text-primary-300">
                          {t('users.openCourses', 'Open Courses')}
                        </Link>
                      )}
                    </>
                  }
                />
              ))}
            {!editing && !canEnrol && (
              <p className="rounded-lg bg-slate-50 px-4 py-3 text-sm text-slate-600">
                {t('users.cannotEnrol', 'You cannot enrol students in courses. Add the student; an owner or administrator can enrol them afterwards.')}
              </p>
            )}
          </fieldset>
        )}

        {editing && v.role === 'STUDENT' && <StudentAcademics studentId={detail.id} />}

        {scoped && (isAdmin || !editing) && campusOptions.length > 0 && (
          <CheckboxGroup
            label={t('users.branches', 'Branches')}
            options={campusOptions}
            value={v.branchIds}
            onChange={(next) => form.setValue('branchIds', next)}
            error={fieldError('branchIds')}
          />
        )}
        {scoped && (isAdmin || !editing) && campusOptions.length > 0 && (
          <p className="-mt-3 text-xs text-slate-500">
            {isAdmin
              ? t('users.branchesHint', 'Leave all unchecked for the whole school. Someone limited to a branch never sees the others.')
              : t('users.branchesManagerHint', 'You can only place people on your own branches.')}
          </p>
        )}

        {delegated && !editing && isAdmin && (
          <Select
            label={t('users.access', 'What they can do')}
            value={v.preset}
            onChange={(event) => form.setValue('preset', event.target.value)}
            placeholder={v.role === 'BRANCH_MANAGER' ? t('users.presetDefaultBranch', 'The usual for a branch manager') : t('users.presetDefaultStaff', 'The usual for front desk')}
            options={[
              ...(catalog?.presets ?? []).map((preset) => ({ value: preset.code, label: presets[preset.code] ?? preset.code })),
              { value: 'NONE', label: t('users.presetNone', 'Nothing beyond reading') },
            ]}
            hint={t('users.accessHint', 'You can fine-tune these powers afterwards.')}
          />
        )}
        {delegated && editing && isAdmin && (
          <Field label={t('users.access', 'What they can do')} htmlFor={`${formId}-caps`} hint={t('users.accessEditHint', 'Changes reach them the next time their session refreshes, within the hour.')}>
            <div className="mb-2 flex flex-wrap gap-2" role="group" aria-label={t('users.applyPreset', 'Start from a preset')}>
              {(catalog?.presets ?? []).map((preset) => (
                <Button key={preset.code} size="sm" variant="outline" onClick={() => applyPreset(preset.code)}>
                  {presets[preset.code] ?? preset.code}
                </Button>
              ))}
              <Button size="sm" variant="ghost" onClick={() => applyPreset(null)}>
                {t('users.clearPowers', 'Clear')}
              </Button>
            </div>
            <div id={`${formId}-caps`} className="grid gap-2 rounded-lg border border-slate-200 bg-surface p-3 sm:grid-cols-2">
              {(catalog?.capabilities ?? []).map((capability) => (
                <Checkbox
                  key={capability}
                  label={capabilities[capability] ?? capability}
                  checked={v.capabilities.includes(capability)}
                  onChange={() =>
                    form.setValue('capabilities', v.capabilities.includes(capability) ? v.capabilities.filter((entry) => entry !== capability) : [...v.capabilities, capability])
                  }
                />
              ))}
            </div>
          </Field>
        )}

        {(v.role === 'OWNER' || v.role === 'ORG_ADMIN') && (
          <p className="rounded-lg bg-slate-50 px-4 py-3 text-sm text-slate-600">
            {t('users.adminNote', 'Owners and administrators can do everything in the school; only an owner can manage them. Billing, the school’s data and its closure stay with owners.')}
          </p>
        )}
      </fieldset>

      {needsCourses && canPlan && (
        <fieldset className="min-w-0 space-y-4 border-0 p-0">
          <legend className="mb-3 text-sm font-semibold text-slate-900">{t('users.planAndPayment', 'Plan and first payment')}</legend>
          <Checkbox
            label={t('users.withPlan', 'Create their plan now')}
            checked={v.withPlan}
            disabled={Boolean(outcome)}
            onChange={() => form.setValue('withPlan', !v.withPlan)}
          />
          {wantsPlan && (
            <fieldset className="min-w-0 space-y-4 border-0 p-0" disabled={Boolean(outcome?.plan)}>
              {chosenCourses.length > 1 && (
                <Select
                  label={t('users.planCourse', 'Course of the plan')}
                  required
                  value={v.planCourseId || String(chosenCourses[0][0])}
                  onChange={(event) => form.setValue('planCourseId', event.target.value)}
                  options={chosenCourses.map(([id, name]) => ({ value: String(id), label: name }))}
                />
              )}
              {chosenCourses.length === 1 && <p className="text-sm text-slate-600">{t('users.planCourseOne', 'Plan for the course: {course}', { course: chosenCourses[0][1] })}</p>}
              {chosenCourses.length === 0 && <p className="text-sm text-slate-600">{t('users.planNeedsGroup', 'Choose the group above: the plan is for its course.')}</p>}
              <PlanTermsFields form={form} />
            </fieldset>
          )}
          {wantsPlan && canPay && (
            <Checkbox
              label={t('users.withPayment', 'Record their first payment now')}
              checked={v.withPayment}
              disabled={Boolean(outcome)}
              onChange={() => {
                form.setValue('withPayment', !v.withPayment);
                if (!v.withPayment && !v.payAmount) form.setValue('payAmount', v.price);
              }}
            />
          )}
          {wantsPayment && (
            <fieldset className="min-w-0 space-y-4 border-0 p-0" disabled={Boolean(outcome?.payment)}>
              <div className="grid gap-4 sm:grid-cols-3">
                <Input
                  label={t('fees.amount', 'Amount')}
                  type="number"
                  step="0.01"
                  min="0.01"
                  required
                  {...form.bind('payAmount')}
                  onChange={(event) => {
                    amountTouched.current = true;
                    form.setValue('payAmount', event.target.value);
                  }}
                  error={form.errors.payAmount}
                />
                <Select label={t('fees.method', 'Method')} required {...form.bind('payMethod')} options={Object.entries(paymentMethodLabels(t)).map(([value, label]) => ({ value, label }))} />
                <Input label={t('fees.paidOn', 'Paid on')} type="date" max={todayISO()} required {...form.bind('payDate')} error={form.errors.payDate} />
              </div>
              <p className="text-xs text-slate-500">{t('users.paymentHint', 'The payment is recorded against the plan, so the plan is created first. A recorded payment cannot be undone.')}</p>
            </fieldset>
          )}
        </fieldset>
      )}
    </form>
  );
}
