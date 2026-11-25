package com.aulara.user.service;

import com.aulara.common.audit.AuditRecorder;
import com.aulara.common.exception.BadRequestException;
import com.aulara.common.exception.ResourceNotFoundException;
import com.aulara.common.exception.ConflictException;
import com.aulara.common.exception.ForbiddenException;
import com.aulara.common.exception.TooManyRequestsException;
import com.aulara.common.exception.UpgradeRequiredException;
import com.aulara.common.security.CurrentUser;
import com.aulara.common.security.CurrentUserContext;
import com.aulara.common.security.Capability;
import com.aulara.common.security.Role;
import com.aulara.user.client.NotificationEmailClient;
import com.aulara.user.domain.entity.OrganizationRef;
import com.aulara.user.domain.entity.ParentStudentLink;
import com.aulara.user.domain.entity.PasswordResetToken;
import com.aulara.user.domain.entity.StudentProfile;
import com.aulara.user.domain.entity.TeacherProfile;
import com.aulara.user.domain.entity.User;
import com.aulara.user.domain.entity.UserBranch;
import com.aulara.user.domain.entity.UserCapability;
import com.aulara.user.domain.enums.CapabilityPreset;
import com.aulara.user.domain.enums.StudentType;
import com.aulara.user.domain.enums.UserStatus;
import com.aulara.user.dto.request.AdminCreateUserRequest;
import com.aulara.user.dto.request.LoginRequest;
import com.aulara.user.dto.request.UpdateOwnProfileRequest;
import com.aulara.user.dto.request.UpdateUserRequest;
import com.aulara.common.error.AuthErrorCode;
import com.aulara.user.exception.RefreshTokenException;
import com.aulara.user.dto.response.AuthResponse;
import com.aulara.user.dto.response.ChildResponse;
import com.aulara.user.dto.response.GuardianResponse;
import com.aulara.user.dto.response.PageResponse;
import com.aulara.user.dto.response.StudentRecipientsResponse;
import com.aulara.user.dto.response.UserDetailResponse;
import com.aulara.user.dto.response.UserResponse;
import com.aulara.user.dto.response.UserStatsResponse;
import com.aulara.user.exception.EmailAlreadyExistsException;
import com.aulara.user.exception.InvalidCredentialsException;
import com.aulara.user.exception.SubscriptionLockedException;
import com.aulara.user.mapper.UserMapper;
import com.aulara.user.repository.BranchRefRepository;
import com.aulara.user.repository.OrganizationRefRepository;
import com.aulara.user.repository.ParentStudentLinkRepository;
import com.aulara.user.repository.PasswordResetTokenRepository;
import com.aulara.user.repository.StudentProfileRepository;
import com.aulara.user.repository.UserBranchRepository;
import com.aulara.user.repository.UserCapabilityRepository;
import com.aulara.user.repository.TeacherProfileRepository;
import com.aulara.user.repository.UserRepository;
import com.aulara.user.repository.UserSpecifications;
import com.aulara.user.security.JwtIssuer;
import com.aulara.user.security.LoginAttemptLimiter;
import com.aulara.user.security.TokenBlacklistWriter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Every query is scoped to the caller's organization via {@link TenantResolver} (Phase 03). Ids and
 * emails resolve only within a tenant, so a caller in one organization cannot reach another's rows.
 */
@Service
public class UserService {

    private static final int MAX_PAGE_SIZE = 100;

    private final UserRepository users;
    private final StudentProfileRepository studentProfiles;
    private final TeacherProfileRepository teacherProfiles;
    private final ParentStudentLinkRepository links;
    private final PasswordEncoder passwordEncoder;
    private final JwtIssuer jwtIssuer;
    private final RefreshTokenService refreshTokens;
    private final TokenBlacklistWriter blacklist;
    private final LoginAttemptLimiter loginAttempts;
    private final TenantResolver tenant;
    private final OrganizationRefRepository organizationRefs;
    private final UserBranchRepository userBranches;
    private final UserCapabilityRepository userCapabilities;
    private final BranchRefRepository branchRefs;
    private final PasswordResetTokenRepository resetTokens;
    private final NotificationEmailClient notificationEmail;
    private final AuditRecorder audit;
    private final boolean defaultOrgFallback;
    private final int resetTtlHours;
    private final String resetLinkBase;
    private final boolean lockOnPastDue;
    /** L1: a valid BCrypt hash to compare against when no user/password is found, so login timing does
     *  not reveal whether an account exists or is active. Computed once with the real encoder. */
    private final String dummyPasswordHash;

    private final TeacherEntitlements teacherEntitlements;

    public UserService(UserRepository users, StudentProfileRepository studentProfiles,
                       TeacherProfileRepository teacherProfiles, ParentStudentLinkRepository links,
                       PasswordEncoder passwordEncoder, JwtIssuer jwtIssuer,
                       RefreshTokenService refreshTokens, TokenBlacklistWriter blacklist,
                       LoginAttemptLimiter loginAttempts,
                       TenantResolver tenant, OrganizationRefRepository organizationRefs,
                       UserBranchRepository userBranches, UserCapabilityRepository userCapabilities,
                       BranchRefRepository branchRefs,
                       PasswordResetTokenRepository resetTokens, NotificationEmailClient notificationEmail,
                       AuditRecorder audit,
                       @Value("${aulara.auth.default-org-fallback:false}") boolean defaultOrgFallback,
                       @Value("${aulara.auth.reset-token-ttl-hours:2}") int resetTtlHours,
                       @Value("${aulara.auth.reset-link-base:https://app.aulara.app/reset}") String resetLinkBase,
                       @Value("${aulara.commercial.lock-on-past-due:false}") boolean lockOnPastDue,
                       TeacherEntitlements teacherEntitlements) {
        this.teacherEntitlements = teacherEntitlements;
        this.users = users;
        this.studentProfiles = studentProfiles;
        this.teacherProfiles = teacherProfiles;
        this.links = links;
        this.passwordEncoder = passwordEncoder;
        this.dummyPasswordHash = passwordEncoder.encode("aulara-login-timing-uniformity");
        this.jwtIssuer = jwtIssuer;
        this.refreshTokens = refreshTokens;
        this.blacklist = blacklist;
        this.loginAttempts = loginAttempts;
        this.tenant = tenant;
        this.organizationRefs = organizationRefs;
        this.userBranches = userBranches;
        this.userCapabilities = userCapabilities;
        this.branchRefs = branchRefs;
        this.resetTokens = resetTokens;
        this.notificationEmail = notificationEmail;
        this.audit = audit;
        this.defaultOrgFallback = defaultOrgFallback;
        this.resetTtlHours = resetTtlHours;
        this.resetLinkBase = resetLinkBase;
        this.lockOnPastDue = lockOnPastDue;
    }

