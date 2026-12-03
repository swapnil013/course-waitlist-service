package com.example.waitlist.web;

import java.util.List;

import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.waitlist.service.EnrollmentService;

/**
 * Stand-in for the student-records service: lets callers say which courses a
 * learner has completed so the prerequisite rule has something to check.
 */
@RestController
@RequestMapping("/api/learners")
public class LearnerController {

    private final EnrollmentService service;

    public LearnerController(EnrollmentService service) {
        this.service = service;
    }

    @PutMapping("/{learnerId}/completed-courses")
    public CompletedCoursesResponse save(@PathVariable String learnerId,
                                         @RequestBody CompletedCoursesRequest request) {
        List<String> promoted = service.recordCompletedCourses(learnerId, request.courses());
        return new CompletedCoursesResponse(learnerId.trim(), promoted);
    }

    public record CompletedCoursesRequest(List<String> courses) {
    }

    public record CompletedCoursesResponse(String learnerId, List<String> promoted) {
    }
}
