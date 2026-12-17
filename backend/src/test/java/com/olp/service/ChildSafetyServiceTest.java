package com.olp.service;

import com.olp.dto.ChildSafetyEventResponse;
import com.olp.entity.*;
import com.olp.exception.ResourceNotFoundException;
import com.olp.repository.ChildSafetyEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.*;

class ChildSafetyServiceTest {

    private ChildSafetyEventRepository repo;
    private ChildSafetyService service;
    private User parent;
    private ChildProfile child;

    @BeforeEach
    void setUp() {
        repo = mock(ChildSafetyEventRepository.class);
        when(repo.save(any(ChildSafetyEvent.class))).thenAnswer(i -> i.getArgument(0));
        service = new ChildSafetyService(repo);
        parent = new User("Pat Parent", "pat@family.test", "hash", "parent", "active");
        parent.setId(7);
        child = new ChildProfile(parent, "Mia", AgeBand.AGE_6_7);
        child.setId(100);
    }

    @Test
    void recordsCategoryOnlyNeverText() {
        ChildSafetyEvent e = service.record(child, null, ChildSafetyEvent.CATEGORY_CHILD_DISTRESS);
        assertEquals(ChildSafetyEvent.CATEGORY_CHILD_DISTRESS, e.getCategory());
        assertEquals("TUTOR_INPUT", e.getSource());
        // The entity has no field that could hold the child's words.
        assertTrue(java.util.Arrays.stream(ChildSafetyEvent.class.getDeclaredFields())
                .filter(f -> !java.lang.reflect.Modifier.isStatic(f.getModifiers()))
                .noneMatch(f -> f.getName().toLowerCase().matches(".*(text|message|content|answer).*")));
    }

    @Test
    void ignoresMissingChildOrCategory() {
        assertNull(service.record(null, null, ChildSafetyEvent.CATEGORY_CHILD_DISTRESS));
        assertNull(service.record(child, null, null));
        verify(repo, never()).save(any());
    }

    @Test
    void mapsGuardrailReasonsAndKeepsOffTopicQuiet() {
        assertEquals("CHILD_DISTRESS", ChildSafetyService.categoryForGuardrailReason("CHILD_DISTRESS"));
        assertEquals("UNSAFE_CONTENT", ChildSafetyService.categoryForGuardrailReason("UNSAFE_CONTENT"));
        assertEquals("PROMPT_INJECTION", ChildSafetyService.categoryForGuardrailReason("PROMPT_INJECTION"));
        assertNull(ChildSafetyService.categoryForGuardrailReason("OFF_TOPIC_CHILD_SAFETY"));
        assertNull(ChildSafetyService.categoryForGuardrailReason(null));
    }

    @Test
    void parentSeesGuidanceForTheirOwnChildren() {
        ChildSafetyEvent e = new ChildSafetyEvent(child, null, ChildSafetyEvent.CATEGORY_CHILD_DISTRESS, "TUTOR_INPUT");
        e.setId(1);
        when(repo.findUnacknowledgedForParent(7)).thenReturn(List.of(e));

        List<ChildSafetyEventResponse> events = service.listOpenEvents(parent);
        assertEquals(1, events.size());
        assertEquals("Mia", events.get(0).childNickname());
        assertTrue(events.get(0).guidance().contains("check in with them gently"));
    }

    @Test
    void acknowledgeIsOwnershipScopedAndIdempotent() {
        ChildSafetyEvent e = new ChildSafetyEvent(child, null, ChildSafetyEvent.CATEGORY_PERSONAL_INFO, "TUTOR_INPUT");
        e.setId(1);
        when(repo.findByIdAndParentId(1, 7)).thenReturn(Optional.of(e));
        when(repo.findByIdAndParentId(eq(2), anyInt())).thenReturn(Optional.empty());

        ChildSafetyEventResponse first = service.acknowledge(parent, 1);
        assertNotNull(first.acknowledgedAt());
        var stamp = first.acknowledgedAt();
        assertEquals(stamp, service.acknowledge(parent, 1).acknowledgedAt(), "second acknowledge changes nothing");
        assertThrows(ResourceNotFoundException.class, () -> service.acknowledge(parent, 2));
    }

    @Test
    void onlyParentsCanReadSafetyEvents() {
        User student = new User("Stu", "s@x.test", "hash", "student", "active");
        assertThrows(AccessDeniedException.class, () -> service.listOpenEvents(student));
        assertThrows(AccessDeniedException.class, () -> service.acknowledge(null, 1));
    }

    private static int eq(int v) { return org.mockito.ArgumentMatchers.eq(v); }
}
