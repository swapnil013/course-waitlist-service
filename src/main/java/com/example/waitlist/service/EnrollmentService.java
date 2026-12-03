package com.example.waitlist.service;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.example.waitlist.config.OfferingProperties;
import com.example.waitlist.domain.OfferingRoster;
import com.example.waitlist.records.LearnerRecords;

/**
 * Enrollment, drop and waitlist promotion for the single configured offering.
 *
 * This class decides WHAT should happen (validation, prerequisite check, which
 * outcome to report). {@link OfferingRoster} holds the lists and keeps the
 * capacity and queue invariants.
 *
 * Policy (see docs/DESIGN.md):
 *  - eligibility is checked when a learner asks to enroll and again at promotion
 *  - an ineligible learner at the front of the queue is skipped and keeps their place
 *
 * Every public method is synchronized: one request at a time sees and changes
 * the roster. That is enough for a single instance; see DESIGN.md for what a
 * database-backed version would use instead.
 */
@Service
public class EnrollmentService {

    private static final Logger log = LoggerFactory.getLogger(EnrollmentService.class);

    private final OfferingProperties offering;
    private final LearnerRecords learnerRecords;
    private final OfferingRoster roster;

    public EnrollmentService(OfferingProperties offering, LearnerRecords learnerRecords) {
        this.offering = offering;
        this.learnerRecords = learnerRecords;
        this.roster = new OfferingRoster(offering.capacity());
    }

    public synchronized EnrollResult enroll(String learnerId) {
        String id = requireId(learnerId);

        if (roster.isEnrolled(id)) {
            return EnrollResult.of(EnrollStatus.ALREADY_ENROLLED, id + " is already enrolled");
        }
        OptionalInt queued = roster.waitlistPosition(id);
        if (queued.isPresent()) {
            return new EnrollResult(EnrollStatus.ALREADY_WAITLISTED,
                    id + " is already on the waitlist", queued.getAsInt());
        }

        Optional<Set<String>> completed = learnerRecords.completedCourses(id);
        if (completed.isEmpty()) {
            log.info("{}: enroll rejected, no records for learner {}", offering.code(), id);
            return EnrollResult.of(EnrollStatus.UNKNOWN_LEARNER, "no records found for " + id);
        }
        if (!hasPrerequisites(completed.get())) {
            log.info("{}: enroll rejected, learner {} is missing a prerequisite", offering.code(), id);
            return EnrollResult.of(EnrollStatus.NOT_ELIGIBLE,
                    id + " has not completed " + offering.prerequisites());
        }

        if (roster.seatsAvailable() > 0) {
            roster.enroll(id);
            log.info("{}: learner {} enrolled ({} seats left)", offering.code(), id, roster.seatsAvailable());
            return EnrollResult.of(EnrollStatus.ENROLLED, id + " is enrolled");
        }

        int position = roster.addToWaitlist(id);
        log.info("{}: course full, learner {} waitlisted at position {}", offering.code(), id, position);
        return new EnrollResult(EnrollStatus.WAITLISTED,
                "course is full, " + id + " added to the waitlist", position);
    }

    public synchronized DropResult drop(String learnerId) {
        String id = requireId(learnerId);

        if (roster.removeEnrolled(id)) {
            List<String> promoted = promoteFromWaitlist();
            String promotedId = promoted.isEmpty() ? null : promoted.get(0);
            log.info("{}: learner {} dropped, promoted {}", offering.code(), id, promoted);
            String message = promotedId == null
                    ? id + " dropped, seat is now open"
                    : id + " dropped, seat given to " + promotedId;
            return new DropResult(DropStatus.DROPPED, message, promotedId);
        }
        if (roster.removeFromWaitlist(id)) {
            log.info("{}: learner {} left the waitlist", offering.code(), id);
            return new DropResult(DropStatus.LEFT_WAITLIST, id + " removed from the waitlist", null);
        }
        return new DropResult(DropStatus.NOT_REGISTERED, id + " is not enrolled or waitlisted", null);
    }

    public synchronized LearnerStatus statusOf(String learnerId) {
        String id = requireId(learnerId);

        if (roster.isEnrolled(id)) {
            return new LearnerStatus(id, LearnerStatus.State.ENROLLED, null);
        }
        OptionalInt position = roster.waitlistPosition(id);
        if (position.isPresent()) {
            return new LearnerStatus(id, LearnerStatus.State.WAITLISTED, position.getAsInt());
        }
        return new LearnerStatus(id, LearnerStatus.State.NOT_REGISTERED, null);
    }

    /**
     * Stores a learner's completed courses. Because this can make someone on the
     * waitlist eligible, open seats are offered to the waitlist again afterwards.
     *
     * @return learners promoted as a result of this update
     */
    public synchronized List<String> recordCompletedCourses(String learnerId, Collection<String> courses) {
        String id = requireId(learnerId);
        if (courses == null) {
            throw new InvalidRequestException("courses must not be null");
        }
        Set<String> normalized = new LinkedHashSet<>();
        for (String course : courses) {
            if (course == null || course.isBlank()) {
                throw new InvalidRequestException("course codes must not be blank");
            }
            normalized.add(course.trim().toUpperCase(Locale.ROOT));
        }
        learnerRecords.save(id, normalized);

        List<String> promoted = promoteFromWaitlist();
        if (!promoted.isEmpty()) {
            log.info("{}: records updated for {}, promoted {}", offering.code(), id, promoted);
        }
        return promoted;
    }

    public synchronized OfferingSnapshot snapshot() {
        return new OfferingSnapshot(
                offering.code(),
                roster.capacity(),
                roster.seatsAvailable(),
                roster.enrolled(),
                roster.waitlist());
    }

    private List<String> promoteFromWaitlist() {
        return roster.promote(this::isEligible);
    }

    private boolean isEligible(String learnerId) {
        return learnerRecords.completedCourses(learnerId)
                .map(this::hasPrerequisites)
                .orElse(false);
    }

    private boolean hasPrerequisites(Set<String> completed) {
        return completed.containsAll(offering.prerequisites());
    }

    private static String requireId(String learnerId) {
        if (learnerId == null || learnerId.isBlank()) {
            throw new InvalidRequestException("learnerId must not be blank");
        }
        return learnerId.trim();
    }
}