    // ------------------------------------------------------------------ auth

    /** SEC-008: one canonical email form (trim + lowercase) on every write and read path. */
    private static String normalizeEmail(String email) {
        return email == null ? null : email.trim().toLowerCase();
    }

    @Transactional
    public AuthResponse login(LoginRequest request) {
        long orgId = resolveLoginOrg(request.organizationSlug());
        String email = normalizeEmail(request.email());
        // SEC-001: per-account backoff, independent of client IP. Checked before any lookup so it applies
        // uniformly to unknown emails too — the 429 never reveals whether the account exists.
        if (loginAttempts.isLocked(orgId, email)) {
            throw new TooManyRequestsException(
                    "Too many failed attempts for this account; please wait and try again");
        }
        User user = users.findByOrganizationIdAndEmail(orgId, email).orElse(null);
        // L1 (SEC): always run exactly one BCrypt comparison — against the real hash when present, else a
        // fixed dummy hash — so an absent/inactive account costs the same as a wrong password and the
        // response time never reveals whether the account exists or is active. Never short-circuit it.
        String hashToCheck = (user != null && user.getPassword() != null) ? user.getPassword() : dummyPasswordHash;
        boolean passwordMatches = passwordEncoder.matches(request.password(), hashToCheck);
        // Unknown / INACTIVE / bad password all get the same generic 401: no account-state leaking.
        if (user == null || !user.isActive() || user.getPassword() == null || !passwordMatches) {
            loginAttempts.recordFailure(orgId, email);
            throw new InvalidCredentialsException();
        }
        loginAttempts.reset(orgId, email);
        assertNotLocked(orgId, user.getRole()); // Phase H: a past-due tenant is refused after auth (OWNER exempt so they can pay).
        // One login = one device family (Phase 14); the access token is short-lived from here on.
        var issued = refreshTokens.issueNewFamily(user.getId(), orgId);
        return new AuthResponse(jwtIssuer.issue(user.getId(), user.getRole(), orgId,
                branchIdsOf(user.getId()), capabilitiesOf(user.getId())),
                issued.token(), user.getRole(), user.getId(), jwtIssuer.expiresInSeconds());
    }

    /**
     * Exchanges a refresh token for a new access token and a rotated refresh token. The presented
     * token is verified against the live account: a user deactivated since the last refresh is refused
     * here, which is what makes the lockout complete even when the Redis blacklist is unavailable.
     */
    // noRollbackFor must be declared here too, not only on RefreshTokenService.rotate(): both join the
    // same physical transaction, and it is the outermost boundary that decides rollback. Without it,
    // the reuse-detection revocation would be rolled back on its way out.
    @Transactional(noRollbackFor = RefreshTokenException.class)
    public AuthResponse refresh(String refreshToken) {
        var rotated = refreshTokens.rotate(refreshToken);
        User user = users.findById(rotated.userId())
                .filter(User::isActive)
                .orElseThrow(() -> {
                    refreshTokens.revokeAllFamiliesOf(rotated.userId());
                    return new RefreshTokenException(AuthErrorCode.REFRESH_REVOKED,
                            "This account can no longer be refreshed; sign in again");
                });
        assertNotLocked(rotated.organizationId(), user.getRole()); // Phase H: a locked tenant cannot extend its session (OWNER exempt).
        return new AuthResponse(
                jwtIssuer.issue(user.getId(), user.getRole(), rotated.organizationId(),
                        branchIdsOf(user.getId()), capabilitiesOf(user.getId())),
                rotated.token(), user.getRole(), user.getId(), jwtIssuer.expiresInSeconds());
    }

    /** The caller's assigned branch ids, embedded in the token so the gateway can scope downstream (Phase E). */
    private List<Long> branchIdsOf(Long userId) {
        return userBranches.findByUserId(userId).stream().map(UserBranch::getBranchId).toList();
    }

    /** The caller's delegable capabilities, embedded in the token so the gateway can scope downstream (Phase K). */
    private List<Capability> capabilitiesOf(Long userId) {
        return userCapabilities.findByUserId(userId).stream().map(UserCapability::getCapability).toList();
    }

    /**
     * What a new account of this role starts with when nobody chooses (the capability model is on by default): a
     * branch manager runs their campus, front-desk staff take payments, mark attendance and enrol. Nobody else needs
     * one: admins hold everything implicitly, and a teacher acts on their own sessions by assignment.
     */
    private static CapabilityPreset defaultPresetFor(Role role) {
        return switch (role) {
            case BRANCH_MANAGER -> CapabilityPreset.BRANCH_LEAD;
            case STAFF -> CapabilityPreset.RECEPTION;
            default -> null;
        };
    }

