package com.olp.service;

import com.olp.dto.ChildProfileRequest;
import com.olp.dto.ChildProfileResponse;
import com.olp.dto.ChildSessionResponse;
import com.olp.dto.SlateLearnerResponse;
import com.olp.entity.AgeBand;
import com.olp.entity.ChildProfile;
import com.olp.entity.User;
import com.olp.exception.ResourceNotFoundException;
import com.olp.repository.ChildProfileRepository;
import com.olp.repository.UserRepository;
import com.olp.security.ChildPrincipal;
import com.olp.security.JwtUtil;
import com.olp.security.UserRoles;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Parent-owned, zero-PII child learner profiles and the child learning-session token.
 *
 * <p>Privacy rules enforced here and again by database constraints: a nickname may contain only
 * letters, spaces, hyphens and apostrophes, so no phone number, house number, email address or URL can
 * be stored for a child; age is a band, never a birthdate; the optional PIN is stored only as a hash.</p>
 */
@Service
public class ChildProfileService {

    public static final int MAX_ACTIVE_CHILDREN = 4;
    public static final int MAX_PIN_FAILURES = 5;
    public static final Duration PIN_LOCKOUT = Duration.ofMinutes(5);
    private static final Set<String> HINT_LANGUAGES = Set.of("en", "hi", "gu");
    public static final Set<String> AVATARS = Set.of("owl", "fox", "panda", "rocket", "star", "turtle", "whale", "dino");

    /** Same shape as chk_child_profiles_nickname: a letter, then up to 23 letters, spaces, hyphens or apostrophes. */
    static final Pattern NICKNAME = Pattern.compile("^\\p{L}[\\p{L} '\\-]{0,23}$");
    static final Pattern PIN = Pattern.compile("^\\d{4}$");

    private final ChildProfileRepository childProfileRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtil jwtUtil;
    private final Duration sessionTtl;
    private UserRepository users;

    public ChildProfileService(ChildProfileRepository childProfileRepository,
                               PasswordEncoder passwordEncoder,
                               JwtUtil jwtUtil,
                               @Value("${app.child-session.ttl-minutes:90}") long sessionTtlMinutes) {
        this.childProfileRepository = childProfileRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtUtil = jwtUtil;
        this.sessionTtl = Duration.ofMinutes(Math.max(5, Math.min(sessionTtlMinutes, 240)));
    }

    @Autowired(required = false)
    public void setUsers(UserRepository users) {
        this.users = users;
    }

    @Transactional(readOnly = true)
    public List<ChildProfileResponse> listChildren(User parent) {
        requireParent(parent);
        return childProfileRepository.findActiveByParentId(parent.getId()).stream().map(ChildProfileService::toResponse).toList();
    }

    @Transactional
    public ChildProfileResponse createChild(User parent, ChildProfileRequest request) {
        requireParent(parent);
        if (request == null) {
            throw new IllegalArgumentException("Child profile details are required");
        }
        // Two requests at once would both count three, so a family's additions take turns.
        if (users != null) users.lockForPhoneVerification(parent.getId());
        if (childProfileRepository.countActiveByParentId(parent.getId()) >= MAX_ACTIVE_CHILDREN) {
            throw new IllegalStateException("A family can have up to " + MAX_ACTIVE_CHILDREN + " child profiles");
        }
        ChildProfile child = new ChildProfile(parent, normalizeNickname(request.nickname()), AgeBand.fromCode(request.ageBand()));
        child.setAvatarKey(request.avatarKey() == null ? "owl" : validateAvatar(request.avatarKey()));
        child.setDailyGoalMinutes(request.dailyGoalMinutes() == null ? 10 : validateGoal(request.dailyGoalMinutes()));
        if (request.hintLanguage() != null) child.setHintLanguage(validateLanguage(request.hintLanguage()));
        if (request.pin() != null) {
            child.setQuickPinHash(hashPin(request.pin()));
        }
        return toResponse(childProfileRepository.save(child));
    }

    @Transactional
    public ChildProfileResponse updateChild(User parent, Integer childId, ChildProfileRequest request) {
        ChildProfile child = loadOwnedActive(parent, childId);
        if (request == null) {
            return toResponse(child);
        }
        if (request.nickname() != null) child.setNickname(normalizeNickname(request.nickname()));
        if (request.ageBand() != null) child.setAgeBand(AgeBand.fromCode(request.ageBand()).code());
        if (request.avatarKey() != null) child.setAvatarKey(validateAvatar(request.avatarKey()));
        if (request.dailyGoalMinutes() != null) child.setDailyGoalMinutes(validateGoal(request.dailyGoalMinutes()));
        if (request.hintLanguage() != null) child.setHintLanguage(validateLanguage(request.hintLanguage()));
        if (Boolean.TRUE.equals(request.clearPin())) {
            child.setQuickPinHash(null);
            resetPinFailures(child);
        } else if (request.pin() != null) {
            child.setQuickPinHash(hashPin(request.pin()));
            resetPinFailures(child);
        }
        return toResponse(childProfileRepository.save(child));
    }

