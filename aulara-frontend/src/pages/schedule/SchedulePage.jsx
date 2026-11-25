import { useSearchParams } from 'react-router-dom';
import { CalendarDays, CalendarOff, DoorClosed, LayoutGrid, Repeat } from 'lucide-react';
import { HolidaysTab, RoomsTab } from '@/components/schedule/CalendarSetup';
import { EmbeddedPage, PageHeader } from '@/components/ui/PageHeader';
import { Tabs } from '@/components/ui/Tabs';
import { useAuth } from '@/hooks/useAuth';
import { useI18n } from '@/hooks/useI18n';
import { hasCapability } from '@/utils/permissions';
import ChangeRequestsPage from '@/pages/changeRequests/ChangeRequestsPage';
import TimetablePage from '@/pages/timetable/TimetablePage';

/**
 * The school's Schedule, for the staff roles (a teacher, a parent or a student reaches their own timetable from their own menu): the
 * timetable itself, its weekly templates, the rooms, the holidays and the change requests teachers send. Each of those used to be its own
 * sidebar entry; they are the five tabs of this one page and live nowhere else. `?tab=` picks the tab, so a link can open any of them.
 * Every tab keeps its own rules (what the person may read or change); the tabs a role can use at all are decided here.
 */
export default function SchedulePage() {
  const { t } = useI18n();
  const { user } = useAuth();
  const [params, setParams] = useSearchParams();
  const tabs = [
    { id: 'timetable', label: t('schedule.timetable', 'Timetable'), icon: CalendarDays },
    { id: 'templates', label: t('templates.title', 'Weekly templates'), icon: LayoutGrid },
    { id: 'rooms', label: t('structure.rooms', 'Rooms'), icon: DoorClosed },
    { id: 'holidays', label: t('structure.holidays', 'Holidays'), icon: CalendarOff },
    ...(hasCapability(user, 'DECIDE_CHANGE_REQUESTS') ? [{ id: 'requests', label: t('nav.changeRequests', 'Change requests'), icon: Repeat }] : []),
  ];
  const tab = tabs.some((entry) => entry.id === params.get('tab')) ? params.get('tab') : 'timetable';

  return (
    <>
      <PageHeader title={t('nav.schedule', 'Schedule')} description={t('schedule.hint', 'The timetable, its weekly templates, the rooms, the holidays and the change requests, in one place.')} />
      <Tabs
        className="mb-6"
        label={t('nav.schedule', 'Schedule')}
        value={tab}
        onChange={(id) => setParams(id === 'timetable' ? {} : { tab: id }, { replace: true })}
        tabs={tabs}
      />
      <EmbeddedPage>
        {tab === 'timetable' && <TimetablePage view="week" />}
        {tab === 'templates' && <TimetablePage view="templates" />}
        {tab === 'rooms' && <RoomsTab />}
        {tab === 'holidays' && <HolidaysTab />}
        {tab === 'requests' && <ChangeRequestsPage />}
      </EmbeddedPage>
    </>
  );
}
