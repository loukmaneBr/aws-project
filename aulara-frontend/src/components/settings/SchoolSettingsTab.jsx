import { schoolMediaApi } from '@/api/schoolMediaApi';
import { tenantOrganizationApi } from '@/api/tenantOrganizationApi';
import { SchoolProfileTab } from '@/components/superadmin/SchoolProfileTab';
import { AsyncView } from '@/components/ui/AsyncView';
import { useAsync } from '@/hooks/useAsync';
import { useAuth } from '@/hooks/useAuth';
import { isOwner } from '@/utils/permissions';
import { useTenant } from '@/hooks/useTenant';

/** The shared profile form says which image it means (`logo`, `cover`, `gallery`); each one is its own route of the media controller. */
const media = {
  upload: (kind, file) => (kind === 'logo' ? schoolMediaApi.replaceLogo(file) : kind === 'cover' ? schoolMediaApi.replaceCover(file) : schoolMediaApi.addPhoto(file)),
  remove: (kind, file) => (kind === 'logo' ? schoolMediaApi.removeLogo() : kind === 'cover' ? schoolMediaApi.removeCover() : schoolMediaApi.removePhoto(file)),
};

/**
 * OW-01 / OW-02 / OW-08 (and AD-45..47 for an admin): the school's profile, public contact, colours, logo / cover / gallery
 * and public-directory opt-in, against the school's own API. It is the same form the platform operator uses, told to call
 * the tenant endpoints. Two things depend on who is signed in:
 *   - only the OWNER sees the switch that lets admins edit the branding;
 *   - an ADMIN the owner has barred sees the branding controls disabled and never sends them (the server would refuse the
 *     whole request, not just those fields).
 */
export function SchoolSettingsTab() {
  const { user } = useAuth();
  const { reloadSchool } = useTenant();
  const state = useAsync((signal) => tenantOrganizationApi.get({ signal }), []);
  const owner = isOwner(user);
  // The sidebar, theme and school name of the whole app read the same record, so they are refreshed with this form.
  const changed = () => {
    state.reload();
    reloadSchool();
  };

  return (
    <AsyncView state={state} rows={4} rowClassName="h-40 w-full">
      {(organization) => (
        <SchoolProfileTab
          overview={{ organization }}
          onChanged={changed}
          actions={{
            update: tenantOrganizationApi.update,
            media,
            listing: true,
            mayGrantBranding: owner,
            brandingLocked: !owner && organization.adminsMayEditBranding === false,
          }}
        />
      )}
    </AsyncView>
  );
}
