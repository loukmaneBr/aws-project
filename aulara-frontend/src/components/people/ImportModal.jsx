import { useRef, useState } from 'react';
import { AlertTriangle, CheckCircle2, Download, FileSpreadsheet } from 'lucide-react';
import { userImportApi } from '@/api/userImportApi';
import { Badge } from '@/components/ui/Badge';
import { Button } from '@/components/ui/Button';
import { Select } from '@/components/ui/Input';
import { Modal } from '@/components/ui/Modal';
import { useI18n } from '@/hooks/useI18n';
import { cn } from '@/utils/cn';

const MAX_SHOWN = 200;

const TEMPLATES = {
  STAFF: 'name,email,role,phone,subjectArea\nAmina Haddad,amina.haddad@school.edu,TEACHER,+213 555 010 010,Mathematics\nYacine Merabet,yacine.merabet@school.edu,STAFF,,\n',
  PARENT: 'name,email,phone\nKarim Belkacem,karim.belkacem@example.com,+213 555 010 011\n',
  STUDENT: 'name,dateOfBirth,email,guardianEmail,guardianEmail2,phone\nYasmine Belkacem,2015-04-02,,karim.belkacem@example.com,,\nSamir Adult,1998-06-15,samir.adult@example.com,,,\n',
};

const STATUS_TONE = { VALID: 'success', INVALID: 'danger', DUPLICATE: 'warning' };

/**
 * Bulk import from a spreadsheet, in three steps the school controls: upload → preview (every row judged, nothing written)
 * → confirm (all valid rows created together, or nothing). Rows that are wrong or already exist are listed with the
 * reason and skipped.
 *
 * The backend runs an import synchronously: the confirm answers with the final result (status COMMITTED, the numbers it
 * created and skipped), so there is no "processing" state and nothing to poll. Success is shown only from that answer. When a
 * confirm fails, the job is asked once what became of it (`GET /api/users/imports/{jobId}`) instead of guessing — it may have
 * been committed after all (a lost reply), rolled back (FAILED) or left to expire — and the screen says only what the server says.
 */