    /** Union of a preset and an explicit list; capabilities apply only to STAFF / BRANCH_MANAGER / TEACHER. */
    private Set<Capability> resolveCapabilities(Role role, List<Capability> explicit, CapabilityPreset preset) {
        Set<Capability> resolved = new LinkedHashSet<>();
        if (preset != null) {
            resolved.addAll(preset.capabilities());
        }
        if (explicit != null) {
            resolved.addAll(explicit);
        }
        if (!resolved.isEmpty()
                && role != Role.STAFF && role != Role.BRANCH_MANAGER && role != Role.TEACHER) {
            throw new BadRequestException("capabilities apply only to STAFF, BRANCH_MANAGER or TEACHER "
                    + "(OWNER/ORG_ADMIN hold all implicitly)");
        }
        return resolved;
    }

    /**
     * Phase H: with the lock enabled, a tenant whose commercial subscription is {@code PAST_DUE} cannot
     * log in or refresh until it is reactivated (an invoice paid → ACTIVE, or an operator restore). The
     * status comes from the local registry read-model, mirrored from the control plane. If the org is
     * unknown to the read-model we do not block (fail-open, matching the rest of login). This gates
     * access only — no tenant data is touched, so un-locking restores everything instantly.
     */
    private void assertNotLocked(long orgId, Role role) {
        if (!lockOnPastDue) {
            return;
        }
        // Carve-out (Phase H): the OWNER may always sign in even while the centre is locked, so they can reach
        // billing to settle the invoice (and export) — never lock the person out of the button that unlocks them.
        // Billing/export are already OWNER-only downstream; every other role stays blocked to preserve the pressure
        // to convert. A stricter "billing-only" token scoping could narrow this later, but full OWNER login is the
        // safe, simple form of the carve-out.
        if (role == Role.OWNER) {
            return;
        }
        organizationRefs.findById(orgId).ifPresent(org -> {
            if ("PAST_DUE".equals(org.getStatus())) {
                throw new SubscriptionLockedException();
            }
        });
    }

    /**
     * Resolves the tenant to authenticate against. A slug is looked up in the registry read-model — a
     * suspended or archived organization refuses login with the same generic error as bad credentials
     * (no org oracle). With no slug, the default organization is used during the rollout window so the
     * existing center is unaffected.
     */
    private long resolveLoginOrg(String slug) {
        if (hasText(slug)) {
            OrganizationRef org = organizationRefs.findBySlug(slug.trim().toLowerCase())
                    .orElseThrow(InvalidCredentialsException::new);
            if ("SUSPENDED".equals(org.getStatus()) || "ARCHIVED".equals(org.getStatus())) {
                throw new InvalidCredentialsException();
            }
            return org.getId();
        }
        if (!defaultOrgFallback) {
            throw new BadRequestException("organizationSlug is required");
        }
        return tenant.orgId();
    }

    /**
     * Signs out this device: the current access token is blacklisted until it expires (Redis, as
     * before) and — new in Phase 14 — the refresh family behind it is revoked in the database, so no
     * successor can be minted even if the blacklist is unavailable.
     */
    @Transactional
    public void logout(String jti, String refreshToken) {
        if (jti != null && !jti.isBlank()) {
            blacklist.revoke(jti);
        }
        refreshTokens.revokeFamilyOf(refreshToken);
    }

    /**
     * Authenticated password change (R1-A): the current password must be supplied, and every *other*
     * device is signed out — a password change is how a user responds to a suspected compromise, so
     * leaving other sessions alive would defeat it. The caller keeps their own session when they
     * present its refresh token.
     */
    @Transactional
    public void changePassword(Long userId, String currentPassword, String newPassword, String keepRefreshToken) {
        User user = users.findByIdAndOrganizationId(userId, tenant.orgId())
                .orElseThrow(() -> new ResourceNotFoundException("User", userId));
        if (user.getPassword() == null || !passwordEncoder.matches(currentPassword, user.getPassword())) {
            throw new InvalidCredentialsException();
        }
        user.changePassword(passwordEncoder.encode(newPassword));

        UUID keepFamily = refreshTokens.familyOf(keepRefreshToken).orElse(null);
        refreshTokens.revokeOtherFamiliesOf(userId, keepFamily);
    }

    // --------------------------------------------------- signup owner provisioning (Phase 25)

    /**
     * Creates the INACTIVE owner of a freshly signed-up org (explicit org id — this trusted-network
     * path has no tenant context). Login stays refused until {@link #activateOwner} runs at verify.
     */
    @Transactional
    public long provisionOwner(long organizationId, String name, String email, String rawPassword) {
        String normalizedEmail = normalizeEmail(email);
        User existing = users.findByOrganizationIdAndEmail(organizationId, normalizedEmail).orElse(null);
        if (existing != null) {
            // Provisioning is two calls (create the pending owner, then activate). If the caller never learned the outcome
            // of the first (a timeout), its retry must not be refused — that would strand a pending owner nobody can
            // activate. The same email with the same password on a still-pending owner is that same request again.
            if (existing.getRole() == Role.OWNER && !existing.isActive() && existing.getPassword() != null
                    && passwordEncoder.matches(rawPassword, existing.getPassword())) {
                return existing.getId();
            }
            throw new EmailAlreadyExistsException(normalizedEmail);
        }
        User owner = new User(organizationId, name.trim(), normalizedEmail,
                passwordEncoder.encode(rawPassword), null, Role.OWNER);
        owner.deactivate(); // INACTIVE until the email is verified
        users.save(owner);
        return owner.getId();
    }

    /** Enables the owner's login at verification. Idempotent: activating an active owner is a no-op. */
    @Transactional
    public void activateOwner(long organizationId, long userId) {
        User owner = users.findByIdAndOrganizationId(userId, organizationId)
                .orElseThrow(() -> new ResourceNotFoundException("User", userId));
        owner.activate();
    }

    /**
     * Hard-deletes never-activated (INACTIVE) owners of a shell org being purged (Phase 25). Called
     * only for PENDING_VERIFICATION orgs — whose only account is the unverified owner — so it leaves
     * no residue without touching the soft-delete rule that governs live tenants.
     */
    @Transactional
    public int purgePendingOwners(long organizationId) {
        List<User> pending = users.findByOrganizationIdAndStatus(organizationId, UserStatus.INACTIVE);
        users.deleteAll(pending);
        return pending.size();
    }

