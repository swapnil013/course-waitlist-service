package com.example.waitlist.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "offering.capacity=1")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class EnrollmentApiTest {

    @Autowired
    private MockMvc mvc;

    private ResultActions completed(String learnerId, String... courses) throws Exception {
        String list = courses.length == 0 ? "" : "\"" + String.join("\",\"", courses) + "\"";
        return mvc.perform(put("/api/learners/" + learnerId + "/completed-courses")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"courses\":[" + list + "]}"));
    }

    private ResultActions enroll(String learnerId) throws Exception {
        return mvc.perform(post("/api/offering/enrollments")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"learnerId\":\"" + learnerId + "\"}"));
    }

    @Test
    void enrollWaitlistAndPromoteThroughTheApi() throws Exception {
        completed("amy", "CS101").andExpect(status().isOk());
        completed("ben", "CS101").andExpect(status().isOk());

        enroll("amy").andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("ENROLLED"));
        enroll("ben").andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("WAITLISTED"))
                .andExpect(jsonPath("$.waitlistPosition").value(1));

        mvc.perform(delete("/api/offering/enrollments/amy"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DROPPED"))
                .andExpect(jsonPath("$.promotedLearnerId").value("ben"));

        mvc.perform(get("/api/offering"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enrolled[0]").value("ben"))
                .andExpect(jsonPath("$.waitlist").isEmpty())
                .andExpect(jsonPath("$.seatsAvailable").value(0));
    }

    @Test
    void duplicateEnrollIsOkAndNotRecordedTwice() throws Exception {
        completed("amy", "CS101");
        enroll("amy").andExpect(status().isCreated());

        enroll("amy").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ALREADY_ENROLLED"));

        mvc.perform(get("/api/offering"))
                .andExpect(jsonPath("$.enrolled.length()").value(1));
    }

    @Test
    void missingPrerequisiteReturns422() throws Exception {
        completed("zed", "MA100");

        enroll("zed").andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.status").value("NOT_ELIGIBLE"));
    }

    @Test
    void unknownLearnerReturns404() throws Exception {
        enroll("ghost").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value("UNKNOWN_LEARNER"));
    }

    @Test
    void repeatedDropReturns404AndLeavesStateAlone() throws Exception {
        completed("amy", "CS101");
        enroll("amy");

        mvc.perform(delete("/api/offering/enrollments/amy")).andExpect(status().isOk());
        mvc.perform(delete("/api/offering/enrollments/amy"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value("NOT_REGISTERED"));

        mvc.perform(get("/api/offering"))
                .andExpect(jsonPath("$.seatsAvailable").value(1))
                .andExpect(jsonPath("$.enrolled").isEmpty());
    }

    @Test
    void statusEndpointShowsEnrolledWaitlistedAndUnknown() throws Exception {
        completed("amy", "CS101");
        completed("ben", "CS101");
        enroll("amy");
        enroll("ben");

        mvc.perform(get("/api/offering/enrollments/amy"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("ENROLLED"));
        mvc.perform(get("/api/offering/enrollments/ben"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("WAITLISTED"))
                .andExpect(jsonPath("$.waitlistPosition").value(1));
        mvc.perform(get("/api/offering/enrollments/ghost"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.state").value("NOT_REGISTERED"));
    }

    @Test
    void recordUpdateReportsWhoWasPromoted() throws Exception {
        completed("amy", "CS101");
        completed("ben", "CS101");
        enroll("amy");
        enroll("ben"); // waitlisted
        completed("ben", "MA100"); // record corrected: prerequisite lost
        mvc.perform(delete("/api/offering/enrollments/amy"))
                .andExpect(jsonPath("$.promotedLearnerId").doesNotExist()); // ben is skipped

        completed("ben", "CS101") // prerequisite restored
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.promoted[0]").value("ben"));

        mvc.perform(get("/api/offering/enrollments/ben"))
                .andExpect(jsonPath("$.state").value("ENROLLED"));
    }

    // ---- bad input comes back as RFC 7807 problem responses ----

    @Test
    void blankLearnerIdReturnsProblemDetail() throws Exception {
        enroll(" ").andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Invalid request"))
                .andExpect(jsonPath("$.detail").value("learnerId must not be blank"));
    }

    @Test
    void blankCourseCodeReturnsProblemDetail() throws Exception {
        mvc.perform(put("/api/learners/amy/completed-courses")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"courses\":[\"CS101\",\" \"]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("course codes must not be blank"));
    }

    @Test
    void malformedJsonReturnsProblemDetail() throws Exception {
        mvc.perform(post("/api/offering/enrollments")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void healthEndpointIsUp() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }
}
