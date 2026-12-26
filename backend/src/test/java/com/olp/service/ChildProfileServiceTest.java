package com.olp.service;

import com.olp.dto.ChildProfileRequest;
import com.olp.dto.ChildProfileResponse;
import com.olp.dto.ChildSessionResponse;
import com.olp.entity.AgeBand;
import com.olp.entity.ChildProfile;
import com.olp.entity.User;
import com.olp.exception.ResourceNotFoundException;
import com.olp.repository.ChildProfileRepository;
import com.olp.security.JwtUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

class ChildProfileServiceTest {

    private static final String SECRET = "child-profile-service-test-secret-0123456789";

    private ChildProfileRepository repo;
    private BCryptPasswordEncoder encoder;
    private JwtUtil jwtUtil;
    private ChildProfileService service;
    private User parent;

    @BeforeEach
    void setUp() {
        repo = mock(ChildProfileRepository.class);
        encoder = new BCryptPasswordEncoder(4); // low cost keeps the suite fast
        jwtUtil = new JwtUtil(SECRET, 3_600_000L);
        service = new ChildProfileService(repo, encoder, jwtUtil, 90);
        parent = new User("Pat Parent", "pat@family.test", "hash", "parent", "active");
        parent.setId(7);
        when(repo.save(any(ChildProfile.class))).thenAnswer(inv -> {
            ChildProfile c = inv.getArgument(0);
            if (c.getId() == null) c.setId(100);
            return c;
        });
    }

    private ChildProfile ownedChild(String pin) {
        ChildProfile child = new ChildProfile(parent, "Mia", AgeBand.AGE_6_7);
        child.setId(100);
        if (pin != null) child.setQuickPinHash(encoder.encode(pin));
        when(repo.findByIdAndParentId(100, 7)).thenReturn(Optional.of(child));
        return child;
    }

    // ---- creation & zero-PII validation -------------------------------------------------

    @Test
    void createsChildWithDefaultsAndNeverExposesPinHash() {
        ChildProfileResponse res = service.createChild(parent,
                new ChildProfileRequest("  Mia   Rose ", "6-7", null, null, "1234", null, null));

        assertEquals("Mia Rose", res.nickname(), "whitespace is collapsed");
        assertEquals("6-7", res.ageBand());
        assertEquals("owl", res.avatarKey());
        assertEquals(10, res.dailyGoalMinutes());
        assertTrue(res.hasPin());

        verify(repo).save(argThat(c -> c.getQuickPinHash() != null
                && !c.getQuickPinHash().contains("1234")
                && encoder.matches("1234", c.getQuickPinHash())));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Sam99", "mia@x.com", "www.example.com", "9876543210", " ", "", "Abcdefghijklmnopqrstuvwxy", "-Mia", "Mia!"})
    void rejectsNicknamesThatCouldCarryPersonalData(String nickname) {
        assertThrows(IllegalArgumentException.class,
                () -> service.createChild(parent, new ChildProfileRequest(nickname, "6-7", null, null, null, null, null)));
        verify(repo, never()).save(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"Mia", "D'Arcy-Lee", "Zoë", "Ana Maria", "Ishaan"})
    void acceptsOrdinaryNicknames(String nickname) {
        assertDoesNotThrow(() -> service.createChild(parent, new ChildProfileRequest(nickname, "4-5", null, null, null, null, null)));
    }

    @Test
    void rejectsUnknownAgeBandAvatarGoalAndPinShape() {
        assertThrows(IllegalArgumentException.class, () -> service.createChild(parent, new ChildProfileRequest("Mia", "6-8", null, null, null, null, null)));
        assertThrows(IllegalArgumentException.class, () -> service.createChild(parent, new ChildProfileRequest("Mia", "6-7", "dragon", null, null, null, null)));
        assertThrows(IllegalArgumentException.class, () -> service.createChild(parent, new ChildProfileRequest("Mia", "6-7", null, 90, null, null, null)));
        assertThrows(IllegalArgumentException.class, () -> service.createChild(parent, new ChildProfileRequest("Mia", "6-7", null, null, "12a4", null, null)));
        assertThrows(IllegalArgumentException.class, () -> service.createChild(parent, new ChildProfileRequest("Mia", "6-7", null, null, "12345", null, null)));
    }

    @Test
    void capsActiveChildrenPerFamily() {
        when(repo.countActiveByParentId(7)).thenReturn((long) ChildProfileService.MAX_ACTIVE_CHILDREN);
        assertThrows(IllegalStateException.class,
                () -> service.createChild(parent, new ChildProfileRequest("Mia", "6-7", null, null, null, null, null)));
    }

    @Test
    void onlyParentsCanManageChildren() {
        User student = new User("Stu", "s@x.test", "hash", "student", "active");
        student.setId(8);
        ChildProfileRequest req = new ChildProfileRequest("Mia", "6-7", null, null, null, null, null);
        assertThrows(AccessDeniedException.class, () -> service.createChild(student, req));
        assertThrows(AccessDeniedException.class, () -> service.listChildren(student));
        assertThrows(AccessDeniedException.class, () -> service.startChildSession(student, 100, null));
        assertThrows(AccessDeniedException.class, () -> service.createChild(null, req));
    }

    @Test
    void anotherFamilysChildLooksMissing() {
        when(repo.findByIdAndParentId(anyInt(), anyInt())).thenReturn(Optional.empty());
        assertThrows(ResourceNotFoundException.class, () -> service.startChildSession(parent, 555, null));
        assertThrows(ResourceNotFoundException.class, () -> service.archiveChild(parent, 555));
    }

    // ---- update & archive ---------------------------------------------------------------

    @Test
    void updateChangesOnlyProvidedFieldsAndCanClearPin() {
        ChildProfile child = ownedChild("1234");
        child.setPinFailedAttempts(3);

        ChildProfileResponse res = service.updateChild(parent, 100,
                new ChildProfileRequest(null, "8-9", "rocket", null, null, true, null));

        assertEquals("Mia", res.nickname());
        assertEquals("8-9", res.ageBand());
        assertEquals("rocket", res.avatarKey());
        assertFalse(res.hasPin());
        assertEquals(0, child.getPinFailedAttempts());
    }

    @Test
    void archivedChildCannotStartASession() {
        ChildProfile child = ownedChild(null);
        service.archiveChild(parent, 100);
        assertFalse(child.getActive());
        assertThrows(ResourceNotFoundException.class, () -> service.startChildSession(parent, 100, null));
    }

    // ---- session token & PIN lockout ---------------------------------------------------

    @Test
    void childWithoutPinGetsAScopedTokenCarryingNoPersonalData() {
        ownedChild(null);
        ChildSessionResponse session = service.startChildSession(parent, 100, null);

        JwtUtil.ChildSessionClaims claims = jwtUtil.parseChildSessionToken(session.token()).orElseThrow();
        assertEquals(100, claims.childProfileId());
        assertEquals(7, claims.parentId());
        assertEquals("6-7", claims.ageBand());
        assertNotNull(session.expiresAt());
        assertThrows(NumberFormatException.class, () -> jwtUtil.getUserIdFromToken(session.token()),
                "a child token must never be readable as a user id");
    }

    @Test
    void wrongPinIsForbiddenNotUnauthorizedAndCountsFailures() {
        ChildProfile child = ownedChild("1234");

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.startChildSession(parent, 100, "9999"));
        assertEquals(HttpStatus.FORBIDDEN, ex.getStatusCode(), "401 would sign the parent out (BUG-31)");
        assertEquals(1, child.getPinFailedAttempts());

        assertThrows(ResponseStatusException.class, () -> service.startChildSession(parent, 100, null));
        assertEquals(2, child.getPinFailedAttempts());
    }

