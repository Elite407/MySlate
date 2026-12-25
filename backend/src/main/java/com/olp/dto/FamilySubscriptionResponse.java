package com.olp.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * A parent's family plan and receipts. {@code planPrice} is what the plan costs, whether or not they have it;
 * {@code checkoutEnabled} says whether the simulated checkout is switched on.
 */
public record FamilySubscriptionResponse(
        boolean hasSubscription,
        String planCode,
        String status,
        BigDecimal priceAmount,
        String currency,
        int maxChildren,
        LocalDateTime currentPeriodStart,
        LocalDateTime currentPeriodEnd,
        boolean cancelAtPeriodEnd,
        String provider,
        String paymentMethod,
        BigDecimal planPrice,
        boolean checkoutEnabled,
        List<Receipt> payments) {

    public record Receipt(String reference, String method, String status, BigDecimal amount, String currency,
                          LocalDateTime periodStart, LocalDateTime periodEnd, LocalDateTime paidAt) {}
}
