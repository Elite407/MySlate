package com.olp.service;

import com.olp.dto.FamilySubscriptionResponse;
import com.olp.dto.FamilySubscriptionResponse.Receipt;
import com.olp.entity.FamilyPayment;
import com.olp.entity.FamilySubscription;
import com.olp.entity.User;
import com.olp.exception.ResourceNotFoundException;
import com.olp.repository.FamilyPaymentRepository;
import com.olp.repository.FamilySubscriptionRepository;
import com.olp.repository.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * The family plan, with a simulated checkout: subscribe, renew, fail, cancel and keep, without any money moving.
 *
 * <p>Parents pick a named test method. There is deliberately nowhere to enter a real card or UPI ID. Paying
 * unlocks nothing, because the pilot is free for everyone. Renewals are settled every hour, and before any change.</p>
 */
@Service
public class FamilyPlanService {

    static final BigDecimal PRICE = new BigDecimal("799.00");
    static final int GRACE_DAYS = 7;

    enum TestMethod {
        TEST_UPI, TEST_CARD, TEST_CARD_DECLINED, TEST_CARD_FAILS_LATER;

        boolean approves(boolean renewal) {
            return this != TEST_CARD_DECLINED && !(renewal && this == TEST_CARD_FAILS_LATER);
        }

        static TestMethod of(String name) {
            for (TestMethod method : values()) {
                if (method.name().equals(name)) return method;
            }
            throw new IllegalArgumentException("Please choose one of the test ways to pay.");
        }
    }

    private final FamilySubscriptionRepository subscriptions;
    private final FamilyPaymentRepository payments;
    private final UserRepository users;
    private final boolean checkoutEnabled;

    public FamilyPlanService(FamilySubscriptionRepository subscriptions, FamilyPaymentRepository payments, UserRepository users,
                             @Value("${app.family-plan.simulated-checkout:${SIMULATED_PAYMENTS_ENABLED:true}}") boolean checkoutEnabled) {
        this.subscriptions = subscriptions;
        this.payments = payments;
        this.users = users;
        this.checkoutEnabled = checkoutEnabled;
    }

    /** Only looks: opening the page must never renew or charge anything. */
    @Transactional(readOnly = true)
    public FamilySubscriptionResponse view(User parent) {
        return respond(parent, subscriptions.findLiveByParentId(parent.getId()).orElse(null));
    }

    /** Runs soon after each start as well, because a free server may have slept through the hour a plan ended. */
    @Scheduled(initialDelay = 15_000, fixedDelay = 3_600_000)
    @Transactional
    public void settleDuePlans() {
        LocalDateTime now = LocalDateTime.now();
        for (Integer parentId : subscriptions.findParentIdsDue(now)) {
            users.lockForPhoneVerification(parentId);
            subscriptions.findLiveByParentId(parentId).ifPresent(plan -> settle(plan, now));
        }
    }

    /** A declined payment is a normal result, not an error: the plan is unchanged and the attempt is on the receipts. */
    @Transactional
    public FamilySubscriptionResponse pay(User parent, String methodName) {
        requireCheckout();
        TestMethod method = TestMethod.of(methodName);
        User owner = lock(parent);
        FamilySubscription plan = current(parent);
        if (plan != null && !FamilySubscription.STATUS_PAST_DUE.equals(plan.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "You already have the family plan.");
        }
        LocalDateTime now = LocalDateTime.now();
        if (method.approves(false)) {
            if (plan == null) {
                plan = new FamilySubscription();
                plan.setParent(owner);
                plan.setPriceAmount(PRICE);
                plan.setProviderSubscriptionId(reference());
            }
            plan.setStatus(FamilySubscription.STATUS_ACTIVE);
            plan.setPaymentMethod(method.name());
            plan.setBillingDay(now.getDayOfMonth());
            plan.setCurrentPeriodStart(now);
            plan.setCurrentPeriodEnd(plan.endOfMonthFrom(now));
            plan = subscriptions.save(plan);
        }
        record(owner, plan, method, method.approves(false), now);
        return respond(parent, plan);
    }

    /** Cancelling keeps the paid month. A plan whose payment failed has nothing left to keep, so it ends at once. */
    @Transactional
    public FamilySubscriptionResponse cancel(User parent) {
        lock(parent);
        FamilySubscription plan = requirePlan(parent);
        if (FamilySubscription.STATUS_PAST_DUE.equals(plan.getStatus())) {
            plan.setStatus(FamilySubscription.STATUS_CANCELLED);
        }
        plan.setCancelAtPeriodEnd(true);
        plan.setCancelledAt(LocalDateTime.now());
        return respond(parent, plan);
    }

