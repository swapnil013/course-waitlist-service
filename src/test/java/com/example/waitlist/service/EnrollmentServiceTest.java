package com.example.waitlist.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.example.waitlist.config.OfferingProperties;
import com.example.waitlist.records.InMemoryLearnerRecords;

class EnrollmentServiceTest {

    // capacity 2, prerequisite CS101
    private EnrollmentService service;

    @BeforeEach
    void setUp() {
        OfferingProperties offering = new OfferingProperties("CS201", 2, List.of("CS101"));
        service = new EnrollmentService(offering, new InMemoryLearnerRecords());
    }

    private void eligible(String... ids) {
        for (String id : ids) {
            service.recordCompletedCourses(id, List.of("CS101"));
        }
    }

    // ---- enrollment ----

    @Test
    void enrollsWhenSeatsAreAvailable() {
        eligible("amy", "ben");

        assertEquals(EnrollStatus.ENROLLED, service.enroll("amy").status());
        assertEquals(EnrollStatus.ENROLLED, service.enroll("ben").status());

        OfferingSnapshot snapshot = service.snapshot();
        assertEquals(List.of("amy", "ben"), snapshot.enrolled());
        assertEquals(0, snapshot.seatsAvailable());
        assertEquals(List.of(), snapshot.waitlist());
    }

    @Test
    void joinsWaitlistInOrderWhenCourseIsFull() {
        eligible("amy", "ben", "cat", "dan");
        service.enroll("amy");
        service.enroll("ben");

        EnrollResult cat = service.enroll("cat");
        EnrollResult dan = service.enroll("dan");

        assertEquals(EnrollStatus.WAITLISTED, cat.status());
        assertEquals(1, cat.waitlistPosition());
        assertEquals(2, dan.waitlistPosition());
        assertEquals(List.of("amy", "ben"), service.snapshot().enrolled());
    }

    @Test
    void duplicateEnrollDoesNotCreateSecondRecord() {
        eligible("amy", "ben", "cat");
        service.enroll("amy");
        service.enroll("ben");
        service.enroll("cat");

        assertEquals(EnrollStatus.ALREADY_ENROLLED, service.enroll("amy").status());
        EnrollResult again = service.enroll("cat");

        assertEquals(EnrollStatus.ALREADY_WAITLISTED, again.status());
        assertEquals(1, again.waitlistPosition());
        OfferingSnapshot snapshot = service.snapshot();
        assertEquals(List.of("amy", "ben"), snapshot.enrolled());
        assertEquals(List.of("cat"), snapshot.waitlist());
    }

    @Test
    void learnerWithoutPrerequisiteIsNotEnrolledOrWaitlisted() {
        service.recordCompletedCourses("zed", List.of("MA100"));

        assertEquals(EnrollStatus.NOT_ELIGIBLE, service.enroll("zed").status());

        OfferingSnapshot snapshot = service.snapshot();
        assertEquals(List.of(), snapshot.enrolled());
        assertEquals(List.of(), snapshot.waitlist());
    }

    @Test
    void prerequisiteIsCheckedEvenWhenCourseIsFull() {
        eligible("amy", "ben");
        service.enroll("amy");
        service.enroll("ben");
        service.recordCompletedCourses("zed", List.of());

        assertEquals(EnrollStatus.NOT_ELIGIBLE, service.enroll("zed").status());
        assertEquals(List.of(), service.snapshot().waitlist());
    }

    @Test
    void courseCodesAreCaseInsensitive() {
        service.recordCompletedCourses("amy", List.of(" cs101 "));

        assertEquals(EnrollStatus.ENROLLED, service.enroll("amy").status());
    }

    @Test
    void unknownLearnerIsRejected() {
        assertEquals(EnrollStatus.UNKNOWN_LEARNER, service.enroll("ghost").status());
        assertEquals(List.of(), service.snapshot().enrolled());
    }

    @Test
    void blankLearnerIdIsInvalid() {
        assertThrows(InvalidRequestException.class, () -> service.enroll(null));
        assertThrows(InvalidRequestException.class, () -> service.enroll("  "));
        assertThrows(InvalidRequestException.class, () -> service.drop(""));
        assertThrows(InvalidRequestException.class, () -> service.recordCompletedCourses("amy", null));
    }

    // ---- drop and promotion ----

    @Test
    void dropPromotesEarliestWaitlistedLearner() {
        eligible("amy", "ben", "cat", "dan");
        service.enroll("amy");
        service.enroll("ben");
        service.enroll("cat");
        service.enroll("dan");

        DropResult result = service.drop("amy");

        assertEquals(DropStatus.DROPPED, result.status());
        assertEquals("cat", result.promotedLearnerId());
        OfferingSnapshot snapshot = service.snapshot();
        assertEquals(List.of("ben", "cat"), snapshot.enrolled());
        assertEquals(List.of("dan"), snapshot.waitlist());
    }

    @Test
    void dropWithEmptyWaitlistJustOpensASeat() {
        eligible("amy", "ben", "cat");
        service.enroll("amy");
        service.enroll("ben");

        DropResult result = service.drop("amy");

        assertNull(result.promotedLearnerId());
        assertEquals(1, service.snapshot().seatsAvailable());
        assertEquals(EnrollStatus.ENROLLED, service.enroll("cat").status());
    }

