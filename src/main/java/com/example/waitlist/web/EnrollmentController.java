package com.example.waitlist.web;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.waitlist.service.DropResult;
import com.example.waitlist.service.EnrollResult;
import com.example.waitlist.service.EnrollmentService;
import com.example.waitlist.service.LearnerStatus;
import com.example.waitlist.service.OfferingSnapshot;

@RestController
@RequestMapping("/api/offering")
public class EnrollmentController {

    private final EnrollmentService service;

    public EnrollmentController(EnrollmentService service) {
        this.service = service;
    }

    @GetMapping
    public OfferingSnapshot offering() {
        return service.snapshot();
    }

    @PostMapping("/enrollments")
    public ResponseEntity<EnrollResult> enroll(@RequestBody EnrollRequest request) {
        EnrollResult result = service.enroll(request.learnerId());
        return ResponseEntity.status(statusFor(result)).body(result);
    }

    @GetMapping("/enrollments/{learnerId}")
    public ResponseEntity<LearnerStatus> status(@PathVariable String learnerId) {
        LearnerStatus status = service.statusOf(learnerId);
        HttpStatus http = status.state() == LearnerStatus.State.NOT_REGISTERED
                ? HttpStatus.NOT_FOUND
                : HttpStatus.OK;
        return ResponseEntity.status(http).body(status);
    }

    @DeleteMapping("/enrollments/{learnerId}")
    public ResponseEntity<DropResult> drop(@PathVariable String learnerId) {
        DropResult result = service.drop(learnerId);
        return ResponseEntity.status(statusFor(result)).body(result);
    }

    private static HttpStatus statusFor(EnrollResult result) {
        return switch (result.status()) {
            case ENROLLED -> HttpStatus.CREATED;
            case WAITLISTED -> HttpStatus.ACCEPTED;
            case ALREADY_ENROLLED, ALREADY_WAITLISTED -> HttpStatus.OK;
            case NOT_ELIGIBLE -> HttpStatus.UNPROCESSABLE_ENTITY;
            case UNKNOWN_LEARNER -> HttpStatus.NOT_FOUND;
        };
    }

    private static HttpStatus statusFor(DropResult result) {
        return switch (result.status()) {
            case DROPPED, LEFT_WAITLIST -> HttpStatus.OK;
            case NOT_REGISTERED -> HttpStatus.NOT_FOUND;
        };
    }
}
