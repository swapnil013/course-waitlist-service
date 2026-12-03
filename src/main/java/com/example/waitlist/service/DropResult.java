package com.example.waitlist.service;

/**
 * Outcome of a drop request. promotedLearnerId is set when the freed seat
 * went to someone on the waitlist.
 */
public record DropResult(DropStatus status, String message, String promotedLearnerId) {
}
