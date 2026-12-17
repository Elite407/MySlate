package com.olp.dto;

/** Unlocks a child's learning session; {@code pin} is required only if the profile has one. */
public record ChildSessionRequest(String pin) {}
