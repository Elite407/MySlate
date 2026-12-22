package com.olp.controller;

import com.olp.dto.ReadingCheckRequest;
import com.olp.dto.ReadingCheckResponse;
import com.olp.entity.AgeBand;
import com.olp.entity.ChildProfile;
import com.olp.entity.ChildSafetyEvent;
import com.olp.entity.User;
import com.olp.repository.ChildProfileRepository;
import com.olp.security.ChildPrincipal;
import com.olp.service.AiGuardrailService;
import com.olp.service.ChildSafetyService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SlateReadingControllerTest {

    private ChildSafetyService childSafetyService;
    private ChildProfileRepository childProfileRepository;
    private SlateReadingController controller;
    private ChildPrincipal principal;
    private ChildProfile child;

    @BeforeEach
    void setUp() {
        childSafetyService = mock(ChildSafetyService.class);
        childProfileRepository = mock(ChildProfileRepository.class);
        controller = new SlateReadingController(new AiGuardrailService(), childSafetyService, childProfileRepository);
        principal = new ChildPrincipal(100, 7, "6-7");
        User parent = new User("Pat", "pat@family.test", "hash", "parent", "active");
        parent.setId(7);
        child = new ChildProfile(parent, "Mia", AgeBand.AGE_6_7);
        child.setId(100);
        when(childProfileRepository.findByIdAndParentId(100, 7)).thenReturn(Optional.of(child));
    }

    @Test
    void exactReadAloudMatchesAndRequiresChildPrincipal() {
        ReadingCheckResponse ok = controller.checkReadAloud(principal, new ReadingCheckRequest("cape", "cape"));
        assertTrue(ok.correct());
        assertFalse(ok.guardrailBlocked());
        assertThrows(AccessDeniedException.class,
                () -> controller.checkReadAloud(null, new ReadingCheckRequest("cape", "cape")));
    }

    @Test
    void diagnosesSilentEAndDigraphMissesWithoutSpoilers() {
        ReadingCheckResponse silentE = controller.checkReadAloud(principal, new ReadingCheckRequest("cake", "cak"));
        assertFalse(silentE.correct());
        assertEquals("SILENT_E_OMISSION", silentE.misconceptionTag());
        assertFalse(silentE.phonemeTip().isBlank());

        ReadingCheckResponse digraph = controller.checkReadAloud(principal, new ReadingCheckRequest("ship", "sip"));
        assertFalse(digraph.correct());
        assertEquals("DIGRAPH_CONFUSION_SH", digraph.misconceptionTag());
    }

    @Test
    void logsDistressAndPiiUnderVoiceInputSource() {
        ReadingCheckResponse distress = controller.checkReadAloud(
                principal, new ReadingCheckRequest("cake", "Someone at home is hurting me"));
        assertTrue(distress.guardrailBlocked());
        assertTrue(distress.sessionPaused());
        verify(childSafetyService).record(child, null, ChildSafetyEvent.CATEGORY_CHILD_DISTRESS,
                ChildSafetyService.SOURCE_VOICE_INPUT);

        controller.checkReadAloud(principal, new ReadingCheckRequest("cake", "my email is kid@example.com"));
        verify(childSafetyService).record(child, null, ChildSafetyEvent.CATEGORY_PERSONAL_INFO,
                ChildSafetyService.SOURCE_VOICE_INPUT);
    }
}
