package com.olp.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(
    name = "adaptive_quiz_sessions",
    uniqueConstraints = @UniqueConstraint(name = "uq_adaptive_sessions_attempt", columnNames = "attempt_id")
)
public class AdaptiveQuizSession {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    /** LMS quiz attempt; null for child-owned sessions, which record answers on the served items (V19). */
    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "attempt_id")
    private QuizAttempt attempt;

    /** Legacy LMS learner. Exactly one of {@code student} / {@code childProfile} is set (V19 CHECK). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "student_id")
    private User student;

    /** Option B child learner. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "child_profile_id")
    private ChildProfile childProfile;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "course_id", nullable = false)
    private Course course;

    @Column(name = "target_length", nullable = false)
    private Integer targetLength = 10;

    @Column(name = "questions_served", nullable = false)
    private Integer questionsServed = 0;

    @Column(name = "strategy_version", nullable = false, length = 20)
    private String strategyVersion = "v1";

    @Column(nullable = false, length = 20)
    private String status = "IN_PROGRESS";

    @Column(name = "remediation_mode", nullable = false)
    private Boolean remediationMode = Boolean.FALSE;

    @Column(name = "isolated_concept", length = 120)
    private String isolatedConcept;

    @Column(name = "isolated_subtopic_id")
    private Integer isolatedSubtopicId;

    @Column(name = "consecutive_misses", nullable = false)
    private Integer consecutiveMisses = 0;

    /** Remediation ladder: 0 frontier, 1 isolate skill, 2 step down to prerequisite, 3 concrete scaffold. */
    @Column(name = "remediation_level", nullable = false)
    private Integer remediationLevel = 0;

    @Column(name = "isolation_miss_count", nullable = false)
    private Integer isolationMissCount = 0;

    /** Skill the remediation ladder climbs back to; {@code isolatedSubtopicId} is the current drill target (V21). */
    @Column(name = "ladder_root_subtopic_id")
    private Integer ladderRootSubtopicId;

    /** Optimistic lock: two concurrent "next" or "answer" calls cannot both commit (Step 3.7). */
    @Version
    @Column(name = "version", nullable = false)
    private Long version = 0L;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    public AdaptiveQuizSession() {}

    @PrePersist
    protected void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        if (this.createdAt == null) this.createdAt = now;
        this.updatedAt = now;
        if (this.targetLength == null) this.targetLength = 10;
        if (this.questionsServed == null) this.questionsServed = 0;
        if (this.strategyVersion == null) this.strategyVersion = "v1";
        if (this.status == null) this.status = "IN_PROGRESS";
        if (this.remediationMode == null) this.remediationMode = Boolean.FALSE;
        if (this.consecutiveMisses == null) this.consecutiveMisses = 0;
        if (this.remediationLevel == null) this.remediationLevel = 0;
        if (this.isolationMissCount == null) this.isolationMissCount = 0;
        if (this.version == null) this.version = 0L;
    }

    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = LocalDateTime.now();
    }

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }
    public QuizAttempt getAttempt() { return attempt; }
    public void setAttempt(QuizAttempt attempt) { this.attempt = attempt; }
    public User getStudent() { return student; }
    public void setStudent(User student) { this.student = student; }
    public Course getCourse() { return course; }
    public void setCourse(Course course) { this.course = course; }
    public Integer getTargetLength() { return targetLength; }
    public void setTargetLength(Integer targetLength) { this.targetLength = targetLength; }
    public Integer getQuestionsServed() { return questionsServed; }
    public void setQuestionsServed(Integer questionsServed) { this.questionsServed = questionsServed; }
    public String getStrategyVersion() { return strategyVersion; }
    public void setStrategyVersion(String strategyVersion) { this.strategyVersion = strategyVersion; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Boolean getRemediationMode() { return remediationMode; }
    public void setRemediationMode(Boolean remediationMode) { this.remediationMode = remediationMode; }
    public String getIsolatedConcept() { return isolatedConcept; }
    public void setIsolatedConcept(String isolatedConcept) { this.isolatedConcept = isolatedConcept; }
    public Integer getIsolatedSubtopicId() { return isolatedSubtopicId; }
    public void setIsolatedSubtopicId(Integer isolatedSubtopicId) { this.isolatedSubtopicId = isolatedSubtopicId; }
    public Integer getConsecutiveMisses() { return consecutiveMisses; }
    public void setConsecutiveMisses(Integer consecutiveMisses) { this.consecutiveMisses = consecutiveMisses; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
    public ChildProfile getChildProfile() { return childProfile; }
    public void setChildProfile(ChildProfile childProfile) { this.childProfile = childProfile; }
    public Integer getRemediationLevel() { return remediationLevel; }
    public void setRemediationLevel(Integer remediationLevel) { this.remediationLevel = remediationLevel; }
    public Integer getIsolationMissCount() { return isolationMissCount; }
    public void setIsolationMissCount(Integer isolationMissCount) { this.isolationMissCount = isolationMissCount; }
    public Integer getLadderRootSubtopicId() { return ladderRootSubtopicId; }
    public void setLadderRootSubtopicId(Integer ladderRootSubtopicId) { this.ladderRootSubtopicId = ladderRootSubtopicId; }
    public Long getVersion() { return version; }
    public void setVersion(Long version) { this.version = version; }
}