    // ----------------------------------------------------- password recovery (Phase 25, R1-A)

    /**
     * Starts self-service password recovery. Enumeration-safe: an unknown slug, an unknown email, or
     * an inactive account all produce the same neutral outcome (no token, no email), so the caller's
     * uniform response can never be used to probe which addresses exist.
     */
    @Transactional
    public void forgotPassword(String slug, String email) {
        organizationRefs.findBySlug(slug.trim().toLowerCase()).ifPresent(org ->
                users.findByOrganizationIdAndEmail(org.getId(), normalizeEmail(email))
                        .filter(User::isActive)
                        .ifPresent(user -> {
                            String rawToken = ResetTokens.generate();
                            resetTokens.save(new PasswordResetToken(user.getId(), org.getId(),
                                    ResetTokens.hash(rawToken), LocalDateTime.now().plusHours(resetTtlHours)));
                            notificationEmail.sendPasswordReset(user.getEmail(), org.getId(),
                                    resetLinkBase + "?token=" + rawToken);
                        }));
    }

    /**
     * Completes recovery: sets the new password and revokes <em>every</em> refresh family — a reset is
     * a compromise response, so no prior session survives it (outstanding access tokens lapse within
     * the hour, the same tradeoff as deactivation). The token is single-use.
     */
    @Transactional
    public void resetPassword(String rawToken, String newPassword) {
        PasswordResetToken token = resetTokens.findByTokenHash(ResetTokens.hash(rawToken))
                .filter(t -> t.isUsable(LocalDateTime.now()))
                .orElseThrow(() -> new BadRequestException("this reset link is invalid or has expired"));
        User user = users.findByIdAndOrganizationId(token.getUserId(), token.getOrganizationId())
                .orElseThrow(() -> new BadRequestException("this reset link is invalid or has expired"));
        user.changePassword(passwordEncoder.encode(newPassword));
        token.markUsed();
        refreshTokens.revokeAllFamiliesOf(user.getId());
    }

    // ------------------------------------------------------- admin user CRUD

    @Transactional
    public UserDetailResponse createUser(AdminCreateUserRequest request) {
        long orgId = tenant.orgId();
        Role role = request.role();
        boolean isMinor = role == Role.STUDENT && request.studentType() == StudentType.MINOR;

        if (role == Role.STUDENT && request.studentType() == null) {
            throw new BadRequestException("studentType (MINOR or ADULT) is required for role STUDENT");
        }
        if (role == Role.TEACHER) {
            assertTeacherCapacity(orgId); // BR-16: the plan's teacher limit
        }
        if (role != Role.STUDENT && request.studentType() != null) {
            throw new BadRequestException("studentType only applies to role STUDENT");
        }
        if (role != Role.TEACHER && request.subjectArea() != null) {
            throw new BadRequestException("subjectArea only applies to role TEACHER");
        }

        List<User> guardians = List.of();
        if (isMinor) {
            if (hasText(request.email()) || hasText(request.password())) {
                throw new BadRequestException("A minor student has no login: email and password must be empty");
            }
            Set<Long> guardianIds = new LinkedHashSet<>(
                    request.guardianUserIds() == null ? List.of() : request.guardianUserIds());
            if (guardianIds.isEmpty()) {
                throw new BadRequestException("A minor student requires at least one guardian (guardianUserIds)");
            }
            guardians = guardianIds.stream().map(id -> requireActiveParent(orgId, id)).toList();
        } else {
            if (request.guardianUserIds() != null && !request.guardianUserIds().isEmpty()) {
                throw new BadRequestException("guardianUserIds only apply to a MINOR student");
            }
            if (!hasText(request.email()) || !hasText(request.password())) {
                throw new BadRequestException("email and password are required for role " + role
                        + (role == Role.STUDENT ? " (ADULT)" : ""));
            }
        }

        if (hasText(request.email()) && users.existsByOrganizationIdAndEmail(orgId, normalizeEmail(request.email()))) {
            throw new EmailAlreadyExistsException(normalizeEmail(request.email()));
        }

        List<Long> branchIds = new ArrayList<>(new LinkedHashSet<>(
                request.branchIds() == null ? List.of() : request.branchIds()));
        if (!branchIds.isEmpty()) {
            if (role != Role.BRANCH_MANAGER && role != Role.STAFF && role != Role.TEACHER) {
                throw new BadRequestException("branchIds apply only to BRANCH_MANAGER, STAFF or TEACHER");
            }
            for (Long branchId : branchIds) {
                if (!branchRefs.existsByIdAndOrganizationId(branchId, orgId)) {
                    throw new BadRequestException("Unknown branch " + branchId + " for this organization");
                }
            }
        }

        // Phase 3: a BRANCH_MANAGER creating a STAFF/TEACHER is confined to their own branch(es) and cannot
        // grant capabilities. (STUDENT/PARENT family creation carries no branch scope; the controller gates it.)
        CurrentUser creator = CurrentUserContext.get();
        if (creator != null && creator.role() != null && !creator.role().isAdminLevel()
                && (role == Role.STAFF || role == Role.TEACHER)) {
            if (creator.role() != Role.BRANCH_MANAGER) {
                throw new ForbiddenException("Not allowed to create this user");
            }
            Optional<Set<Long>> scope = CurrentUserContext.branchScope();
            if (scope.isEmpty() || branchIds.isEmpty() || !scope.get().containsAll(branchIds)) {
                throw new ForbiddenException(
                        "A branch manager may only add staff or teachers within their own branch(es)");
            }
            if (request.capabilityPreset() != null
                    || (request.capabilities() != null && !request.capabilities().isEmpty())) {
                throw new ForbiddenException("A branch manager cannot assign capabilities");
            }
        }

        User user = new User(
                orgId,
                request.name(),
                hasText(request.email()) ? normalizeEmail(request.email()) : null,
                hasText(request.password()) ? passwordEncoder.encode(request.password()) : null,
                hasText(request.phone()) ? request.phone() : null,
                role);
        users.save(user);

        switch (role) {
            case STUDENT -> {
                studentProfiles.save(new StudentProfile(orgId, user.getId(), request.studentType(),
                        request.dateOfBirth()));
                for (User guardian : guardians) {
                    links.save(new ParentStudentLink(orgId, guardian.getId(), user.getId()));
                }
            }
            case TEACHER -> teacherProfiles.save(new TeacherProfile(orgId, user.getId(), request.subjectArea()));
            default -> { /* OWNER, ORG_ADMIN, BRANCH_MANAGER, STAFF, PARENT: no extra profile */ }
        }
        for (Long branchId : branchIds) {
            userBranches.save(new UserBranch(orgId, user.getId(), branchId));
        }
        // An admin who picks neither a preset nor a list gets the role's house default; an explicit (even empty)
        // list means exactly what it says.
        CapabilityPreset preset = request.capabilityPreset() == null && request.capabilities() == null
                ? defaultPresetFor(role) : request.capabilityPreset();
        for (Capability capability : resolveCapabilities(role, request.capabilities(), preset)) {
            userCapabilities.save(new UserCapability(orgId, user.getId(), capability));
        }
        audit.record("user.created", "User", user.getId(), "created " + role + " \"" + user.getName() + "\"");
        return detail(user);
    }