    @Test
    void ineligibleLearnerAtFrontIsSkippedAndKeepsPlace() {
        eligible("amy", "ben", "cat", "dan");
        service.enroll("amy");
        service.enroll("ben");
        service.enroll("cat");   // position 1
        service.enroll("dan");   // position 2
        // cat's record is corrected and the prerequisite is gone
        service.recordCompletedCourses("cat", List.of());

        DropResult result = service.drop("amy");

        assertEquals("dan", result.promotedLearnerId());
        OfferingSnapshot snapshot = service.snapshot();
        assertEquals(List.of("ben", "dan"), snapshot.enrolled());
        assertEquals(List.of("cat"), snapshot.waitlist());
    }

    @Test
    void skippedLearnerIsPromotedLaterOnceEligibleAgain() {
        eligible("amy", "ben", "cat", "dan");
        service.enroll("amy");
        service.enroll("ben");
        service.enroll("cat");
        service.enroll("dan");
        service.recordCompletedCourses("cat", List.of());
        service.drop("amy");                                   // dan gets the seat

        List<String> promotedOnUpdate = service.recordCompletedCourses("cat", List.of("CS101"));
        assertEquals(List.of(), promotedOnUpdate);             // no free seat yet

        DropResult result = service.drop("ben");
        assertEquals("cat", result.promotedLearnerId());
    }

    @Test
    void openSeatGoesToWaitlistWhenLearnerBecomesEligible() {
        eligible("amy", "ben", "cat");
        service.enroll("amy");
        service.enroll("ben");
        service.enroll("cat");
        service.recordCompletedCourses("cat", List.of());
        service.drop("amy");                                   // cat skipped, seat stays open

        assertEquals(1, service.snapshot().seatsAvailable());
        assertEquals(List.of("cat"), service.snapshot().waitlist());

        List<String> promoted = service.recordCompletedCourses("cat", List.of("CS101"));

        assertEquals(List.of("cat"), promoted);
        assertEquals(List.of("ben", "cat"), service.snapshot().enrolled());
    }

    @Test
    void droppingFromWaitlistRemovesLearnerWithoutPromotion() {
        eligible("amy", "ben", "cat", "dan");
        service.enroll("amy");
        service.enroll("ben");
        service.enroll("cat");
        service.enroll("dan");

        DropResult result = service.drop("cat");

        assertEquals(DropStatus.LEFT_WAITLIST, result.status());
        OfferingSnapshot snapshot = service.snapshot();
        assertEquals(List.of("amy", "ben"), snapshot.enrolled());
        assertEquals(List.of("dan"), snapshot.waitlist());
    }

    @Test
    void repeatedDropChangesNothing() {
        eligible("amy", "ben", "cat");
        service.enroll("amy");
        service.enroll("ben");
        service.enroll("cat");
        service.drop("amy");
        OfferingSnapshot before = service.snapshot();

        DropResult second = service.drop("amy");

        assertEquals(DropStatus.NOT_REGISTERED, second.status());
        assertEquals(before, service.snapshot());
    }

    @Test
    void dropByUnknownLearnerChangesNothing() {
        eligible("amy");
        service.enroll("amy");
        OfferingSnapshot before = service.snapshot();

        assertEquals(DropStatus.NOT_REGISTERED, service.drop("ghost").status());
        assertEquals(before, service.snapshot());
    }

    @Test
    void blankCourseCodeIsInvalid() {
        assertThrows(InvalidRequestException.class,
                () -> service.recordCompletedCourses("amy", Arrays.asList("CS101", " ")));
        assertThrows(InvalidRequestException.class,
                () -> service.recordCompletedCourses("amy", Arrays.asList("CS101", null)));
        assertEquals(EnrollStatus.UNKNOWN_LEARNER, service.enroll("amy").status());
    }

    @Test
    void statusReportsEnrolledWaitlistedAndUnknownLearners() {
        eligible("amy", "ben", "cat");
        service.enroll("amy");
        service.enroll("ben");
        service.enroll("cat");

        assertEquals(LearnerStatus.State.ENROLLED, service.statusOf("amy").state());
        LearnerStatus waiting = service.statusOf("cat");
        assertEquals(LearnerStatus.State.WAITLISTED, waiting.state());
        assertEquals(1, waiting.waitlistPosition());
        assertEquals(LearnerStatus.State.NOT_REGISTERED, service.statusOf("ghost").state());
    }

    @Test
    void waitlistPositionsMoveUpWhenSomeoneAheadLeaves() {
        eligible("amy", "ben", "cat", "dan", "eve");
        service.enroll("amy");
        service.enroll("ben");
        service.enroll("cat");
        service.enroll("dan");
        service.enroll("eve");

        service.drop("cat");

        assertEquals(1, service.statusOf("dan").waitlistPosition());
        assertEquals(2, service.statusOf("eve").waitlistPosition());
    }

    @Test
    void droppedLearnerCanEnrollAgain() {
        eligible("amy");
        service.enroll("amy");
        service.drop("amy");

        assertEquals(EnrollStatus.ENROLLED, service.enroll("amy").status());
    }
}
