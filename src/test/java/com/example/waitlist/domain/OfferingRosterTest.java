package com.example.waitlist.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.OptionalInt;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The roster alone: capacity and queue invariants, no prerequisites involved. */
class OfferingRosterTest {

    private OfferingRoster roster;

    @BeforeEach
    void setUp() {
        roster = new OfferingRoster(2);
    }

    @Test
    void capacityMustBePositive() {
        assertThrows(IllegalArgumentException.class, () -> new OfferingRoster(0));
    }

    @Test
    void enrollingUsesUpSeats() {
        roster.enroll("amy");

        assertEquals(1, roster.seatsAvailable());
        assertTrue(roster.isEnrolled("amy"));
    }

    @Test
    void cannotEnrollPastCapacity() {
        roster.enroll("amy");
        roster.enroll("ben");

        assertThrows(IllegalStateException.class, () -> roster.enroll("cat"));
        assertEquals(List.of("amy", "ben"), roster.enrolled());
    }

    @Test
    void cannotRegisterTheSameLearnerTwice() {
        roster.enroll("amy");
        roster.addToWaitlist("ben");

        assertThrows(IllegalStateException.class, () -> roster.enroll("amy"));
        assertThrows(IllegalStateException.class, () -> roster.addToWaitlist("amy"));
        assertThrows(IllegalStateException.class, () -> roster.addToWaitlist("ben"));
        assertThrows(IllegalStateException.class, () -> roster.enroll("ben"));
    }

    @Test
    void waitlistKeepsJoinOrderAndReportsPositions() {
        roster.addToWaitlist("amy");
        roster.addToWaitlist("ben");

        assertEquals(OptionalInt.of(1), roster.waitlistPosition("amy"));
        assertEquals(OptionalInt.of(2), roster.waitlistPosition("ben"));
        assertEquals(OptionalInt.empty(), roster.waitlistPosition("cat"));
    }

    @Test
    void promoteTakesEarliestEligibleAndStopsWhenFull() {
        roster.addToWaitlist("amy");
        roster.addToWaitlist("ben");
        roster.addToWaitlist("cat");

        List<String> promoted = roster.promote(id -> true);

        assertEquals(List.of("amy", "ben"), promoted);
        assertEquals(List.of("cat"), roster.waitlist());
        assertEquals(0, roster.seatsAvailable());
    }

    @Test
    void promoteSkipsIneligibleLearnersWithoutMovingThem() {
        roster.addToWaitlist("amy");
        roster.addToWaitlist("ben");
        roster.addToWaitlist("cat");

        List<String> promoted = roster.promote(id -> !id.equals("amy"));

        assertEquals(List.of("ben", "cat"), promoted);
        assertEquals(List.of("amy"), roster.waitlist());
    }

    @Test
    void promoteDoesNothingWhenNoSeatIsOpen() {
        roster.enroll("amy");
        roster.enroll("ben");
        roster.addToWaitlist("cat");

        assertEquals(List.of(), roster.promote(id -> true));
        assertEquals(List.of("cat"), roster.waitlist());
    }

    @Test
    void removeReportsWhetherAnythingWasRemoved() {
        roster.enroll("amy");
        roster.addToWaitlist("ben");

        assertTrue(roster.removeEnrolled("amy"));
        assertFalse(roster.removeEnrolled("amy"));
        assertTrue(roster.removeFromWaitlist("ben"));
        assertFalse(roster.removeFromWaitlist("ben"));
    }

    @Test
    void returnedListsAreCopies() {
        roster.enroll("amy");

        assertThrows(UnsupportedOperationException.class, () -> roster.enrolled().add("ben"));
    }
}
