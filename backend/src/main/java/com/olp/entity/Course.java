package com.olp.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "courses")
public class Course {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "instructor_id", nullable = false)
    private User instructor;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(columnDefinition = "TEXT")
    private String description;

    @Column(nullable = false, length = 100)
    private String category = "General";

    @Convert(converter = CourseStatusConverter.class)
    @Column(nullable = false, length = 20)
    private CourseStatus status = CourseStatus.DRAFT;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "is_deleted", nullable = false)
    private boolean isDeleted = false;

    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;

    @PrePersist
    protected void onCreate() {
        if (this.createdAt == null) {
            this.createdAt = LocalDateTime.now();
        }
        if (this.status == null) {
            this.status = CourseStatus.DRAFT;
        }
        if (this.category == null || this.category.trim().isEmpty()) {
            this.category = "General";
        }
    }

    // Constructors

    public Course() {
    }

    public Course(User instructor, String title, String description,
            CourseStatus status) {
        this.instructor = instructor;
        this.title = title;
        this.description = description;
        this.status = status != null ? status : CourseStatus.DRAFT;
        this.category = "General";
    }

    public Course(User instructor, String title, String description,
            String status) {
        this(instructor, title, description, status != null ? CourseStatus.fromString(status) : CourseStatus.DRAFT);
    }

    public Course(User instructor, String title, String description) {
        this(instructor, title, description, CourseStatus.DRAFT);
    }

    public Course(User instructor, String title, String description,
            String category, CourseStatus status) {
        this(instructor, title, description, status);
        this.category = category != null && !category.trim().isEmpty() ? category.trim() : "General";
    }

    // Getters and Setters

    public Integer getId() {
        return id;
    }

    public void setId(Integer id) {
        this.id = id;
    }

    public User getInstructor() {
        return instructor;
    }

    public void setInstructor(User instructor) {
        this.instructor = instructor;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getCategory() {
        return category;
    }

    public void setCategory(String category) {
        this.category = category != null && !category.trim().isEmpty() ? category.trim() : "General";
    }

    public CourseStatus getStatus() {
        return status;
    }

    public void setStatus(CourseStatus status) {
        this.status = status;
    }

    public void setStatus(String status) {
        this.status = status != null ? CourseStatus.fromString(status) : null;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public boolean isDeleted() {
        return isDeleted;
    }

    public void setDeleted(boolean deleted) {
        isDeleted = deleted;
    }

    public LocalDateTime getDeletedAt() {
        return deletedAt;
    }

    public void setDeletedAt(LocalDateTime deletedAt) {
        this.deletedAt = deletedAt;
    }
}
