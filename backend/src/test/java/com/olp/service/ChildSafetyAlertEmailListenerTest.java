package com.olp.service;

import com.olp.entity.ChildSafetyEvent;
import com.olp.event.ChildSafetyRecordedEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ChildSafetyAlertEmailListenerTest {

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final EmailService email = mock(EmailService.class);
    private final ChildSafetyAlertEmailListener listener =
            new ChildSafetyAlertEmailListener(jdbc, email, "https://myslate.example/");

    @BeforeEach
    void setUp() {
        when(email.canDeliver()).thenReturn(true);
        parentIs("parent@example.com");
        delivers(true);
    }

    @Test
    void distressIsEmailedToTheParentOnce() {
        listener.onSafetyEvent(new ChildSafetyRecordedEvent(7, ChildSafetyEvent.CATEGORY_CHILD_DISTRESS));
        listener.onSafetyEvent(new ChildSafetyRecordedEvent(7, ChildSafetyEvent.CATEGORY_CHILD_DISTRESS));

        verify(email, times(1)).trySendParentEmail(eq("parent@example.com"), eq("Pat"),
                eq("Please check in with your child"), anyString(), any(), anyString(), eq("https://myslate.example/parent"));
    }

    @Test
    void aFailedEmailIsTriedAgainOnTheNextAlert() {
        delivers(false);
        listener.onSafetyEvent(new ChildSafetyRecordedEvent(7, ChildSafetyEvent.CATEGORY_CHILD_DISTRESS));
        listener.onSafetyEvent(new ChildSafetyRecordedEvent(7, ChildSafetyEvent.CATEGORY_CHILD_DISTRESS));

        verify(email, times(2)).trySendParentEmail(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void theDemoFamilyAndPromptTricksAreNotEmailed() {
        listener.onSafetyEvent(new ChildSafetyRecordedEvent(7, ChildSafetyEvent.CATEGORY_PROMPT_INJECTION));
        parentIs(DemoFamilyService.EMAIL);
        listener.onSafetyEvent(new ChildSafetyRecordedEvent(8, ChildSafetyEvent.CATEGORY_CHILD_DISTRESS));

        verify(email, never()).trySendParentEmail(any(), any(), any(), any(), any(), any(), any());
    }

    private void parentIs(String address) {
        when(jdbc.queryForList(anyString(), any(Object[].class))).thenReturn(List.of(Map.of("email", address, "name", "Pat")));
    }

    private void delivers(boolean sent) {
        when(email.trySendParentEmail(any(), any(), any(), any(), any(), any(), any())).thenReturn(sent);
    }
}
