package com.olp.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/** One attempted payment for the family plan, kept as the parent's receipt. Never edited afterwards. */
@Entity
@Table(name = "family_payments")
public class FamilyPayment {

    public static final String STATUS_SUCCEEDED = "SUCCEEDED";
    public static final String STATUS_FAILED = "FAILED";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "parent_id", nullable = false)
    private User parent;

    /** Empty when the very first payment was declined, because no plan was started. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "subscription_id")
    private FamilySubscription subscription;

    @Column(nullable = false, length = 40, unique = true)
    private String reference;

    @Column(nullable = false, length = 20)
    private String provider = "SIMULATED";

    @Column(nullable = false, length = 30)
    private String method;

    @Column(nullable = false, length = 20)
    private String status;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, length = 3)
    private String currency = "INR";

    @Column(name = "period_start", nullable = false)
    private LocalDateTime periodStart;

    @Column(name = "period_end", nullable = false)
    private LocalDateTime periodEnd;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    protected FamilyPayment() {}

    public FamilyPayment(User parent, FamilySubscription subscription, String reference, String method, boolean succeeded,
                         BigDecimal amount, String currency, LocalDateTime periodStart, LocalDateTime periodEnd) {
        this.parent = parent;
        this.subscription = subscription;
        this.reference = reference;
        this.method = method;
        this.status = succeeded ? STATUS_SUCCEEDED : STATUS_FAILED;
        this.amount = amount;
        this.currency = currency;
        this.periodStart = periodStart;
        this.periodEnd = periodEnd;
    }

    public Integer getId() { return id; }
    public FamilySubscription getSubscription() { return subscription; }
    public String getReference() { return reference; }
    public String getMethod() { return method; }
    public String getStatus() { return status; }
    public BigDecimal getAmount() { return amount; }
    public String getCurrency() { return currency; }
    public LocalDateTime getPeriodStart() { return periodStart; }
    public LocalDateTime getPeriodEnd() { return periodEnd; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
