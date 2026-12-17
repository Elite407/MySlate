package com.olp.dto;

import java.time.Instant;

/** A short-lived token usable only on /api/slate/**, plus the profile it belongs to. */
public record ChildSessionResponse(String token, Instant expiresAt, ChildProfileResponse child) {}
