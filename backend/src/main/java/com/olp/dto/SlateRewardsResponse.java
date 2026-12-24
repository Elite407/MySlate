package com.olp.dto;

/** A child's practice days, counted from saved practice so they match on every device. */
public record SlateRewardsResponse(int streakDays, int practiceDays) {}
