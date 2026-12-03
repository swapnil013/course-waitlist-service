package com.example.waitlist.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.example.waitlist.config.OfferingProperties;
import com.example.waitlist.records.InMemoryLearnerRecords;

/**
 * Throws thousands of random enroll / drop / record-change requests at the
 * service and checks the rules after every single one. Each seed replays the
 * same sequence, so a failure can be reproduced by re-running that seed.
 */
class RosterInvariantsTest {

    private static final int CAPACITY = 3;
    private static final int LEARNER_COUNT = 12;
    private static final int OPERATIONS = 3000;

    private EnrollmentService service;
    private final Map<String, Boolean> eligible = new HashMap<>(); // the test's own copy of the records
    private final Map<String, Long> joinOrder = new HashMap<>(); // when each waiting learner joined
    private long joinCounter;

    @ParameterizedTest(name = "seed {0}")
    @ValueSource(longs = { 1, 2, 3, 42, 2024, 99999 })
    void rulesHoldAfterEveryRandomRequest(long seed) {
        OfferingProperties offering = new OfferingProperties("CS201", CAPACITY, List.of("CS101"));
        service = new EnrollmentService(offering, new InMemoryLearnerRecords());
        Random random = new Random(seed);

        for (int i = 0; i < LEARNER_COUNT; i++) {
            setEligible(id(i), random.nextBoolean());
        }

        for (int step = 0; step < OPERATIONS; step++) {
            String learner = id(random.nextInt(LEARNER_COUNT));
            switch (random.nextInt(3)) {
                case 0 -> enroll(learner);
                case 1 -> drop(learner);
                default -> setEligible(learner, random.nextBoolean());
            }
            assertRules("seed " + seed + ", step " + step);
        }
    }

    private void enroll(String learner) {
        EnrollResult result = service.enroll(learner);
        switch (result.status()) {
            case ENROLLED -> assertTrue(eligible.get(learner), learner + " enrolled without prerequisite");
            case WAITLISTED -> {
                assertTrue(eligible.get(learner), learner + " waitlisted without prerequisite");
                joinOrder.put(learner, joinCounter++);
            }
            case NOT_ELIGIBLE -> {
                assertFalse(eligible.get(learner));
                assertEquals(LearnerStatus.State.NOT_REGISTERED, service.statusOf(learner).state());
            }
            default -> {
            }
        }
    }

    private void drop(String learner) {
        OfferingSnapshot before = service.snapshot();
        DropResult result = service.drop(learner);

        if (result.status() == DropStatus.DROPPED && result.promotedLearnerId() != null) {
            String promoted = result.promotedLearnerId();
            assertTrue(eligible.get(promoted), "promoted a learner without the prerequisite");
            // everyone who was ahead of the promoted learner must have been ineligible
            for (String ahead : before.waitlist()) {
                if (ahead.equals(promoted)) {
                    break;
                }
                assertFalse(eligible.get(ahead), ahead + " was eligible but passed over");
            }
            joinOrder.remove(promoted);
        }
        if (result.status() == DropStatus.LEFT_WAITLIST) {
            joinOrder.remove(learner);
        }
    }

    private void setEligible(String learner, boolean value) {
        OfferingSnapshot before = service.snapshot();
        eligible.put(learner, value);
        List<String> promoted = service.recordCompletedCourses(learner, value ? List.of("CS101") : List.of("MA100"));

        // promotions follow queue order
        List<String> expectedOrder = new ArrayList<>(before.waitlist());
        expectedOrder.retainAll(promoted);
        assertEquals(expectedOrder, promoted);
        promoted.forEach(id -> {
            assertTrue(eligible.get(id));
            joinOrder.remove(id);
        });
    }

    private void assertRules(String where) {
        OfferingSnapshot now = service.snapshot();
        List<String> enrolled = now.enrolled();
        List<String> waitlist = now.waitlist();

        // capacity
        assertTrue(enrolled.size() <= CAPACITY, where + ": over capacity");
        assertEquals(CAPACITY - enrolled.size(), now.seatsAvailable(), where);

        // nobody twice, nobody in both lists
        Set<String> everyone = new HashSet<>(enrolled);
        everyone.addAll(waitlist);
        assertEquals(enrolled.size() + waitlist.size(), everyone.size(), where + ": duplicate learner");

        // waitlist is in join order
        long previous = -1;
        for (String waiting : waitlist) {
            long joined = joinOrder.get(waiting);
            assertTrue(joined > previous, where + ": waitlist out of order");
            previous = joined;
        }

        // a seat never sits open while an eligible learner is waiting
        if (now.seatsAvailable() > 0) {
            for (String waiting : waitlist) {
                assertFalse(eligible.get(waiting), where + ": open seat but " + waiting + " is eligible and waiting");
            }
        }
    }

    private static String id(int number) {
        return "L" + number;
    }
}
