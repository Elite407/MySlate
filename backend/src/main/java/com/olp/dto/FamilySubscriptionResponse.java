package com.olp.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Summary of a parent's family plan (zero charge logic; honest status from family_subscriptions). */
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
        String provider) {}