    /** Archives (soft-deletes) a child. Their open learning sessions end on the next request. */
    @Transactional
    public void archiveChild(User parent, Integer childId) {
        ChildProfile child = loadOwnedActive(parent, childId);
        child.setActive(Boolean.FALSE);
        childProfileRepository.save(child);
    }

    /**
     * Unlocks a child's learning session for an authenticated parent. A wrong PIN is a 403, not a 401:
     * a 401 would trip the frontend's global session wipe and sign the parent out over a sibling's typo.
     * The failure counter is persisted even though the request fails, hence {@code noRollbackFor}.
     */
    @Transactional(noRollbackFor = ResponseStatusException.class)
    public ChildSessionResponse startChildSession(User parent, Integer childId, String pin) {
        ChildProfile child = loadOwnedActive(parent, childId);
        LocalDateTime now = LocalDateTime.now();
        if (child.isPinLocked(now)) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "Too many PIN attempts. Please try again in a few minutes.");
        }
        if (child.hasPin()) {
            boolean matches = pin != null && PIN.matcher(pin).matches() && passwordEncoder.matches(pin, child.getQuickPinHash());
            if (!matches) {
                int failures = (child.getPinFailedAttempts() == null ? 0 : child.getPinFailedAttempts()) + 1;
                if (failures >= MAX_PIN_FAILURES) {
                    child.setPinFailedAttempts(0);
                    child.setPinLockedUntil(now.plus(PIN_LOCKOUT));
                } else {
                    child.setPinFailedAttempts(failures);
                }
                childProfileRepository.save(child);
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "That PIN doesn't match");
            }
        }
        boolean hadFailures = child.getPinFailedAttempts() != null && child.getPinFailedAttempts() > 0;
        if (hadFailures || child.getPinLockedUntil() != null) {
            resetPinFailures(child);
            childProfileRepository.save(child);
        }
        Instant expiresAt = Instant.now().plus(sessionTtl);
        String token = jwtUtil.generateChildSessionToken(child.getId(), parent.getId(), child.getAgeBand(), sessionTtl.toMillis());
        return new ChildSessionResponse(token, expiresAt, toResponse(child));
    }

    /** The current learner, as the child studio sees it. */
    @Transactional(readOnly = true)
    public SlateLearnerResponse describeLearner(ChildPrincipal principal) {
        if (principal == null) {
            throw new AccessDeniedException("A child learning session is required");
        }
        ChildProfile child = childProfileRepository.findByIdAndParentId(principal.childProfileId(), principal.parentId())
                .filter(c -> Boolean.TRUE.equals(c.getActive()))
                .orElseThrow(() -> new ResourceNotFoundException("Learner not found"));
        return new SlateLearnerResponse(child.getId(), child.getNickname(), child.getAgeBand(),
                child.getAvatarKey(), child.getDailyGoalMinutes(), child.getHintLanguage());
    }

    private ChildProfile loadOwnedActive(User parent, Integer childId) {
        requireParent(parent);
        return childProfileRepository.findByIdAndParentId(childId, parent.getId())
                .filter(c -> Boolean.TRUE.equals(c.getActive()))
                .orElseThrow(() -> new ResourceNotFoundException("Child profile not found"));
    }

    private static void requireParent(User user) {
        if (user == null || !UserRoles.PARENT.equals(user.getRole())) {
            throw new AccessDeniedException("Only parent accounts can manage child profiles");
        }
    }

    static String normalizeNickname(String raw) {
        String collapsed = raw == null ? "" : raw.trim().replaceAll("\\s+", " ");
        if (!NICKNAME.matcher(collapsed).matches()) {
            throw new IllegalArgumentException(
                    "Nickname must be 1-24 letters (spaces, hyphens and apostrophes allowed); no numbers, emails or links");
        }
        return collapsed;
    }

    private static String validateAvatar(String avatarKey) {
        String key = avatarKey.trim().toLowerCase(java.util.Locale.ROOT);
        if (!AVATARS.contains(key)) {
            throw new IllegalArgumentException("Unknown avatar");
        }
        return key;
    }

    private static String validateLanguage(String language) {
        if (!HINT_LANGUAGES.contains(language)) {
            throw new IllegalArgumentException("Unknown hint language");
        }
        return language;
    }

    private static int validateGoal(int minutes) {
        if (minutes < 5 || minutes > 60) {
            throw new IllegalArgumentException("Daily goal must be between 5 and 60 minutes");
        }
        return minutes;
    }

    private String hashPin(String pin) {
        if (!PIN.matcher(pin).matches()) {
            throw new IllegalArgumentException("PIN must be exactly 4 digits");
        }
        return passwordEncoder.encode(pin);
    }

    private static void resetPinFailures(ChildProfile child) {
        child.setPinFailedAttempts(0);
        child.setPinLockedUntil(null);
    }

    static ChildProfileResponse toResponse(ChildProfile c) {
        return new ChildProfileResponse(c.getId(), c.getNickname(), c.getAgeBand(), c.getAvatarKey(),
                c.getDailyGoalMinutes(), c.hasPin(), Boolean.TRUE.equals(c.getActive()), c.getHintLanguage());
    }
}
