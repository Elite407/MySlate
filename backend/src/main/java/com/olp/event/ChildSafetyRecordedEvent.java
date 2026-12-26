package com.olp.event;

/** A safety signal was saved for a child. Carries ids and the category only, never what the child wrote. */
public record ChildSafetyRecordedEvent(Integer eventId, Integer childProfileId, String category) {}
