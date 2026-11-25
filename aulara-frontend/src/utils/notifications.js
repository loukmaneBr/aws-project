import { AlertTriangle, Bell, CircleAlert, Info } from 'lucide-react';
import { isAdminLevel } from '@/utils/permissions';

/** One look per meaning (the server's own style guide: INFO blue, ALERT red, WARNING amber). */
export const NOTIFICATION_STYLE = {
  INFO: { icon: Info, badge: 'info', box: 'bg-info-50 text-info-700 dark:bg-info-500/10 dark:text-info-300' },
  ALERT: { icon: CircleAlert, badge: 'danger', box: 'bg-danger-50 text-danger-700 dark:bg-danger-500/10 dark:text-danger-300' },
  WARNING: { icon: AlertTriangle, badge: 'warning', box: 'bg-warning-50 text-warning-700 dark:bg-warning-500/10 dark:text-warning-300' },
};
export const styleOf = (type) => NOTIFICATION_STYLE[type] ?? { icon: Bell, badge: 'neutral', box: 'bg-slate-100 text-slate-600' };

/**
 * Where a notification leads, by what it is about and who is reading. The server gives the kind of record and (sometimes) its
 * id, never a URL; the pages here are per-person lists, so the kind decides the page and the id is not needed. Returns null
 * when there is nowhere useful to go (a broadcast, or a kind this person has no page for).
 */
export function notificationTarget(notification, user) {
  const family = user.role === 'student' || user.role === 'parent';
  const admin = isAdminLevel(user);
  switch (notification.relatedEntityType) {
    case 'SESSION':
      return user.role === 'school_admin' ? '/app/schedule' : '/app/timetable';
    case 'CHARGE':
    case 'PAYMENT':
      return family ? '/app/payments' : '/app/fees';
    case 'SUBSCRIPTION':
      if (family) return '/app/my-plans';
      return admin ? '/app/subscriptions' : '/app/fees';
    case 'CHANGE_REQUEST':
      return user.role === 'teacher' ? '/app/timetable' : '/app/schedule?tab=requests';
    case 'ORGANIZATION':
      return admin ? '/app/organization' : null;
    default:
      return null;
  }
}