    @Transactional
    public FamilySubscriptionResponse keep(User parent) {
        lock(parent);
        FamilySubscription plan = requirePlan(parent);
        plan.setCancelAtPeriodEnd(false);
        plan.setCancelledAt(null);
        return respond(parent, plan);
    }

    /** Test control: acts as if the current month, or the grace period after a failed payment, had just ended. */
    @Transactional
    public FamilySubscriptionResponse skipAhead(User parent) {
        requireCheckout();
        lock(parent);
        FamilySubscription plan = requirePlan(parent);
        boolean pastDue = FamilySubscription.STATUS_PAST_DUE.equals(plan.getStatus());
        settle(plan, pastDue ? plan.getCurrentPeriodEnd().plusDays(GRACE_DAYS) : plan.getCurrentPeriodEnd());
        return respond(parent, plan);
    }

    /** One change at a time per family, so a double tap or two open tabs can never pay twice. */
    private User lock(User parent) {
        return users.lockForPhoneVerification(parent.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Parent account not found"));
    }

    private FamilySubscription current(User parent) {
        return subscriptions.findLiveByParentId(parent.getId())
                .map(plan -> settle(plan, LocalDateTime.now()))
                .filter(FamilySubscription::isLive)
                .orElse(null);
    }

    private FamilySubscription requirePlan(User parent) {
        FamilySubscription plan = current(parent);
        if (plan == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "You don’t have a family plan at the moment.");
        }
        return plan;
    }

    /** Applies everything that has fallen due by {@code now}: renewals, a cancellation, or giving up after the grace period. */
    private FamilySubscription settle(FamilySubscription plan, LocalDateTime now) {
        while (plan.isLive() && !plan.getCurrentPeriodEnd().isAfter(now)) {
            LocalDateTime due = plan.getCurrentPeriodEnd();
            if (Boolean.TRUE.equals(plan.getCancelAtPeriodEnd())) {
                plan.setStatus(FamilySubscription.STATUS_CANCELLED);
            } else if (FamilySubscription.STATUS_PAST_DUE.equals(plan.getStatus())) {
                if (now.isBefore(due.plusDays(GRACE_DAYS))) break;
                plan.setStatus(FamilySubscription.STATUS_EXPIRED);
            } else if (!checkoutEnabled || plan.getPaymentMethod() == null) {
                plan.setStatus(FamilySubscription.STATUS_EXPIRED);
            } else {
                TestMethod method = TestMethod.of(plan.getPaymentMethod());
                boolean paid = method.approves(true);
                record(plan.getParent(), plan, method, paid, due);
                if (paid) {
                    plan.setCurrentPeriodStart(due);
                    plan.setCurrentPeriodEnd(plan.endOfMonthFrom(due));
                } else {
                    plan.setStatus(FamilySubscription.STATUS_PAST_DUE);
                }
            }
        }
        return plan;
    }

    private void record(User parent, FamilySubscription plan, TestMethod method, boolean succeeded, LocalDateTime from) {
        payments.save(new FamilyPayment(parent, plan, reference(), method.name(), succeeded,
                plan == null ? PRICE : plan.getPriceAmount(), "INR", from,
                plan == null ? from.plusMonths(1) : plan.endOfMonthFrom(from)));
    }

    private static String reference() {
        return "SIM-" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(java.util.Locale.ROOT);
    }

    private void requireCheckout() {
        if (!checkoutEnabled) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The family plan isn’t on sale yet. MySlate is free during the pilot.");
        }
    }

    private FamilySubscriptionResponse respond(User parent, FamilySubscription plan) {
        List<Receipt> receipts = payments.findRecentByParentId(parent.getId()).stream()
                .map(p -> new Receipt(p.getReference(), p.getMethod(), p.getStatus(), p.getAmount(), p.getCurrency(),
                        p.getPeriodStart(), p.getPeriodEnd(), p.getCreatedAt()))
                .toList();
        if (plan == null || !plan.isLive()) {
            return new FamilySubscriptionResponse(false, "FAMILY_FREE_PILOT", "PILOT", BigDecimal.ZERO, "INR",
                    ChildProfileService.MAX_ACTIVE_CHILDREN, null, null, false, "NONE", null, PRICE, checkoutEnabled, receipts);
        }
        return new FamilySubscriptionResponse(true, plan.getPlanCode(), plan.getStatus(), plan.getPriceAmount(), plan.getCurrency(),
                ChildProfileService.MAX_ACTIVE_CHILDREN, plan.getCurrentPeriodStart(), plan.getCurrentPeriodEnd(),
                Boolean.TRUE.equals(plan.getCancelAtPeriodEnd()), plan.getProvider(), plan.getPaymentMethod(), PRICE,
                checkoutEnabled, receipts);
    }
}
