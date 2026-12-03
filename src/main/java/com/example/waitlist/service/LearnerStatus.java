package com.example.waitlist.service;

/** Where one learner currently stands. waitlistPosition is set only when WAITLISTED. */
public record LearnerStatus(String learnerId, State state, Integer waitlistPosition) {

    public enum State {
        ENROLLED,
        WAITLISTED,
        NOT_REGISTERED
    }
}
