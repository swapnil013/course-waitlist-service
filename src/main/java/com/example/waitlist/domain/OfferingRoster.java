package com.example.waitlist.domain;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Who holds a seat and who is waiting for one, for a single offering.
 *
 * This class knows nothing about prerequisites, HTTP or Spring. It only keeps
 * the capacity and queue invariants true:
 *  - enrolled never exceeds capacity
 *  - a learner is never in both lists, or twice in one list
 *  - the waitlist keeps join order
 *
 * It is not thread-safe. The caller (EnrollmentService) serialises access.
 */
public final class OfferingRoster {

    private final int capacity;
    private final Set<String> enrolled = new LinkedHashSet<>();
    private final Set<String> waitlist = new LinkedHashSet<>();

    public OfferingRoster(int capacity) {
        if (capacity < 1) {
            throw new IllegalArgumentException("capacity must be at least 1");
        }
        this.capacity = capacity;
    }

    public int capacity() {
        return capacity;
    }

    public int seatsAvailable() {
        return capacity - enrolled.size();
    }

    public boolean isEnrolled(String learnerId) {
        return enrolled.contains(learnerId);
    }

    public boolean isWaitlisted(String learnerId) {
        return waitlist.contains(learnerId);
    }

    /** 1-based place in the queue, or empty if the learner is not waiting. */
    public OptionalInt waitlistPosition(String learnerId) {
        int position = 1;
        for (String waiting : waitlist) {
            if (waiting.equals(learnerId)) {
                return OptionalInt.of(position);
            }
            position++;
        }
        return OptionalInt.empty();
    }

    public void enroll(String learnerId) {
        requireNotRegistered(learnerId);
        if (seatsAvailable() == 0) {
            throw new IllegalStateException("no seat available for " + learnerId);
        }
        enrolled.add(learnerId);
    }

    /** @return the learner's 1-based position in the queue */
    public int addToWaitlist(String learnerId) {
        requireNotRegistered(learnerId);
        waitlist.add(learnerId);
        return waitlist.size();
    }

    public boolean removeEnrolled(String learnerId) {
        return enrolled.remove(learnerId);
    }

    public boolean removeFromWaitlist(String learnerId) {
        return waitlist.remove(learnerId);
    }

    /**
     * Fills open seats from the front of the queue. A learner who fails the
     * eligibility test is passed over and keeps their place.
     *
     * @return the learners promoted, in the order they were promoted
     */
    public List<String> promote(Predicate<String> eligible) {
        List<String> promoted = new ArrayList<>();
        Iterator<String> queue = waitlist.iterator();
        while (seatsAvailable() > 0 && queue.hasNext()) {
            String candidate = queue.next();
            if (eligible.test(candidate)) {
                queue.remove();
                enrolled.add(candidate);
                promoted.add(candidate);
            }
        }
        return promoted;
    }

    public List<String> enrolled() {
        return List.copyOf(enrolled);
    }

    public List<String> waitlist() {
        return List.copyOf(waitlist);
    }

    private void requireNotRegistered(String learnerId) {
        if (enrolled.contains(learnerId) || waitlist.contains(learnerId)) {
            throw new IllegalStateException(learnerId + " is already enrolled or waitlisted");
        }
    }
}
