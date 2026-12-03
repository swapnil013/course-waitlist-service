package com.example.waitlist.records;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Component;

@Component
public class InMemoryLearnerRecords implements LearnerRecords {

    private final Map<String, Set<String>> byLearner = new ConcurrentHashMap<>();

    @Override
    public Optional<Set<String>> completedCourses(String learnerId) {
        return Optional.ofNullable(byLearner.get(learnerId));
    }

    @Override
    public void save(String learnerId, Set<String> completedCourses) {
        byLearner.put(learnerId, Set.copyOf(completedCourses));
    }
}
