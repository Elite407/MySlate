package com.olp.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/**
 * A child-safety signal raised during tutoring (e.g. distress language), surfaced to the parent.
 * Deliberately stores only the category and source: the child's raw words are never persisted.
 */
@Entity
@Table(name = "child_safety_events")
public class ChildSafetyEvent {

    public static final String CATEGORY_CHILD_DISTRESS = "CHILD_DISTRESS";
    public static final String CATEGORY_UNSAFE_CONTENT = "UNSAFE_CONTENT";
    public static final String CATEGORY_PERSONAL_INFO = "PERSONAL_INFO";
    public static final String CATEGORY_PROMPT_INJECTION = "PROMPT_INJECTION";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "child_profile_id", nullable = false)
    private ChildProfile childProfile;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "session_id")
    private AdaptiveQuizSession session;

    @Column(nullable = false, length = 30)
    private String category;

    @Column(nullable = false, length = 30)
    private String source = "TUTOR_INPUT";

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "acknowledged_at")
    private LocalDateTime acknowledgedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "acknowledged_by")
    private User acknowledgedBy;

    public ChildSafetyEvent() {}

    public ChildSafetyEvent(ChildProfile childProfile, AdaptiveQuizSession session, String category, String source) {
        this.childProfile = childProfile;
        this.session = session;
        this.category = category;
        this.source = source;
    }

    @PrePersist
    protected void onCreate() {
        if (createdAt == null) createdAt = LocalDateTime.now();
        if (source == null) source = "TUTOR_INPUT";
    }

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }
    public ChildProfile getChildProfile() { return childProfile; }
    public void setChildProfile(ChildProfile childProfile) { this.childProfile = childProfile; }
    public AdaptiveQuizSession getSession() { return session; }
    public void setSession(AdaptiveQuizSession session) { this.session = session; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getAcknowledgedAt() { return acknowledgedAt; }
    public void setAcknowledgedAt(LocalDateTime acknowledgedAt) { this.acknowledgedAt = acknowledgedAt; }
    public User getAcknowledgedBy() { return acknowledgedBy; }
    public void setAcknowledgedBy(User acknowledgedBy) { this.acknowledgedBy = acknowledgedBy; }
}
