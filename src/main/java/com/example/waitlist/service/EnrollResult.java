package com.example.waitlist.service;

/**
 * Outcome of an enrollment request. waitlistPosition is 1-based and only set
 * when the learner is on the waitlist.
 */
public record EnrollResult(EnrollStatus status, String message, Integer waitlistPosition) {

    static EnrollResult of(EnrollStatus status, String message) {
        return new EnrollResult(status, message, null);
    }
}
