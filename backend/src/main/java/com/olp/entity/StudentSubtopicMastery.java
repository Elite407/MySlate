package com.olp.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(
    name = "student_subtopic_mastery",
    uniqueConstraints = {
        @UniqueConstraint(name = "uq_mastery_student_subtopic", columnNames = {"student_id", "subtopic_id"}),
        @UniqueConstraint(name = "uq_mastery_child_subtopic", columnNames = {"child_profile_id", "subtopic_id"})
    }
)
public class StudentSubtopicMastery {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    /** Legacy LMS learner. Exactly one of {@code student} / {@code childProfile} is set (V19 CHECK). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "student_id")
    private User student;

    /** Option B child learner. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "child_profile_id")
    private ChildProfile childProfile;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "subtopic_id", nullable = false)
    private Subtopic subtopic;

    @Column(nullable = false, precision = 6, scale = 3)
    private BigDecimal theta = BigDecimal.ZERO;

    @Column(nullable = false)
    private Integer attempts = 0;

    @Column(name = "correct_count", nullable = false)
    private Integer correctCount = 0;

    @Column(name = "half_life_days", nullable = false, precision = 7, scale = 3)
    private BigDecimal halfLifeDays = BigDecimal.ONE;

    @Column(name = "last_seen_at")
    private LocalDateTime lastSeenAt;

    @Column(name = "last_correct_at")
    private LocalDateTime lastCorrectAt;

    /** Per-skill streaks: isolation triggers and exits are judged per skill, not per session (V19). */
    @Column(name = "consecutive_misses", nullable = false)
    private Integer consecutiveMisses = 0;

    @Column(name = "consecutive_correct", nullable = false)
    private Integer consecutiveCorrect = 0;

    /** A repeated misconception on the same skill is stronger evidence than two unrelated misses. */
    @Column(name = "last_misconception_tag", length = 80)
    private String lastMisconceptionTag;

    @Column(name = "last_response_seconds")
    private Integer lastResponseSeconds;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    public StudentSubtopicMastery() {}

    public StudentSubtopicMastery(User student, Subtopic subtopic) {
        this.student = student;
        this.subtopic = subtopic;
    }

    public static StudentSubtopicMastery forChild(ChildProfile child, Subtopic subtopic) {
        StudentSubtopicMastery m = new StudentSubtopicMastery();
        m.childProfile = child;
        m.subtopic = subtopic;
        return m;
    }

    @PrePersist
    @PreUpdate
    protected void onSave() {
        this.updatedAt = LocalDateTime.now();
        if (this.theta == null) this.theta = BigDecimal.ZERO;
        if (this.attempts == null) this.attempts = 0;
        if (this.correctCount == null) this.correctCount = 0;
        if (this.halfLifeDays == null) this.halfLifeDays = BigDecimal.ONE;
        if (this.consecutiveMisses == null) this.consecutiveMisses = 0;
        if (this.consecutiveCorrect == null) this.consecutiveCorrect = 0;
    }

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }
    public User getStudent() { return student; }
    public void setStudent(User student) { this.student = student; }
    public Subtopic getSubtopic() { return subtopic; }
    public void setSubtopic(Subtopic subtopic) { this.subtopic = subtopic; }
    public BigDecimal getTheta() { return theta; }
    public void setTheta(BigDecimal theta) { this.theta = theta; }
    public Integer getAttempts() { return attempts; }
    public void setAttempts(Integer attempts) { this.attempts = attempts; }
    public Integer getCorrectCount() { return correctCount; }
    public void setCorrectCount(Integer correctCount) { this.correctCount = correctCount; }
    public BigDecimal getHalfLifeDays() { return halfLifeDays; }
    public void setHalfLifeDays(BigDecimal halfLifeDays) { this.halfLifeDays = halfLifeDays; }
    public LocalDateTime getLastSeenAt() { return lastSeenAt; }
    public void setLastSeenAt(LocalDateTime lastSeenAt) { this.lastSeenAt = lastSeenAt; }
    public LocalDateTime getLastCorrectAt() { return lastCorrectAt; }
    public void setLastCorrectAt(LocalDateTime lastCorrectAt) { this.lastCorrectAt = lastCorrectAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
    public ChildProfile getChildProfile() { return childProfile; }
    public void setChildProfile(ChildProfile childProfile) { this.childProfile = childProfile; }
    public Integer getConsecutiveMisses() { return consecutiveMisses; }
    public void setConsecutiveMisses(Integer consecutiveMisses) { this.consecutiveMisses = consecutiveMisses; }
    public Integer getConsecutiveCorrect() { return consecutiveCorrect; }
    public void setConsecutiveCorrect(Integer consecutiveCorrect) { this.consecutiveCorrect = consecutiveCorrect; }
    public String getLastMisconceptionTag() { return lastMisconceptionTag; }
    public void setLastMisconceptionTag(String lastMisconceptionTag) { this.lastMisconceptionTag = lastMisconceptionTag; }
    public Integer getLastResponseSeconds() { return lastResponseSeconds; }
    public void setLastResponseSeconds(Integer lastResponseSeconds) { this.lastResponseSeconds = lastResponseSeconds; }
}