export function ImportModal({ open, onClose, onImported }) {
  const { t } = useI18n();
  const fileInput = useRef(null);
  const sending = useRef(false); // a click is ignored while an upload or a confirm is still on its way
  const [type, setType] = useState('STAFF');
  const [file, setFile] = useState(null);
  const [preview, setPreview] = useState(null);
  const [result, setResult] = useState(null);
  const [settled, setSettled] = useState(null); // what the server reports for the job after a failed confirm: { status, created, skipped }
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState(null);

  const reset = () => {
    setFile(null);
    setPreview(null);
    setResult(null);
    setSettled(null);
    setFailure(null);
    if (fileInput.current) fileInput.current.value = '';
  };
  const close = () => {
    if (busy) return;
    reset();
    onClose();
  };

  const explain = {
    STAFF: t('import.staffHint', 'Columns: name, email, role (TEACHER, STAFF or BRANCH_MANAGER); optional phone, subjectArea. Each person sets their own password with “Forgot password”.'),
    PARENT: t('import.parentHint', 'Columns: name, email; optional phone. Import parents before their children.'),
    STUDENT: t('import.studentHint', 'Columns: name, dateOfBirth; a minor (under 18) needs guardianEmail — a parent already in your school; an adult needs email. Optional phone, guardianEmail2.'),
  }[type];

  const downloadTemplate = () => {
    const url = URL.createObjectURL(new Blob([TEMPLATES[type]], { type: 'text/csv;charset=utf-8' }));
    const link = document.createElement('a');
    link.href = url;
    link.download = `${type.toLowerCase()}-import-template.csv`;
    document.body.appendChild(link);
    link.click();
    link.remove();
    URL.revokeObjectURL(url);
  };

  const upload = async () => {
    if (!file || sending.current) return;
    sending.current = true;
    setBusy(true);
    setFailure(null);
    try {
      setPreview(await userImportApi.upload(type, file));
    } catch (error) {
      setFailure(error);
    } finally {
      sending.current = false;
      setBusy(false);
    }
  };

  /** One question to the server about a job whose confirm did not return a result; no repeating. `null` when it cannot answer either. */
  const askJob = async (jobId) => {
    try {
      const job = await userImportApi.get(jobId);
      let created = null;
      if (job.status === 'COMMITTED') {
        // How many it created is only in the school's import history, not in the job itself.
        const history = await userImportApi.history({ page: 0, size: 20 }).catch(() => null);
        const entry = history?.content?.find((row) => row.jobId === jobId);
        if (entry) created = entry.createdRows;
      }
      return { status: job.status, created, skipped: created === null ? null : job.counts.invalid + job.counts.duplicate };
    } catch {
      return null;
    }
  };

  const confirm = async () => {
    if (sending.current || !preview) return;
    sending.current = true;
    setBusy(true);
    setFailure(null);
    try {
      setResult(await userImportApi.confirm(preview.jobId));
      onImported?.();
    } catch (error) {
      setFailure(error);
      const job = await askJob(preview.jobId);
      setSettled(job);
      if (job?.status === 'COMMITTED') onImported?.();
    } finally {
      sending.current = false;
      setBusy(false);
    }
  };

  const counts = preview?.counts;
  const alert = failure && (
    <p role="alert" className="mb-4 rounded-lg border border-danger-200 bg-danger-50 px-4 py-3 text-sm text-danger-800 dark:border-danger-500/30 dark:bg-danger-500/10 dark:text-danger-200">
      {failure.message}
    </p>
  );

  // A job the server has closed (rolled back or expired) can no longer be confirmed; only a new upload can follow.
  const jobClosed = settled?.status === 'FAILED' || settled?.status === 'EXPIRED';
  // The confirm failed and the server could not be asked either (network down, server error): its outcome is unknown.
  const outcomeUnknown = Boolean(failure) && settled === null && (failure.isNetwork || failure.status >= 500);

  let body;
  let footer;
  if (result) {
    // Success is only ever what the server answered: status COMMITTED and the counts it sent.
    const committed = result.status === 'COMMITTED';
    body = (
      <div className="flex flex-col items-center gap-3 py-6 text-center" role="status">
        {committed ? <CheckCircle2 className="h-10 w-10 text-success-600" aria-hidden="true" /> : <AlertTriangle className="h-10 w-10 text-warning-600" aria-hidden="true" />}
        <p className="text-lg font-semibold text-slate-900">
          {committed ? t('import.done', '{count} created', { count: result.created }) : t('import.notCommitted', 'The import was not completed.')}
        </p>
        <p className="text-sm text-slate-600">
          {committed ? t('import.skipped', '{count} skipped because they were invalid or already exist.', { count: result.skipped }) : result.message}
        </p>
      </div>
    );
    footer = <Button onClick={close}>{t('common.done', 'Done')}</Button>;
  } else if (settled?.status === 'COMMITTED') {
    // The confirm's reply was lost or it was sent twice, but the server says the import did go through.
    body = (
      <div className="flex flex-col items-center gap-3 py-6 text-center" role="status">
        <CheckCircle2 className="h-10 w-10 text-success-600" aria-hidden="true" />
        <p className="text-lg font-semibold text-slate-900">
          {settled.created === null ? t('import.alreadyDone', 'This import was already completed.') : t('import.done', '{count} created', { count: settled.created })}
        </p>
        {settled.skipped !== null && (
          <p className="text-sm text-slate-600">{t('import.skipped', '{count} skipped because they were invalid or already exist.', { count: settled.skipped })}</p>
        )}
      </div>
    );
    footer = <Button onClick={close}>{t('common.done', 'Done')}</Button>;
  } else if (preview) {
    const shown = preview.rows.slice(0, MAX_SHOWN);
    body = (
      <div>
        {alert}
        {outcomeUnknown && (
          <p className="mb-4 text-sm text-slate-600">
            {t('import.unknownOutcome', 'We could not find out whether this import went through. Look at the People list before trying again.')}
          </p>
        )}
        {jobClosed && (
          <p className="mb-4 text-sm text-slate-600">
            {settled.status === 'EXPIRED'
              ? t('import.expired', 'This preview has expired and nothing was created. Upload the file again.')
              : t('import.rolledBack', 'Nothing was created. Fix the file if needed and upload it again.')}
          </p>
        )}
        {!failure && (
          <p className="mb-3 text-sm text-slate-600">
            {t('import.previewHint', 'Nothing has been created yet. Check the rows, then import the valid ones together.')}
          </p>
        )}
        <div className="mb-4 flex flex-wrap gap-2">
          <Badge tone="success" dot>
            {t('import.valid', '{count} ready', { count: counts.valid })}
          </Badge>
          <Badge tone="danger" dot>
            {t('import.invalid', '{count} with problems', { count: counts.invalid })}
          </Badge>
          <Badge tone="warning" dot>
            {t('import.duplicate', '{count} already exist', { count: counts.duplicate })}
          </Badge>
        </div>
        <div className="max-h-80 overflow-auto rounded-lg border border-slate-200">
          <table className="w-full text-start text-sm">
            <caption className="sr-only">{t('import.previewCaption', 'Rows in the file and what will happen to each')}</caption>
            <thead className="sticky top-0 bg-slate-50 text-xs font-semibold text-slate-600">
              <tr>
                <th scope="col" className="px-3 py-2 text-start">#</th>
                <th scope="col" className="px-3 py-2 text-start">{t('import.result', 'Result')}</th>
                <th scope="col" className="px-3 py-2 text-start">{t('common.name', 'Name')}</th>
                <th scope="col" className="px-3 py-2 text-start">{t('import.detail', 'Details')}</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {shown.map((row) => (
                <tr key={row.rowNumber} className={cn(row.status !== 'VALID' && 'bg-slate-50/60')}>
                  <td className="px-3 py-2 text-slate-500">{row.rowNumber}</td>
                  <td className="px-3 py-2">
                    <Badge tone={STATUS_TONE[row.status] ?? 'neutral'}>
                      {{ VALID: t('import.rowValid', 'Ready'), INVALID: t('import.rowInvalid', 'Problem'), DUPLICATE: t('import.rowDuplicate', 'Exists') }[row.status] ?? row.status}
                    </Badge>
                  </td>
                  <td className="px-3 py-2 font-medium text-slate-900">{row.values.name || '—'}</td>
                  <td className="px-3 py-2 text-slate-600">
                    {row.errors?.length ? <span className="text-danger-700 dark:text-danger-300">{row.errors.join(' · ')}</span> : <span dir="ltr">{[row.values.email, row.values.role ?? row.values.studentType].filter(Boolean).join(' · ') || '—'}</span>}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        {preview.rows.length > MAX_SHOWN && (
          <p className="mt-2 text-xs text-slate-500">{t('import.moreRows', 'Showing the first {shown} of {total} rows; all of them are imported.', { shown: MAX_SHOWN, total: preview.rows.length })}</p>
        )}
      </div>
    );
    footer = (
      <>
        <Button variant="outline" onClick={reset} disabled={busy}>
          {t('import.chooseAnother', 'Choose another file')}
        </Button>
        {!jobClosed && (
          <Button onClick={confirm} loading={busy} disabled={counts.valid === 0}>
            {t('import.confirm', 'Import {count}', { count: counts.valid })}
          </Button>
        )}
      </>
    );
  } else {
    body = (
      <div className="space-y-5">
        {alert}
        <Select
          label={t('import.type', 'What are you importing?')}
          value={type}
          onChange={(event) => {
            setType(event.target.value);
            setFailure(null);
          }}
          options={[
            { value: 'STAFF', label: t('import.typeStaff', 'Staff and teachers') },
            { value: 'PARENT', label: t('import.typeParent', 'Parents') },
            { value: 'STUDENT', label: t('import.typeStudent', 'Students (linked to their parents)') },
          ]}
          hint={explain}
        />
        <div>
          <label htmlFor="import-file" className="mb-1.5 block text-sm font-medium text-slate-700">
            {t('import.file', 'Spreadsheet (.csv or .xlsx, up to 2000 rows)')}
          </label>
          <input
            ref={fileInput}
            id="import-file"
            type="file"
            accept=".csv,.xlsx,text/csv,application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            onChange={(event) => setFile(event.target.files?.[0] ?? null)}
            className="block w-full cursor-pointer rounded-lg border border-slate-300 bg-surface text-sm text-slate-700 file:me-3 file:cursor-pointer file:border-0 file:bg-slate-100 file:px-4 file:py-2.5 file:text-sm file:font-medium file:text-slate-800 hover:file:bg-slate-200"
          />
        </div>
        <button type="button" onClick={downloadTemplate} className="inline-flex items-center gap-2 text-sm font-medium text-primary-700 hover:underline dark:text-primary-300">
          <Download className="h-4 w-4" aria-hidden="true" />
          {t('import.template', 'Download a template')}
        </button>
      </div>
    );
    footer = (
      <>
        <Button variant="outline" onClick={close} disabled={busy}>
          {t('common.cancel', 'Cancel')}
        </Button>
        <Button icon={FileSpreadsheet} onClick={upload} loading={busy} disabled={!file}>
          {t('import.preview', 'Upload and preview')}
        </Button>
      </>
    );
  }

  return (
    <Modal
      open={open}
      onClose={close}
      size="lg"
      title={t('import.title', 'Import people')}
      description={result || settled?.status === 'COMMITTED' ? undefined : t('import.hint', 'Add many people at once from a spreadsheet. You see every row before anything is created.')}
      footer={footer}
    >
      {body}
    </Modal>
  );
}
