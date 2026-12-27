package com.olp.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/**
 * A child learner owned by a {@code parent} user. Zero PII by construction: a nickname (letters only,
 * enforced by {@code chk_child_profiles_nickname}), an age band, an avatar and an optional hashed PIN.
 * No email, password, phone number or birthdate is ever stored for a child, and a child is never a
 * {@link User}.
 */
@Entity
@Table(name = "child_profiles")
public class ChildProfile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "parent_id", nullable = false)
    private User parent;

    @Column(nullable = false, length = 24)
    private String nickname;

    @Column(name = "age_band", nullable = false, length = 3)
    private String ageBand;

    @Column(name = "avatar_key", nullable = false, length = 32)
    private String avatarKey = "owl";

    /** BCrypt hash of a 4-digit PIN that stops siblings switching profiles; null means no PIN. */
    @Column(name = "quick_pin_hash", length = 100)
    private String quickPinHash;

    @Column(name = "pin_failed_attempts", nullable = false)
    private Integer pinFailedAttempts = 0;

    @Column(name = "pin_locked_until")
    private LocalDateTime pinLockedUntil;

    @Column(name = "daily_goal_minutes", nullable = false)
    private Integer dailyGoalMinutes = 10;

    /** Home language for hints, shown under the English one: en (none), hi or gu. */
    @Column(name = "hint_language", nullable = false, length = 2)
    private String hintLanguage = "en";

    @Column(name = "is_active", nullable = false)
    private Boolean active = Boolean.TRUE;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    public ChildProfile() {}

    public ChildProfile(User parent, String nickname, AgeBand ageBand) {
        this.parent = parent;
        this.nickname = nickname;
        this.ageBand = ageBand.code();
    }

    @PrePersist
    protected void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        if (createdAt == null) createdAt = now;
        updatedAt = now;
        if (avatarKey == null) avatarKey = "owl";
        if (pinFailedAttempts == null) pinFailedAttempts = 0;
        if (dailyGoalMinutes == null) dailyGoalMinutes = 10;
        if (hintLanguage == null) hintLanguage = "en";
        if (active == null) active = Boolean.TRUE;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    public AgeBand getAgeBandEnum() {
        return AgeBand.fromCode(ageBand);
    }

    public boolean hasPin() {
        return quickPinHash != null && !quickPinHash.isBlank();
    }

    public boolean isPinLocked(LocalDateTime now) {
        return pinLockedUntil != null && pinLockedUntil.isAfter(now);
    }

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }
    public User getParent() { return parent; }
    public void setParent(User parent) { this.parent = parent; }
    public String getNickname() { return nickname; }
    public void setNickname(String nickname) { this.nickname = nickname; }
    public String getAgeBand() { return ageBand; }
    public void setAgeBand(String ageBand) { this.ageBand = ageBand; }
    public String getAvatarKey() { return avatarKey; }
    public void setAvatarKey(String avatarKey) { this.avatarKey = avatarKey; }
    public String getQuickPinHash() { return quickPinHash; }
    public void setQuickPinHash(String quickPinHash) { this.quickPinHash = quickPinHash; }
    public Integer getPinFailedAttempts() { return pinFailedAttempts; }
    public void setPinFailedAttempts(Integer pinFailedAttempts) { this.pinFailedAttempts = pinFailedAttempts; }
    public LocalDateTime getPinLockedUntil() { return pinLockedUntil; }
    public void setPinLockedUntil(LocalDateTime pinLockedUntil) { this.pinLockedUntil = pinLockedUntil; }
    public Integer getDailyGoalMinutes() { return dailyGoalMinutes; }
    public void setDailyGoalMinutes(Integer dailyGoalMinutes) { this.dailyGoalMinutes = dailyGoalMinutes; }
    public String getHintLanguage() { return hintLanguage; }
    public void setHintLanguage(String hintLanguage) { this.hintLanguage = hintLanguage; }
    public Boolean getActive() { return active; }
    public void setActive(Boolean active) { this.active = active; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
}
