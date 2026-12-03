package com.example.waitlist.records;

import java.util.Optional;
import java.util.Set;

/**
 * What this service knows about a learner's past results.
 * In a real system this would be a call to a student-records service;
 * here it is a small port with an in-memory implementation.
 */
public interface LearnerRecords {

    /** Completed course codes (upper case), or empty if the learner is unknown. */
    Optional<Set<String>> completedCourses(String learnerId);

    void save(String learnerId, Set<String> completedCourses);
}
