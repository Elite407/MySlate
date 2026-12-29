package com.olp.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * One family plan per parent, decoupled from course pricing. At most one TRIALING/ACTIVE/PAST_DUE row
 * per parent is enforced by the partial unique index {@code uq_family_sub_one_live_per_parent}.
 */
@Entity
@Table(name = "family_subscriptions")
public class FamilySubscription {

    public static final String STATUS_TRIALING = "TRIALING";
    public static final String STATUS_ACTIVE = "ACTIVE";
    public static final String STATUS_PAST_DUE = "PAST_DUE";
    public static final String STATUS_CANCELLED = "CANCELLED";
    public static final String STATUS_EXPIRED = "EXPIRED";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "parent_id", nullable = false)
    private User parent;

    @Column(name = "plan_code", nullable = false, length = 40)
    private String planCode = "FAMILY_MONTHLY";

    @Column(nullable = false, length = 20)
    private String status = STATUS_TRIALING;

    @Column(name = "price_amount", nullable = false, precision = 10, scale = 2)
    private BigDecimal priceAmount;

    @Column(nullable = false, length = 3)
    private String currency = "INR";

    @Column(nullable = false, length = 20)
    private String provider = "SIMULATED";

    @Column(name = "provider_subscription_id", length = 100)
    private String providerSubscriptionId;

    @Column(name = "current_period_start", nullable = false)
    private LocalDateTime currentPeriodStart;

    @Column(name = "current_period_end", nullable = false)
    private LocalDateTime currentPeriodEnd;

    @Column(name = "cancel_at_period_end", nullable = false)
    private Boolean cancelAtPeriodEnd = Boolean.FALSE;

    @Column(name = "cancelled_at")
    private LocalDateTime cancelledAt;

    @Column(name = "payment_method", length = 30)
    private String paymentMethod;

    /** The day of the month it was bought on, so a short month does not move every later renewal. */
    @Column(name = "billing_day")
    private Short billingDay;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    public FamilySubscription() {}

    @PrePersist
    protected void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        if (createdAt == null) createdAt = now;
        updatedAt = now;
        if (currentPeriodStart == null) currentPeriodStart = now;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    public boolean isLive() {
        return STATUS_TRIALING.equals(status) || STATUS_ACTIVE.equals(status) || STATUS_PAST_DUE.equals(status);
    }

    public void setBillingDay(int billingDay) { this.billingDay = (short) billingDay; }

    /** When the month starting at {@code start} ends: on the billing day, or on the last day of a shorter month. */
    public LocalDateTime endOfMonthFrom(LocalDateTime start) {
        LocalDateTime end = start.plusMonths(1);
        int day = billingDay != null ? billingDay : start.getDayOfMonth();
        return end.withDayOfMonth(Math.min(day, end.toLocalDate().lengthOfMonth()));
    }

    public Integer getId() { return id; }
    public void setId(Integer id) { this.id = id; }
    public User getParent() { return parent; }
    public void setParent(User parent) { this.parent = parent; }
    public String getPlanCode() { return planCode; }
    public void setPlanCode(String planCode) { this.planCode = planCode; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public BigDecimal getPriceAmount() { return priceAmount; }
    public void setPriceAmount(BigDecimal priceAmount) { this.priceAmount = priceAmount; }
    public String getCurrency() { return currency; }
    public void setCurrency(String currency) { this.currency = currency; }
    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }
    public String getProviderSubscriptionId() { return providerSubscriptionId; }
    public void setProviderSubscriptionId(String providerSubscriptionId) { this.providerSubscriptionId = providerSubscriptionId; }
    public LocalDateTime getCurrentPeriodStart() { return currentPeriodStart; }
    public void setCurrentPeriodStart(LocalDateTime currentPeriodStart) { this.currentPeriodStart = currentPeriodStart; }
    public LocalDateTime getCurrentPeriodEnd() { return currentPeriodEnd; }
    public void setCurrentPeriodEnd(LocalDateTime currentPeriodEnd) { this.currentPeriodEnd = currentPeriodEnd; }
    public Boolean getCancelAtPeriodEnd() { return cancelAtPeriodEnd; }
    public void setCancelAtPeriodEnd(Boolean cancelAtPeriodEnd) { this.cancelAtPeriodEnd = cancelAtPeriodEnd; }
    public LocalDateTime getCancelledAt() { return cancelledAt; }
    public void setCancelledAt(LocalDateTime cancelledAt) { this.cancelledAt = cancelledAt; }
    public String getPaymentMethod() { return paymentMethod; }
    public void setPaymentMethod(String paymentMethod) { this.paymentMethod = paymentMethod; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
}
