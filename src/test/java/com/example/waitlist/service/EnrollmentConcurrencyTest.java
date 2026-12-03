package com.example.waitlist.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.IntStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.example.waitlist.config.OfferingProperties;
import com.example.waitlist.records.InMemoryLearnerRecords;

/** Many threads hit the service at once; capacity and queue rules must still hold. */
class EnrollmentConcurrencyTest {

    private static final int CAPACITY = 5;
    private static final int LEARNERS = 50;

    private EnrollmentService service;

    @BeforeEach
    void setUp() {
        OfferingProperties offering = new OfferingProperties("CS201", CAPACITY, List.of("CS101"));
        service = new EnrollmentService(offering, new InMemoryLearnerRecords());
        for (int i = 0; i < LEARNERS; i++) {
            service.recordCompletedCourses(learner(i), List.of("CS101"));
        }
    }

    private static String learner(int i) {
        return "L" + i;
    }

    @Test
    void neverOverbooksWhenManyLearnersEnrollAtOnce() throws Exception {
        runTogether(LEARNERS, i -> service.enroll(learner(i)));

        OfferingSnapshot snapshot = service.snapshot();
        assertEquals(CAPACITY, snapshot.enrolled().size());
        assertEquals(LEARNERS - CAPACITY, snapshot.waitlist().size());
        assertNoOverlapOrDuplicates(snapshot);
    }

    @Test
    void sameLearnerRequestingManyTimesIsRecordedOnce() throws Exception {
        runTogether(30, i -> service.enroll("L1"));

        OfferingSnapshot snapshot = service.snapshot();
        assertEquals(List.of("L1"), snapshot.enrolled());
        assertEquals(List.of(), snapshot.waitlist());
    }

    @Test
    void concurrentDropsPromoteEachWaitlistedLearnerAtMostOnce() throws Exception {
        runTogether(LEARNERS, i -> service.enroll(learner(i)));
        OfferingSnapshot before = service.snapshot();
        List<String> firstEnrolled = before.enrolled();
        List<String> queue = before.waitlist();

        // every enrolled learner drops twice at the same time
        runTogether(firstEnrolled.size() * 2, i -> service.drop(firstEnrolled.get(i / 2)));

        OfferingSnapshot after = service.snapshot();
        assertNoOverlapOrDuplicates(after);
        for (String dropped : firstEnrolled) {
            assertFalse(after.enrolled().contains(dropped));
            assertFalse(after.waitlist().contains(dropped));
        }
        // FIFO: the five who were first in the queue got the five seats
        assertEquals(queue.subList(0, CAPACITY), after.enrolled());
        assertEquals(queue.subList(CAPACITY, queue.size()), after.waitlist());
    }

    private void assertNoOverlapOrDuplicates(OfferingSnapshot snapshot) {
        Set<String> all = new HashSet<>(snapshot.enrolled());
        all.addAll(snapshot.waitlist());
        assertEquals(snapshot.enrolled().size() + snapshot.waitlist().size(), all.size());
    }

    /** Starts {@code count} tasks behind one gate so they really run together. */
    private void runTogether(int count, Consumer<Integer> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(16);
        CountDownLatch gate = new CountDownLatch(1);
        try {
            List<Future<Object>> futures = IntStream.range(0, count)
                    .mapToObj(i -> pool.submit(() -> {
                        gate.await();
                        task.accept(i);
                        return null;
                    }))
                    .toList();
            gate.countDown();
            for (Future<Object> future : futures) {
                future.get(10, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
    }
}
