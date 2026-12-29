package com.olp.service;

import com.olp.dto.FamilySubscriptionResponse;
import com.olp.entity.FamilyPayment;
import com.olp.entity.FamilySubscription;
import com.olp.entity.User;
import com.olp.repository.FamilyPaymentRepository;
import com.olp.repository.FamilySubscriptionRepository;
import com.olp.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** The simulated family plan, from first payment to the end, against in-memory stand-ins for the two tables. */
class FamilyPlanServiceTest {

    private final FamilySubscriptionRepository subscriptions = mock(FamilySubscriptionRepository.class);
    private final FamilyPaymentRepository payments = mock(FamilyPaymentRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final List<FamilyPayment> receipts = new ArrayList<>();
    private final User parent = new User("Pat", "pat@family.test", "hash", "parent", "active");
    private FamilySubscription row;
    private FamilyPlanService plans;

    @BeforeEach
    void setUp() {
        parent.setId(7);
        when(users.lockForPhoneVerification(7)).thenReturn(Optional.of(parent));
        when(subscriptions.findLiveByParentId(7)).thenAnswer(i -> Optional.ofNullable(row).filter(FamilySubscription::isLive));
        when(subscriptions.save(any())).thenAnswer(i -> row = i.getArgument(0));
        when(payments.save(any())).thenAnswer(i -> { receipts.add(0, i.getArgument(0)); return i.getArgument(0); });
        when(payments.findRecentByParentId(7)).thenAnswer(i -> List.copyOf(receipts));
        when(subscriptions.findParentIdsDue(any())).thenAnswer(i -> row != null && row.isLive()
                && !row.getCurrentPeriodEnd().isAfter(i.getArgument(0)) ? List.of(7) : List.of());
        plans = new FamilyPlanService(subscriptions, payments, users, true);
    }

    @Test
    void everyoneStartsOnTheFreePilot() {
        FamilySubscriptionResponse view = plans.view(parent);
        assertFalse(view.hasSubscription());
        assertEquals("PILOT", view.status());
        assertEquals(4, view.maxChildren());
        assertEquals(FamilyPlanService.PRICE, view.planPrice());
        assertTrue(view.checkoutEnabled());
        assertTrue(view.payments().isEmpty());
    }

    @Test
    void payingStartsOneMonthAndCannotHappenTwice() {
        FamilySubscriptionResponse view = plans.pay(parent, "TEST_UPI");
        assertEquals("ACTIVE", view.status());
        assertEquals("SIMULATED", view.provider());
        assertEquals("TEST_UPI", view.paymentMethod());
        assertEquals(view.currentPeriodStart().plusMonths(1), view.currentPeriodEnd());
        assertEquals("SUCCEEDED", view.payments().get(0).status());
        assertTrue(view.payments().get(0).reference().startsWith("SIM-"));

        assertThrows(ResponseStatusException.class, () -> plans.pay(parent, "TEST_CARD"));
        assertEquals(1, receipts.size());
    }

    @Test
    void aDeclinedPaymentLeavesAReceiptButNoPlan() {
        FamilySubscriptionResponse view = plans.pay(parent, "TEST_CARD_DECLINED");
        assertFalse(view.hasSubscription());
        assertEquals("FAILED", view.payments().get(0).status());
        assertNull(row);
        assertTrue(plans.pay(parent, "TEST_CARD").hasSubscription(), "they can try again another way");
    }

    @Test
    void onlyNamedTestMethodsAreAccepted() {
        for (String typed : new String[]{"4111111111111111", "pat@upi", "", null}) {
            assertThrows(IllegalArgumentException.class, () -> plans.pay(parent, typed));
        }
        assertTrue(receipts.isEmpty());
    }

    @Test
    void cancellingKeepsThePaidMonthAndCanBeUndone() {
        LocalDateTime end = plans.pay(parent, "TEST_CARD").currentPeriodEnd();
        FamilySubscriptionResponse cancelled = plans.cancel(parent);
        assertTrue(cancelled.hasSubscription());
        assertTrue(cancelled.cancelAtPeriodEnd());
        assertEquals(end, cancelled.currentPeriodEnd());

        assertFalse(plans.keep(parent).cancelAtPeriodEnd());
        assertNull(row.getCancelledAt());

        plans.cancel(parent);
        assertFalse(plans.skipAhead(parent).hasSubscription());
        assertEquals(FamilySubscription.STATUS_CANCELLED, row.getStatus());
        assertEquals(1, receipts.size(), "a cancelled plan is never charged again");
        assertThrows(ResponseStatusException.class, () -> plans.cancel(parent));
    }

    @Test
    void renewalsFollowOnFromTheLastMonth() {
        LocalDateTime firstEnd = plans.pay(parent, "TEST_UPI").currentPeriodEnd();
        FamilySubscriptionResponse renewed = plans.skipAhead(parent);
        assertEquals("ACTIVE", renewed.status());
        assertEquals(firstEnd, renewed.currentPeriodStart());
        assertEquals(firstEnd.plusMonths(1), renewed.currentPeriodEnd());
        assertEquals(2, renewed.payments().size());
    }

    @Test
    void timePassingRenewsEveryMissedMonthButLookingNeverDoes() {
        plans.pay(parent, "TEST_UPI");
        row.setCurrentPeriodStart(LocalDateTime.now().minusMonths(3).minusDays(1));
        row.setCurrentPeriodEnd(LocalDateTime.now().minusMonths(2).minusDays(1));
        plans.view(parent);
        assertEquals(1, receipts.size(), "looking charges nothing");
        plans.settleDuePlans();
        FamilySubscriptionResponse view = plans.view(parent);
        assertTrue(view.currentPeriodEnd().isAfter(LocalDateTime.now()));
        assertEquals(4, receipts.size());
        plans.settleDuePlans();
        assertEquals(4, receipts.size(), "nothing is charged twice");
    }

    @Test
    void aFailedRenewalCanBePaidAnotherWay() {
        plans.pay(parent, "TEST_CARD_FAILS_LATER");
        FamilySubscriptionResponse late = plans.skipAhead(parent);
        assertEquals("PAST_DUE", late.status());
        assertEquals("FAILED", late.payments().get(0).status());

        assertEquals("PAST_DUE", plans.pay(parent, "TEST_CARD_DECLINED").status());
        assertEquals("ACTIVE", plans.pay(parent, "TEST_UPI").status());
    }

    @Test
    void anUnpaidPlanEndsAfterTheGracePeriodOrWhenCancelled() {
        plans.pay(parent, "TEST_CARD_FAILS_LATER");
        plans.skipAhead(parent);
        assertFalse(plans.skipAhead(parent).hasSubscription());
        assertEquals(FamilySubscription.STATUS_EXPIRED, row.getStatus());

        plans.pay(parent, "TEST_CARD_FAILS_LATER");
        plans.skipAhead(parent);
        assertFalse(plans.cancel(parent).hasSubscription());
        assertEquals(FamilySubscription.STATUS_CANCELLED, row.getStatus());
    }

    @Test
    void switchingTheCheckoutOffStopsPaymentsAndRenewals() {
        plans.pay(parent, "TEST_UPI");
        FamilyPlanService off = new FamilyPlanService(subscriptions, payments, users, false);
        assertFalse(off.view(parent).checkoutEnabled());
        assertThrows(ResponseStatusException.class, () -> off.skipAhead(parent));
        row.setCurrentPeriodStart(LocalDateTime.now().minusMonths(2));
        row.setCurrentPeriodEnd(LocalDateTime.now().minusMonths(1));
        off.settleDuePlans();
        assertFalse(off.view(parent).hasSubscription());
        assertThrows(ResponseStatusException.class, () -> off.pay(parent, "TEST_UPI"));
        assertEquals(1, receipts.size());
    }

    @Test
    void aShortMonthDoesNotMoveLaterRenewals() {
        plans.pay(parent, "TEST_UPI");
        row.setBillingDay(31);
        row.setCurrentPeriodStart(LocalDateTime.of(2029, 1, 31, 9, 0));
        row.setCurrentPeriodEnd(LocalDateTime.of(2029, 2, 28, 9, 0));
        assertEquals(LocalDateTime.of(2029, 3, 31, 9, 0), plans.skipAhead(parent).currentPeriodEnd());
        assertEquals(LocalDateTime.of(2029, 4, 30, 9, 0), plans.skipAhead(parent).currentPeriodEnd());
        assertEquals(LocalDateTime.of(2029, 5, 31, 9, 0), plans.skipAhead(parent).currentPeriodEnd());
        assertEquals(LocalDateTime.of(2029, 5, 31, 9, 0), receipts.get(0).getPeriodEnd(), "the receipt says the same");
    }
}
