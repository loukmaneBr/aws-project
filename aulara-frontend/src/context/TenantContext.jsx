import { createContext, useCallback, useMemo, useState } from 'react';
import { tenantOrganizationApi } from '@/api/tenantOrganizationApi';
import { userLookupApi } from '@/api/userLookupApi';
import { useAsync } from '@/hooks/useAsync';
import { useAuth } from '@/hooks/useAuth';
import { ROLES, STORAGE_KEYS } from '@/utils/constants';
import { readStorage, writeStorage } from '@/utils/storage';

export const TenantContext = createContext(null);

/** The school's own record (`GET /api/organization`, readable by every school role) in the shape the shell components use. */
function toTenantSchool(dto) {
  return {
    id: dto.slug,
    organizationId: dto.id,
    slug: dto.slug,
    name: dto.name,
    tagline: dto.tagline ?? '',
    city: dto.publicCity ?? '',
    country: dto.publicCountry ?? '',
    theme: dto.theme ?? null,
    brandColor: dto.brandColor ?? null,
    logo: dto.logoUrl ?? null,
    cover: dto.coverUrl ?? null,
    status: dto.status, // ACTIVE | TRIAL | PAST_DUE | SUSPENDED | …, as the server names it
    timezone: dto.timezone ?? null,
    branches: dto.branches ?? [],
  };
}

/**
 * "Which school and which branches am I working in?" — all of it from the backend.
 *  - Every school account belongs to exactly one school, the one in its access token; its record comes from the API (loading and
 *    error states are exposed, there is no stand-in while it loads or when it fails). The platform operator belongs to none.
 *  - A person limited to some branches (`user.branchIds`, empty = the whole school) gets `branchScope.branches` = exactly
 *    those; nobody is shown a branch the server did not assign. The API has no branch switching, so there is none here.
 *  - It also tracks which child a parent is currently viewing: the parent's REAL children (`GET /api/users/parents/{id}/children`,
 *    the same links the family pages read). The choice is remembered (as a student id); an unknown or stale one falls back to
 *    the first child.
 */
export function TenantProvider({ children }) {
  const { user } = useAuth();
  const [selectedChildId, setSelectedChildId] = useState(() => readStorage(STORAGE_KEYS.child));

  const inSchool = Boolean(user) && user.role !== ROLES.SUPER_ADMIN;
  const organization = useAsync((signal) => (inSchool ? tenantOrganizationApi.get({ signal }) : Promise.resolve(null)), [inSchool, user?.organizationId]);
  const currentSchool = useMemo(() => (organization.data ? toTenantSchool(organization.data) : null), [organization.data]);

  const branchScope = useMemo(() => {
    const assigned = user?.branchIds ?? [];
    const all = currentSchool?.branches ?? [];
    return { scoped: assigned.length > 0, branches: assigned.length > 0 ? all.filter((branch) => assigned.includes(branch.id)) : all };
  }, [user?.branchIds, currentSchool]);

  const selectChild = useCallback((id) => {
    setSelectedChildId(id);
    writeStorage(STORAGE_KEYS.child, id);
  }, []);

  const isParent = user?.role === ROLES.PARENT;
  const realChildren = useAsync((signal) => (isParent && user.apiUserId ? userLookupApi.listChildren(user.apiUserId, { signal }) : Promise.resolve(null)), [isParent, user?.apiUserId]);

  const children_ = useMemo(
    () => (realChildren.data ?? []).map((child) => ({ id: child.studentId, studentId: child.studentId, name: child.name, type: child.type, dateOfBirth: child.dateOfBirth })),
    [realChildren.data],
  );

  /** The child the family pages show: the remembered one if it is still linked to this parent, else the first. */
  const activeChild = useMemo(
    () => (isParent ? (children_.find((child) => String(child.id) === String(selectedChildId)) ?? children_[0] ?? null) : null),
    [isParent, children_, selectedChildId],
  );

  const value = useMemo(
    () => ({
      /** The school's organization id (from the access token), or null for the platform operator. */
      currentSchoolId: inSchool ? (user.organizationId ?? null) : null,
      currentSchool,
      schoolLoading: organization.loading && !organization.data,
      schoolError: organization.error,
      reloadSchool: organization.reload,
      branchScope,
      children: children_,
      activeChild,
      childrenLoading: realChildren.loading,
      childrenError: realChildren.error,
      reloadChildren: realChildren.reload,
      /**
       * The student record the pages still on the sample database read. There is none to give them — the sample database knows
       * nobody who really signs in — so they show their "no student" state until they are rebuilt on the API.
       */
      activeStudent: null,
      selectChild,
    }),
    [inSchool, user?.organizationId, currentSchool, organization.loading, organization.data, organization.error, organization.reload, branchScope, children_, activeChild, realChildren.loading, realChildren.error, realChildren.reload, selectChild],
  );

  return <TenantContext.Provider value={value}>{children}</TenantContext.Provider>;
}
