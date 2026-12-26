package com.olp.service;

import com.olp.dto.ChildSafetyEventResponse;
import com.olp.entity.AdaptiveQuizSession;
import com.olp.entity.ChildProfile;
import com.olp.entity.ChildSafetyEvent;
import com.olp.entity.User;
import com.olp.exception.ResourceNotFoundException;
import com.olp.repository.ChildSafetyEventRepository;
import com.olp.security.UserRoles;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Records child-safety signals raised during tutoring and surfaces them to the owning parent.
 * Only the category is stored: the child's raw words are never persisted or logged.
 */
@Service
public class ChildSafetyService {

    private static final Logger log = LoggerFactory.getLogger(ChildSafetyService.class);

    public static final String SOURCE_TUTOR_INPUT = "TUTOR_INPUT";
    public static final String SOURCE_VOICE_INPUT = "VOICE_INPUT";
    public static final String SOURCE_WRITING_INPUT = "WRITING_INPUT";

    private final ChildSafetyEventRepository eventRepository;

    private org.springframework.context.ApplicationEventPublisher events;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setEvents(org.springframework.context.ApplicationEventPublisher events) {
        this.events = events;
    }

    public ChildSafetyService(ChildSafetyEventRepository eventRepository) {
        this.eventRepository = eventRepository;
    }

    /**
     * Maps a guardrail reason code to a parent-visible safety category, or null when the input is simply
     * off-topic (redirected, but not worth alarming a parent about).
     */
    public static String categoryForGuardrailReason(String reasonCode) {
        if (reasonCode == null) return null;
        return switch (reasonCode) {
            case AiGuardrailService.REASON_CHILD_DISTRESS -> ChildSafetyEvent.CATEGORY_CHILD_DISTRESS;
            case AiGuardrailService.REASON_UNSAFE_CONTENT -> ChildSafetyEvent.CATEGORY_UNSAFE_CONTENT;
            case AiGuardrailService.REASON_PROMPT_INJECTION -> ChildSafetyEvent.CATEGORY_PROMPT_INJECTION;
            default -> null;
        };
    }

    @Transactional
    public ChildSafetyEvent record(ChildProfile child, AdaptiveQuizSession session, String category) {
        return record(child, session, category, SOURCE_TUTOR_INPUT);
    }

    @Transactional
    public ChildSafetyEvent record(ChildProfile child, AdaptiveQuizSession session, String category, String source) {
        if (child == null || category == null) {
            return null;
        }
        String safeSource = (SOURCE_VOICE_INPUT.equals(source) || SOURCE_WRITING_INPUT.equals(source))
                ? source : SOURCE_TUTOR_INPUT;
        ChildSafetyEvent saved = eventRepository.save(new ChildSafetyEvent(child, session, category, safeSource));
        // Ids, source, and category only: nothing the child typed or said reaches the logs.
        log.warn("Child safety event {} ({}) recorded for child profile {} (session {})",
                category, safeSource, child.getId(), session != null ? session.getId() : null);
        if (events != null) {
            events.publishEvent(new com.olp.event.ChildSafetyRecordedEvent(saved.getId(), child.getId(), category));
        }
        return saved;
    }

    @Transactional(readOnly = true)
    public List<ChildSafetyEventResponse> listOpenEvents(User parent) {
        requireParent(parent);
        return eventRepository.findUnacknowledgedForParent(parent.getId()).stream()
                .map(ChildSafetyService::toResponse).toList();
    }

    @Transactional
    public ChildSafetyEventResponse acknowledge(User parent, Integer eventId) {
        requireParent(parent);
        ChildSafetyEvent event = eventRepository.findByIdAndParentId(eventId, parent.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Safety event not found"));
        if (event.getAcknowledgedAt() == null) {
            event.setAcknowledgedAt(LocalDateTime.now());
            event.setAcknowledgedBy(parent);
            event = eventRepository.save(event);
        }
        return toResponse(event);
    }

    /** What a parent should know and do, in plain language. Never quotes the child. */
    public static String guidanceFor(String category) {
        return switch (category) {
            case ChildSafetyEvent.CATEGORY_CHILD_DISTRESS ->
                    "Your child wrote something that suggests they may be upset or feel unsafe. We paused their session "
                            + "and suggested they talk to a grown-up they trust. Please check in with them gently. If you "
                            + "think they are in danger, contact your local emergency services.";
            case ChildSafetyEvent.CATEGORY_PERSONAL_INFO ->
                    "Your child typed personal details such as a phone number or address. They were removed before "
                            + "saving and were not shared. You may want to talk about keeping personal information private online.";
            case ChildSafetyEvent.CATEGORY_UNSAFE_CONTENT ->
                    "Your child typed words that are not suitable for the tutor. Nothing was sent to the AI.";
            case ChildSafetyEvent.CATEGORY_PROMPT_INJECTION ->
                    "Your child typed instructions aimed at the tutor instead of an answer. Nothing was sent to the AI.";
            default -> "A safety check was triggered during your child's practice.";
        };
    }

    private static ChildSafetyEventResponse toResponse(ChildSafetyEvent e) {
        ChildProfile child = e.getChildProfile();
        return new ChildSafetyEventResponse(
                e.getId(),
                child != null ? child.getId() : null,
                child != null ? child.getNickname() : null,
                e.getCategory(),
                guidanceFor(e.getCategory()),
                e.getSession() != null ? e.getSession().getId() : null,
                e.getCreatedAt(),
                e.getAcknowledgedAt());
    }

    private static void requireParent(User user) {
        if (user == null || !UserRoles.PARENT.equals(user.getRole())) {
            throw new AccessDeniedException("Only parent accounts can view child safety events");
        }
    }
}
