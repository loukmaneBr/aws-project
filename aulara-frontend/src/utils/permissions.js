/**
 * The one place the app decides what the signed-in person may do. It mirrors how the backend itself represents authorization
 * (aulara-common `Role`, `Capability`, `CurrentUser`):
 *
 *   • the role is one of OWNER, ORG_ADMIN, BRANCH_MANAGER, STAFF, TEACHER, PARENT, STUDENT (a school login) or PLATFORM_ADMIN
 *     (the platform operator's own token) — it comes from the API, `user.apiRole`;
 *   • OWNER and ORG_ADMIN are the admin-level roles and hold EVERY capability implicitly, which is why the API leaves their
 *     `capabilities` empty; everyone else holds exactly the capabilities `/api/users/me` lists (`user.capabilities`);
 *   • a capability is always also bounded by branch scope: `user.branchIds` is the person's branches, empty meaning the whole
 *     school.
 *
 * This is only for deciding what to show. Hiding a button is not security: the server checks the same things on every call.
 */

const ADMIN_LEVEL = ['OWNER', 'ORG_ADMIN'];

/** Backend `Role.isAdminLevel()`: owners and administrators. Takes a backend role value. */
export const isAdminRole = (role) => ADMIN_LEVEL.includes(role);

/** Is this person an owner or an administrator? */
export const isAdminLevel = (user) => isAdminRole(user?.apiRole);

export const isOwner = (user) => user?.apiRole === 'OWNER';

/**
 * Backend `CurrentUserContext.hasCapability`: admin-level roles hold all, anyone else needs the capability in their list.
 * Business rule: a TEACHER works only on their own sessions and never holds a capability, whatever the server's /me lists for them
 * (the server still accepts capabilities for a teacher, see docs/BACKEND_ISSUES.md), so for a teacher this is always false.
 */
export const hasCapability = (user, capability) => user?.apiRole !== 'TEACHER' && (isAdminLevel(user) || (user?.capabilities ?? []).includes(capability));

/** A person limited to some branches of the school (empty = the whole school). */
export const isBranchScoped = (user) => (user?.branchIds ?? []).length > 0;