    @Test
    void fiveWrongPinsLockTheProfileThenACorrectPinStillWaits() {
        ChildProfile child = ownedChild("1234");
        for (int i = 0; i < ChildProfileService.MAX_PIN_FAILURES; i++) {
            assertThrows(ResponseStatusException.class, () -> service.startChildSession(parent, 100, "0000"));
        }
        assertNotNull(child.getPinLockedUntil());
        assertTrue(child.getPinLockedUntil().isAfter(LocalDateTime.now()));

        ResponseStatusException locked = assertThrows(ResponseStatusException.class,
                () -> service.startChildSession(parent, 100, "1234"));
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, locked.getStatusCode());
    }

    @Test
    void correctPinAfterLockoutExpiresResetsCounters() {
        ChildProfile child = ownedChild("1234");
        child.setPinFailedAttempts(2);
        child.setPinLockedUntil(LocalDateTime.now().minusMinutes(1));

        assertNotNull(service.startChildSession(parent, 100, "1234").token());
        assertEquals(0, child.getPinFailedAttempts());
        assertNull(child.getPinLockedUntil());
    }

    @Test
    void listsOnlyActiveChildrenOfThisParent() {
        ChildProfile a = new ChildProfile(parent, "Mia", AgeBand.AGE_6_7);
        ChildProfile b = new ChildProfile(parent, "Leo", AgeBand.AGE_4_5);
        when(repo.findActiveByParentId(7)).thenReturn(List.of(a, b));
        assertEquals(List.of("Mia", "Leo"), service.listChildren(parent).stream().map(ChildProfileResponse::nickname).toList());
    }

    @Test
    void hintLanguageDefaultsToEnglishAndAcceptsOnlyKnownOnes() {
        when(repo.save(any(ChildProfile.class))).thenAnswer(inv -> inv.getArgument(0));
        assertEquals("en", service.createChild(parent, new ChildProfileRequest("Mia", "6-7", null, null, null, null, null)).hintLanguage());
        assertEquals("gu", service.createChild(parent, new ChildProfileRequest("Mia", "6-7", null, null, null, null, "gu")).hintLanguage());
        assertThrows(IllegalArgumentException.class,
                () -> service.createChild(parent, new ChildProfileRequest("Mia", "6-7", null, null, null, null, "xx")));
    }
}