    /**
     * Replaces a staff/teacher user's delegable capabilities (Phase K). Admins hold all implicitly, so
     * setting capabilities on one is rejected; an empty list clears them.
     */
    @Transactional
    public List<Capability> updateCapabilities(Long userId, List<Capability> capabilities) {
        long orgId = tenant.orgId();
        User user = users.findByIdAndOrganizationId(userId, orgId)
                .orElseThrow(() -> new ResourceNotFoundException("User", userId));
        assertMayManage(user, false);
        Set<Capability> resolved = resolveCapabilities(user.getRole(), capabilities, null);
        userCapabilities.deleteByUserId(userId);
        // Hibernate flushes inserts before deletes: without this, re-adding a capability the user already holds
        // (any update whose set overlaps the current one) violates uq_user_capability and answers 500.
        userCapabilities.flush();
        for (Capability capability : resolved) {
            userCapabilities.save(new UserCapability(orgId, userId, capability));
        }
        audit.record("user.capabilities_updated", "User", userId, "set capabilities " + resolved);
        return List.copyOf(resolved);
    }

    @Transactional
    public UserDetailResponse updateUser(Long id, UpdateUserRequest request) {
        long orgId = tenant.orgId();
        User user = users.findByIdAndOrganizationId(id, orgId)
                .orElseThrow(() -> new ResourceNotFoundException("User", id));
        assertMayManage(user, true);
        if (request.name() != null && !request.name().isBlank()) {
            user.rename(request.name().trim());
        }
        if (request.email() != null && !request.email().isBlank()
                && !request.email().equalsIgnoreCase(user.getEmail())) {
            if (user.getEmail() == null) {
                throw new BadRequestException("Cannot add login email to a minor student");
            }
            if (users.existsByOrganizationIdAndEmail(orgId, normalizeEmail(request.email()))) {
                throw new EmailAlreadyExistsException(normalizeEmail(request.email()));
            }
            user.changeEmail(normalizeEmail(request.email()));
        }
        if (request.phone() != null) {
            user.changePhone(request.phone().isBlank() ? null : request.phone().trim());
        }
        if (request.subjectArea() != null) {
            if (user.getRole() != Role.TEACHER) {
                throw new BadRequestException("subjectArea only applies to a TEACHER");
            }
            teacherProfiles.findByUserIdAndOrganizationId(id, orgId)
                    .orElseThrow(() -> new ResourceNotFoundException("TeacherProfile", id))
                    .changeSubjectArea(request.subjectArea().trim());
        }
        if (request.dateOfBirth() != null) {
            if (user.getRole() != Role.STUDENT) {
                throw new BadRequestException("dateOfBirth only applies to a STUDENT");
            }
            studentProfiles.findByUserIdAndOrganizationId(id, orgId)
                    .orElseThrow(() -> new ResourceNotFoundException("StudentProfile", id))
                    .changeDateOfBirth(request.dateOfBirth());
        }
        if (request.branchIds() != null) {
            // Phase 3: reassigning branches is an admin action — a desk role (incl. a branch manager) cannot
            // move a user between branches (which could push them outside the manager's own scope).
            CurrentUser editor = CurrentUserContext.get();
            if (editor != null && editor.role() != null && !editor.role().isAdminLevel()) {
                throw new ForbiddenException("A branch manager cannot reassign branches; ask an admin");
            }
            replaceBranches(user, request.branchIds());
        }
        audit.record("user.updated", "User", id, "updated " + user.getRole() + " \"" + user.getName() + "\"");
        return detail(user);
    }

