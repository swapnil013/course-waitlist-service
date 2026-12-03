# Course Waitlist Service

[![CI](https://github.com/OWNER/REPO/actions/workflows/ci.yml/badge.svg)](https://github.com/OWNER/REPO/actions/workflows/ci.yml)

A small Spring Boot microservice that handles **enrollment, dropping and a FIFO waitlist for one course offering**.

No starter project was supplied, so this uses the fallback the brief allows: a standalone service with an in-memory store.

| Doc | What it covers |
|-----|----------------|
| [docs/DESIGN.md](docs/DESIGN.md) | Service boundary, API, invariants, promotion rule, concurrency, assumptions, diagrams |

## Requirements

- Java 17 or newer
- Nothing else. Maven is downloaded by the included wrapper (`mvnw`).

## Run the tests

```bash
./mvnw verify        # macOS / Linux / Git Bash
mvnw.cmd verify      # Windows
```

`verify` compiles, runs every test, and checks that line coverage is at least 90% (currently about 98%).
Expected result: `Tests run: 53, Failures: 0, Errors: 0` and `BUILD SUCCESS`.
Use `./mvnw test` to skip the coverage check. The HTML coverage report is written to `target/site/jacoco/index.html`.

| Test class | What it checks |
|------------|----------------|
| `OfferingRosterTest` | the roster alone: capacity, no duplicates, queue order, skip-and-keep-place |
| `EnrollmentServiceTest` | the acceptance criteria one by one: capacity, full course, duplicates, FIFO promotion, prerequisite failure, skipped learners, invalid and repeated drops |
| `RosterInvariantsTest` | 18,000 random enroll / drop / record-change requests (6 fixed seeds); capacity, queue order and promotion rules are checked after every one |
| `EnrollmentConcurrencyTest` | 50 threads enrolling, 30 duplicate requests, concurrent duplicate drops |
| `EnrollmentApiTest` | HTTP status codes, JSON bodies, problem responses, health probe |
| `OfferingPropertiesTest` | configuration is normalised and validated |

## Run the service

```bash
./mvnw spring-boot:run
```

It starts on <http://localhost:8080>. The offering is set in `src/main/resources/application.yml`:

```yaml
offering:
  code: CS201
  capacity: 3
  prerequisites:
    - CS101
```

Health probe: `GET /actuator/health`.

## Try it

`requests.http` has a ready-made walkthrough (works in IntelliJ and the VS Code REST Client). With curl:

```bash
# 1. tell the service what each learner has completed (stand-in for a records service)
curl -X PUT localhost:8080/api/learners/amy/completed-courses -H "Content-Type: application/json" -d '{"courses":["CS101"]}'

# 2. enroll
curl -X POST localhost:8080/api/offering/enrollments -H "Content-Type: application/json" -d '{"learnerId":"amy"}'

# 3. see the roster and waitlist
curl localhost:8080/api/offering

# 4. drop (promotes the first eligible learner on the waitlist)
curl -X DELETE localhost:8080/api/offering/enrollments/amy
```

## API summary

| Method and path | Result |
|-----------------|--------|
| `POST /api/offering/enrollments` `{"learnerId": "amy"}` | `201 ENROLLED`, `202 WAITLISTED`, `200 ALREADY_ENROLLED` / `ALREADY_WAITLISTED`, `422 NOT_ELIGIBLE`, `404 UNKNOWN_LEARNER`, `400` problem response |
| `GET /api/offering/enrollments/{learnerId}` | `200` with `ENROLLED` or `WAITLISTED` (and `waitlistPosition`), `404 NOT_REGISTERED` |
| `DELETE /api/offering/enrollments/{learnerId}` | `200 DROPPED` (with `promotedLearnerId` if a seat was given away), `200 LEFT_WAITLIST`, `404 NOT_REGISTERED` |
| `GET /api/offering` | capacity, seats available, enrolled list, waitlist in order |
| `PUT /api/learners/{learnerId}/completed-courses` `{"courses": [...]}` | stores completed courses, then fills any open seats from the waitlist |

Bad input (blank id, blank course code, malformed JSON) returns `400` as an [RFC 7807](https://www.rfc-editor.org/rfc/rfc7807) `application/problem+json` body.

## Project layout

```
src/main/java/com/example/waitlist
├── WaitlistApplication.java
├── config/OfferingProperties.java      offering settings from application.yml
├── domain/OfferingRoster.java          lists + capacity/queue invariants, no Spring
├── records/LearnerRecords.java         port for "what has this learner completed?"
├── records/InMemoryLearnerRecords.java
├── service/EnrollmentService.java      the rules: validation, prerequisite, outcomes, locking
├── service/*Result, *Status, OfferingSnapshot, InvalidRequestException
└── web/                                REST controllers and the 400 handler
```

## Limitations and follow-up risks

- **State is in memory.** A restart clears the roster and waitlist. Moving to a database means replacing the `synchronized` methods with a transaction that locks the offering row.
- **One instance only.** `synchronized` protects a single JVM. Running several copies needs the database lock above.
- **One offering.** Capacity and prerequisite come from configuration. Several offerings would need a map of offering code to roster.
- **Learner records are self-reported** through the `PUT` endpoint. Real use needs the student-records service behind `LearnerRecords`, with authentication.
- **A skipped learner is not told.** Nothing notifies learners when they are promoted. A seat can also sit open while everyone waiting is ineligible; it is offered again whenever records change.
- **Enrolled learners are not re-checked.** If a record is corrected after a learner has a seat, they keep it. Only the waitlist is re-checked.
- **Queue lookups are linear.** Position and promotion walk the waitlist. Fine for a class-sized queue; a larger one would need an index.
- **No authentication or rate limiting** on any endpoint (identity is out of scope).

## Before publishing to GitHub

Replace `OWNER/REPO` in the badge above with your repository path. If Git on Windows does not keep the executable bit on `mvnw`, run `git update-index --chmod=+x mvnw` once before pushing so CI can run it.
