import { useState } from 'react';
import { tenantOrganizationApi } from '@/api/tenantOrganizationApi';
import { Download, LogOut } from 'lucide-react';
import { AsyncView } from '@/components/ui/AsyncView';
import { Button } from '@/components/ui/Button';
import { Card, CardHeader } from '@/components/ui/Card';
import { Input } from '@/components/ui/Input';
import { Modal } from '@/components/ui/Modal';
import { useAsync } from '@/hooks/useAsync';
import { useI18n } from '@/hooks/useI18n';
import { useToast } from '@/hooks/useToast';

/** Saves an export bundle as a file the browser downloads. */
function download(bundle, slug) {
  const blob = new Blob([JSON.stringify(bundle, null, 2)], { type: 'application/json' });
  const url = URL.createObjectURL(blob);
  const link = document.createElement('a');
  link.href = url;
  link.download = `aulara-${slug}-export-${new Date().toISOString().slice(0, 10)}.json`;
  document.body.appendChild(link);
  link.click();
  link.remove();
  URL.revokeObjectURL(url);
}

/**
 * OW-06 / OW-07: take the school's data out, and ask to leave. OWNER only (the server refuses anyone else). Exporting
 * changes nothing; asking to leave deletes nothing either — the platform must confirm, which archives the school and locks
 * everyone out, and the data is purged only after the retention window.
 */
export function DataSettingsTab() {
  const { t, formatDateTime, formatNumber } = useI18n();
  const toast = useToast();
  const state = useAsync((signal) => tenantOrganizationApi.get({ signal }), []);
  const [exporting, setExporting] = useState(false);
  const [leaving, setLeaving] = useState(false);
  const [busy, setBusy] = useState(false);
  const [typed, setTyped] = useState('');
  const [failure, setFailure] = useState('');

  const runExport = async (organization) => {
    setExporting(true);
    try {
      const bundle = await tenantOrganizationApi.export();
      download(bundle, organization.slug);
      toast.success(t('data.exported', 'Export ready.'), t('data.exportedRows', '{count} records saved to your device.', { count: formatNumber(bundle?.manifest?.totalRows ?? 0) }));
    } catch (error) {
      toast.error(t('data.exportFailed', 'The export could not be made.'), error.message);
    } finally {
      setExporting(false);
    }
  };

  const sendRequest = async () => {
    setBusy(true);
    setFailure('');
    try {
      await tenantOrganizationApi.offboard();
      setLeaving(false);
      setTyped('');
      toast.success(t('data.requested', 'Your request was sent.'), t('data.requestedHint', 'Nothing changes until the platform confirms it.'));
      state.reload();
    } catch (error) {
      setFailure(error.message);
    } finally {
      setBusy(false);
    }
  };

  return (
    <AsyncView state={state} rows={2} rowClassName="h-40 w-full">
      {(organization) => (
        <div className="grid gap-6 lg:grid-cols-2">
          <Card>
            <CardHeader title={t('data.exportTitle', 'Export your data')} description={t('data.exportHint', 'A complete copy of your school’s records — people, classes, attendance, grades, fees, messages — as one file. Only you, the owner, can do this, and each export is recorded.')} />
            <Button icon={Download} loading={exporting} onClick={() => runExport(organization)}>
              {t('data.exportButton', 'Export school data')}
            </Button>
          </Card>

          <Card>
            <CardHeader title={t('data.leaveTitle', 'Leave Aulara')} description={t('data.leaveHint', 'Ask to close your school on the platform. Nothing is deleted when you ask: the platform confirms, then everyone is signed out, and your data is erased after the retention period. Export it first.')} />
            {organization.offboardRequestedAt ? (
              <p role="status" className="rounded-lg border border-warning-200 bg-warning-50 px-4 py-3 text-sm text-warning-900 dark:border-warning-500/30 dark:bg-warning-500/10 dark:text-warning-200">
                {t('data.pending', 'You asked to leave on {date}. The platform will confirm it; until then everything works as usual.', { date: formatDateTime(organization.offboardRequestedAt) })}
              </p>
            ) : (
              <Button variant="danger" icon={LogOut} onClick={() => { setFailure(''); setTyped(''); setLeaving(true); }}>
                {t('data.leaveButton', 'Request offboarding')}
              </Button>
            )}
          </Card>

          <Modal
            open={leaving}
            onClose={busy ? undefined : () => setLeaving(false)}
            size="sm"
            title={t('data.leaveConfirmTitle', 'Ask to close your school?')}
            description={t('data.leaveConfirmMessage', 'The platform will be asked to archive {name}. Nothing is deleted yet, and you can still export your data.', { name: organization.name })}
            footer={
              <>
                <Button variant="outline" onClick={() => setLeaving(false)} disabled={busy}>{t('common.cancel', 'Cancel')}</Button>
                <Button variant="danger" loading={busy} disabled={typed !== organization.slug} onClick={sendRequest}>
                  {t('data.leaveButton', 'Request offboarding')}
                </Button>
              </>
            }
          >
            <div className="space-y-4">
              {failure && <p role="alert" className="rounded-lg border border-danger-200 bg-danger-50 px-4 py-3 text-sm text-danger-800 dark:border-danger-500/30 dark:bg-danger-500/10 dark:text-danger-200">{failure}</p>}
              <Input label={t('lifecycle.typeSlug', 'Type “{slug}” to confirm', { slug: organization.slug })} dir="ltr" value={typed} onChange={(event) => setTyped(event.target.value)} autoComplete="off" />
            </div>
          </Modal>
        </div>
      )}
    </AsyncView>
  );
}