    /**
     * Re-scopes a BRANCH_MANAGER / STAFF / TEACHER to the given campuses (empty = organization-wide again). The token
     * carries the scope, so it reaches the person at their next refresh, like a capability change.
     */
    private void replaceBranches(User user, List<Long> requested) {
        long orgId = user.getOrganizationId();
        Set<Long> wanted = new LinkedHashSet<>(requested);
        if (!wanted.isEmpty() && user.getRole() != Role.BRANCH_MANAGER && user.getRole() != Role.STAFF
                && user.getRole() != Role.TEACHER) {
            throw new BadRequestException("branchIds apply only to BRANCH_MANAGER, STAFF or TEACHER");
        }
        for (Long branchId : wanted) {
            if (!branchRefs.existsByIdAndOrganizationId(branchId, orgId)) {
                throw new BadRequestException("Unknown branch " + branchId + " for this organization");
            }
        }
        List<UserBranch> current = userBranches.findByUserId(user.getId());
        Set<Long> have = new java.util.HashSet<>();
        for (UserBranch link : current) {
            if (wanted.contains(link.getBranchId())) {
                have.add(link.getBranchId());
            } else {
                userBranches.delete(link);
            }
        }
        userBranches.flush(); // deletes before inserts, so re-adding a kept campus never trips uq_user_branch
        for (Long branchId : wanted) {
            if (!have.contains(branchId)) {
                userBranches.save(new UserBranch(orgId, user.getId(), branchId));
            }
        }
    }

    /**
     * Replaces the guardians of a minor student with exactly the given parents (at least one, each an active parent of
     * this school). Links that are not listed are removed, new ones added — the student's history is not touched.
     */
    @Transactional
    public List<GuardianResponse> replaceGuardians(Long studentUserId, List<Long> guardianUserIds) {
        long orgId = tenant.orgId();
        User student = users.findByIdAndOrganizationId(studentUserId, orgId)
                .orElseThrow(() -> new ResourceNotFoundException("Student", studentUserId));
        StudentProfile profile = student.getRole() == Role.STUDENT
                ? studentProfiles.findByUserIdAndOrganizationId(studentUserId, orgId).orElse(null) : null;
        if (profile == null || profile.getStudentType() != StudentType.MINOR) {
            throw new BadRequestException("Only a minor student has guardians");
        }
        Set<Long> wanted = new LinkedHashSet<>(guardianUserIds == null ? List.of() : guardianUserIds);
        if (wanted.isEmpty()) {
            throw new BadRequestException("A minor student requires at least one guardian (guardianUserIds)");
        }
        wanted.forEach(id -> requireActiveParent(orgId, id));

        Set<Long> have = new java.util.HashSet<>();
        for (ParentStudentLink link : links.findByStudentUserId(studentUserId)) {
            if (wanted.contains(link.getParentUserId())) {
                have.add(link.getParentUserId());
            } else {
                links.delete(link);
            }
        }
        links.flush();
        for (Long parentId : wanted) {
            if (!have.contains(parentId)) {
                links.save(new ParentStudentLink(orgId, parentId, studentUserId));
            }
        }
        audit.record("user.guardians_changed", "User", studentUserId, "guardians set to " + wanted);
        return listGuardians(studentUserId);
    }

    /**
     * A person edits their own display name and phone (name and phone only: the email is the login identity, and role,
     * status, branches and capabilities belong to the school). This is deliberately not {@link #updateUser}: that one is
     * the admin's tool and applies the "only an owner manages owners and admins" rule, which must not stand between
     * someone and their own profile.
     */
    @Transactional
    public UserDetailResponse updateOwnProfile(Long userId, UpdateOwnProfileRequest request) {
        User user = users.findByIdAndOrganizationId(userId, tenant.orgId())
                .orElseThrow(() -> new ResourceNotFoundException("User", userId));
        if (request.name() != null) {
            if (request.name().isBlank()) {
                throw new BadRequestException("name cannot be blank");
            }
            user.rename(request.name().trim());
        }
        if (request.phone() != null) {
            user.changePhone(request.phone().isBlank() ? null : request.phone().trim());
        }
        audit.record("user.profile_updated", "User", userId, "updated their own profile");
        return detail(user);
    }

    /**
     * The plan's active-teacher limit (BR-16). A refusal is confirmed against a fresh read of the limit first, so a
     * school that has just upgraded is never turned away on a stale cache.
     */
    private void assertTeacherCapacity(long orgId) {
        teacherEntitlements.allowanceFor(orgId, false).ifPresent(allowance -> {
            long used = users.countByOrganizationIdAndRoleAndStatus(orgId, Role.TEACHER, UserStatus.ACTIVE);
            if (used >= allowance) {
                int fresh = teacherEntitlements.allowanceFor(orgId, true).orElse(allowance);
                if (used >= fresh) {
                    throw new UpgradeRequiredException(used, fresh, "teachers");
                }
            }
        });
    }

    /**
     * Only an OWNER manages OWNER and ORG_ADMIN accounts (the docs' owner-only power): an admin could otherwise edit
     * an owner's email and take the account over through password recovery. Headerless internal calls are trusted; a
     * person may still edit their own profile.
     */
    private void assertMayManage(User target, boolean selfAllowed) {
        CurrentUser me = CurrentUserContext.get();
        // Delegation: a non-admin desk role manages families; a BRANCH_MANAGER additionally manages STAFF and
        // TEACHER within their own branch(es). Admin-level callers fall through to the owner/admin-protection
        // rule below; a headerless internal call (me == null) is trusted as before.
        if (me != null && me.role() != null && !me.role().isAdminLevel()) {
            Role targetRole = target.getRole();
            boolean familyTarget = targetRole == Role.STUDENT || targetRole == Role.PARENT;
            if ((me.role() == Role.STAFF || me.role() == Role.BRANCH_MANAGER) && familyTarget) {
                return; // Phase 1: STAFF / BRANCH_MANAGER manage students and parents
            }
            if (me.role() == Role.BRANCH_MANAGER && (targetRole == Role.STAFF || targetRole == Role.TEACHER)
                    && targetWithinCallerBranches(target.getId())) {
                return; // Phase 3: a branch manager manages its own branch's staff and teachers
            }
            throw new ForbiddenException("Not allowed to manage this user");
        }
        if (target.getRole() != Role.OWNER && target.getRole() != Role.ORG_ADMIN) {
            return;
        }
        if (me == null || me.role() == Role.OWNER) {
            return;
        }
        if (selfAllowed && me.userId() != null && me.userId().equals(target.getId())) {
            return;
        }
        throw new ForbiddenException("Only an owner may manage owner and admin accounts");
    }

