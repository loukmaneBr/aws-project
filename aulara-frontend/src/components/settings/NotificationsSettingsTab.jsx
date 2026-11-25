import { useState } from 'react';
import { notificationApi } from '@/api/notificationApi';
import { AsyncView } from '@/components/ui/AsyncView';
import { Card, CardHeader } from '@/components/ui/Card';
import { Switch } from '@/components/ui/Input';
import { useAsync } from '@/hooks/useAsync';
import { useI18n } from '@/hooks/useI18n';
import { useToast } from '@/hooks/useToast';

/**
 * How the school reaches this person (notification-service): their own four channel flags, for every role, as the server holds them. Changing one sends only that field
 * (`PUT /api/notifications/preferences`), so nothing else is touched. The screen says what each one does today rather than offering switches that look live and are not:
 *  - in-app (the Notifications bell) is always on — the server refuses to turn it off (400), because it is how a guardian is reached about their child's safety;
 *  - email is a real switch, though mail is only sent when the school's server has email switched on;
 *  - push and attendance reminders are saved but nothing sends them yet.
 */
export function NotificationsSettingsTab() {
  const { t } = useI18n();
  const toast = useToast();
  const preferences = useAsync((signal) => notificationApi.preferences({ signal }), []);
  const [saving, setSaving] = useState(false);

  const change = async (field, value) => {
    setSaving(true);
    try {
      await notificationApi.updatePreferences({ [field]: value });
      toast.success(t('settings.saved', 'Settings saved'));
      preferences.reload();
    } catch (failure) {
      toast.error(t('notificationPrefs.failed', 'Could not save that.'), failure.message);
    } finally {
      setSaving(false);
    }
  };

  const row = (key, title, hint, control) => (
    <li key={key} className="flex items-start justify-between gap-4 py-4">
      <div className="min-w-0">
        <p className="text-sm font-medium text-slate-900">{title}</p>
        <p className="mt-0.5 text-sm text-slate-500">{hint}</p>
      </div>
      {control}
    </li>
  );

  return (
    <Card>
      <CardHeader title={t('notificationPrefs.title', 'Notification channels')} description={t('notificationPrefs.hint', 'How the school gets in touch with you.')} />
      <AsyncView state={preferences} rows={3}>
        {(data) => (
          <ul className="divide-y divide-slate-100">
            {row(
              'inApp',
              t('notificationPrefs.inApp', 'In the app (the bell)'),
              t('notificationPrefs.inAppHint', 'Always on. It is how the school reaches you about absences and changes.'),
              <Switch checked={data.inAppEnabled} disabled onChange={() => {}} label={t('notificationPrefs.inApp', 'In the app (the bell)')} />,
            )}
            {row(
              'email',
              t('notificationPrefs.email', 'Email'),
              t('notificationPrefs.emailHint', 'A copy by email. Your school has to have email switched on for it to be sent.'),
              <Switch checked={data.emailEnabled} disabled={saving} onChange={(value) => change('emailEnabled', value)} label={t('notificationPrefs.email', 'Email')} />,
            )}
            {row(
              'push',
              t('notificationPrefs.push', 'Push notifications'),
              t('notificationPrefs.pushHint', 'Your choice is saved; push notifications are not sent yet.'),
              <Switch checked={data.pushEnabled} disabled={saving} onChange={(value) => change('pushEnabled', value)} label={t('notificationPrefs.push', 'Push notifications')} />,
            )}
            {row(
              'reminders',
              t('notificationPrefs.reminders', 'Attendance reminders'),
              t('notificationPrefs.remindersHint', 'Your choice is saved; nothing sends these reminders yet.'),
              <Switch checked={data.attendanceReminders} disabled={saving} onChange={(value) => change('attendanceReminders', value)} label={t('notificationPrefs.reminders', 'Attendance reminders')} />,
            )}
          </ul>
        )}
      </AsyncView>
    </Card>
  );
}