    /** True only when the caller is branch-confined and every one of the target's branches is within that scope. */
    private boolean targetWithinCallerBranches(Long targetUserId) {
        Optional<Set<Long>> scope = CurrentUserContext.branchScope();
        if (scope.isEmpty()) {
            return false;
        }
        List<Long> targetBranches = userBranches.findByUserId(targetUserId).stream()
                .map(UserBranch::getBranchId).toList();
        return !targetBranches.isEmpty() && scope.get().containsAll(targetBranches);
    }

    @Transactional
    public void deactivateUser(Long id) {
        long orgId = tenant.orgId();
        User user = users.findByIdAndOrganizationId(id, orgId)
                .orElseThrow(() -> new ResourceNotFoundException("User", id));
        assertMayManage(user, false);
        if (user.getRole() == Role.OWNER
                && users.countByOrganizationIdAndRoleAndStatus(orgId, Role.OWNER, UserStatus.ACTIVE) <= 1) {
            throw new ConflictException("Cannot deactivate the last active OWNER of the organization");
        }
        user.deactivate();
        // Immediate lockout: the gateway rejects every outstanding token of this user (Step 17).
        blacklist.blockUser(id);
        // Phase 14: also kill the refresh families in the database. The Redis block fails open, so
        // without this a deactivated user could keep minting fresh access tokens indefinitely; now
        // the worst case is one access-token lifetime (1h).
        refreshTokens.revokeAllFamiliesOf(id);
        audit.record("user.deactivated", "User", id, "deactivated " + user.getRole() + " \"" + user.getName() + "\"");
    }

    @Transactional
    public void reactivateUser(Long id) {
        User user = users.findByIdAndOrganizationId(id, tenant.orgId())
                .orElseThrow(() -> new ResourceNotFoundException("User", id));
        assertMayManage(user, false);
        if (user.getRole() == Role.TEACHER && user.getStatus() != UserStatus.ACTIVE) {
            assertTeacherCapacity(tenant.orgId()); // bringing a teacher back counts against the plan again
        }
        user.activate();
        blacklist.unblockUser(id);
        audit.record("user.reactivated", "User", id, "reactivated " + user.getRole() + " \"" + user.getName() + "\"");
    }

    @Transactional(readOnly = true)
    public PageResponse<UserResponse> search(Role role, String q, int page, int size) {
        return search(role, q, null, null, null, page, size);
    }

    /**
     * The admin's people list: role chip, text (name or email), status, campus and a whitelisted sort
     * ({@code name|email|role|status|createdAt} with {@code ,asc|desc}); always this school's people only.
     */
    @Transactional(readOnly = true)
    public PageResponse<UserResponse> search(Role role, String q, UserStatus status, Long branchId, String sort,
                                             int page, int size) {
        Pageable pageable = PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, MAX_PAGE_SIZE), sortOf(sort));
        return PageResponse.from(
                users.findAll(UserSpecifications.withFilters(tenant.orgId(), role, q, status, branchId), pageable),
                UserMapper::toResponse);
    }

    private static Sort sortOf(String sort) {
        String[] parts = sort == null || sort.isBlank() ? new String[] {"name"} : sort.split(",");
        String property = switch (parts[0].trim()) {
            case "name", "email", "role", "status", "createdAt" -> parts[0].trim();
            default -> throw new BadRequestException("Cannot sort by '" + parts[0].trim()
                    + "'; use name, email, role, status or createdAt");
        };
        boolean descending = parts.length > 1 && "desc".equalsIgnoreCase(parts[1].trim());
        Sort primary = Sort.by(descending ? Sort.Direction.DESC : Sort.Direction.ASC, property);
        return "name".equals(property) ? primary : primary.and(Sort.by("name").ascending());
    }

    /** Active user ids of a role — internal audience resolution (notification fan-out). */
    @Transactional(readOnly = true)
    public List<Long> idsByRole(Role role) {
        return users.findAll(UserSpecifications.withFilters(tenant.orgId(), role, null)).stream()
                .filter(User::isActive)
                .map(User::getId)
                .toList();
    }

    @Transactional(readOnly = true)
    public UserStatsResponse stats() {
        long orgId = tenant.orgId();
        Map<String, Long> byRole = new LinkedHashMap<>();
        for (Role role : Role.values()) {
            byRole.put(role.name(), users.countByOrganizationIdAndRole(orgId, role));
        }
        return new UserStatsResponse(
                users.countByOrganizationIdAndRoleAndStatus(orgId, Role.STUDENT, UserStatus.ACTIVE), byRole);
    }

    // ------------------------------------------------------------- lookups

    @Transactional(readOnly = true)
    public UserResponse getUser(Long id) {
        return users.findByIdAndOrganizationId(id, tenant.orgId()).map(UserMapper::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException("User", id));
    }

    @Transactional(readOnly = true)
    public UserDetailResponse getDetail(Long id) {
        User user = users.findByIdAndOrganizationId(id, tenant.orgId())
                .orElseThrow(() -> new ResourceNotFoundException("User", id));
        CurrentUser me = CurrentUserContext.get();
        boolean self = me != null && me.userId() != null && me.userId().equals(id);
        if (!self) {
            // /api/users/me is self-service (any role); the admin detail endpoint applies the manage rules
            // (admin sees any non-owner; a desk role sees only STUDENT/PARENT).
            assertMayManage(user, true);
        }
        return detail(user);
    }

    @Transactional(readOnly = true)
    public List<ChildResponse> listChildren(Long parentUserId) {
        long orgId = tenant.orgId();
        users.findByIdAndOrganizationId(parentUserId, orgId)
                .orElseThrow(() -> new ResourceNotFoundException("Parent", parentUserId));
        return links.findByParentUserId(parentUserId).stream()
                .map(link -> childOf(orgId, link.getStudentUserId()))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<GuardianResponse> listGuardians(Long studentUserId) {
        long orgId = tenant.orgId();
        studentProfiles.findByUserIdAndOrganizationId(studentUserId, orgId)
                .orElseThrow(() -> new ResourceNotFoundException("Student", studentUserId));
        return links.findByStudentUserId(studentUserId).stream()
                .map(link -> {
                    User guardian = users.findByIdAndOrganizationId(link.getParentUserId(), orgId).orElseThrow();
                    return new GuardianResponse(guardian.getId(), guardian.getName(),
                            guardian.getEmail(), guardian.getPhone());
                })
                .toList();
    }

    /** Recipients for student-related notifications: guardians for a minor, self for an adult. */
    @Transactional(readOnly = true)
    public StudentRecipientsResponse getStudentRecipients(Long studentUserId) {
        StudentProfile profile = studentProfiles.findByUserIdAndOrganizationId(studentUserId, tenant.orgId())
                .orElseThrow(() -> new ResourceNotFoundException("Student", studentUserId));
        List<Long> recipients = profile.getStudentType() == StudentType.MINOR
                ? links.findByStudentUserId(studentUserId).stream().map(ParentStudentLink::getParentUserId).toList()
                : List.of(studentUserId);
        return new StudentRecipientsResponse(studentUserId, recipients);
    }

    /**
     * H2: names for a set of user ids in one query (id -> name), org-scoped. Missing/foreign ids are simply
     * absent from the map; the caller falls back to a placeholder. Replaces the per-id roster/attendance N+1.
     */
    @Transactional(readOnly = true)
    public Map<Long, String> namesOf(List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return Map.of();
        }
        return users.findByIdInAndOrganizationId(ids, tenant.orgId()).stream()
                .collect(Collectors.toMap(User::getId, User::getName));
    }

    /**
     * H2: recipients for a set of students in a bounded number of queries (one for the profiles, one for the
     * minors' guardian links) rather than per student. Order follows the resolved profiles; a student id with
     * no profile in the org is simply omitted.
     */
    @Transactional(readOnly = true)
    public List<StudentRecipientsResponse> getStudentRecipients(List<Long> studentUserIds) {
        if (studentUserIds == null || studentUserIds.isEmpty()) {
            return List.of();
        }
        long orgId = tenant.orgId();
        List<StudentProfile> profiles = studentProfiles.findByUserIdInAndOrganizationId(studentUserIds, orgId);
        List<Long> minorIds = profiles.stream()
                .filter(p -> p.getStudentType() == StudentType.MINOR)
                .map(StudentProfile::getUserId)
                .toList();
        Map<Long, List<Long>> guardians = minorIds.isEmpty() ? Map.of()
                : links.findByStudentUserIdIn(minorIds).stream()
                        .collect(Collectors.groupingBy(ParentStudentLink::getStudentUserId,
                                Collectors.mapping(ParentStudentLink::getParentUserId, Collectors.toList())));
        return profiles.stream()
                .map(p -> new StudentRecipientsResponse(p.getUserId(),
                        p.getStudentType() == StudentType.MINOR
                                ? guardians.getOrDefault(p.getUserId(), List.of())
                                : List.of(p.getUserId())))
                .toList();
    }

    // ------------------------------------------------------------- internal

    private User requireActiveParent(long orgId, Long parentId) {
        User parent = users.findByIdAndOrganizationId(parentId, orgId)
                .orElseThrow(() -> new ResourceNotFoundException("Guardian (parent)", parentId));
        if (parent.getRole() != Role.PARENT || !parent.isActive()) {
            throw new BadRequestException("User " + parentId + " is not an active PARENT");
        }
        return parent;
    }

    private ChildResponse childOf(long orgId, Long studentUserId) {
        User child = users.findByIdAndOrganizationId(studentUserId, orgId).orElseThrow();
        StudentProfile profile = studentProfiles.findByUserIdAndOrganizationId(studentUserId, orgId).orElseThrow();
        return new ChildResponse(child.getId(), child.getName(), profile.getStudentType(), profile.getDateOfBirth());
    }

    private UserDetailResponse detail(User user) {
        long orgId = user.getOrganizationId();
        StudentType studentType = null;
        java.time.LocalDate dateOfBirth = null;
        List<GuardianResponse> guardians = null;
        String subjectArea = null;
        List<ChildResponse> children = null;

        switch (user.getRole()) {
            case STUDENT -> {
                StudentProfile profile = studentProfiles.findByUserIdAndOrganizationId(user.getId(), orgId)
                        .orElse(null);
                if (profile != null) {
                    studentType = profile.getStudentType();
                    dateOfBirth = profile.getDateOfBirth();
                    if (profile.getStudentType() == StudentType.MINOR) {
                        guardians = listGuardians(user.getId());
                    }
                }
            }
            case TEACHER -> subjectArea = teacherProfiles.findByUserIdAndOrganizationId(user.getId(), orgId)
                    .map(TeacherProfile::getSubjectArea).orElse(null);
            case PARENT -> {
                List<ChildResponse> list = new ArrayList<>(listChildren(user.getId()));
                children = list;
            }
            default -> { /* OWNER, ORG_ADMIN, BRANCH_MANAGER, STAFF: no profile section */ }
        }
        boolean scoped = user.getRole() == Role.BRANCH_MANAGER || user.getRole() == Role.STAFF
                || user.getRole() == Role.TEACHER;
        return new UserDetailResponse(user.getId(), user.getName(), user.getEmail(), user.getPhone(),
                user.getRole(), user.getStatus(), studentType, dateOfBirth, guardians, subjectArea, children,
                scoped ? branchIdsOf(user.getId()) : null, scoped ? capabilitiesOf(user.getId()) : null);
    }

    private static boolean  hasText(String value) {
        return value != null && !value.isBlank();
    }
}
