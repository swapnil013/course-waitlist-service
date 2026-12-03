# Design Specification: Course Waitlist

## 1. Scope

One service, one course offering: enroll, drop, and FIFO waitlist promotion.
Not included: frontend, course catalog, payments, identity, multi-term registration, deployment, or a database.

No starter project was provided, so this is the minimal service fallback with an in-memory store.

## 2. Service boundary

```
 client ──HTTP──▶ course-waitlist-service ──(LearnerRecords port)──▶ student-records (stand-in)
```

The service owns the offering's **capacity**, the **enrolled** list and the **waitlist**.

It does not own learner identity or academic history. It asks for that through the `LearnerRecords` interface.
Today that interface is backed by memory and filled through `PUT /api/learners/{id}/completed-courses`.
Later it can become a client for a real records service without touching the enrollment rules.

### Layers

```
web         EnrollmentController, LearnerController, ApiExceptionHandler   HTTP <-> results, status codes
service     EnrollmentService                                              decides what happens; owns the lock
domain      OfferingRoster                                                 keeps the lists and the invariants
records     LearnerRecords (port) / InMemoryLearnerRecords                 prerequisite data
config      OfferingProperties                                             capacity, code, prerequisites
```

Dependencies point downwards only. `OfferingRoster` has no Spring or prerequisite knowledge, so it can be tested alone and
is the single place that refuses an over-full or duplicated roster.

## 3. Data model

There are no tables. `OfferingRoster` holds two insertion-ordered sets of learner ids:

| Field | Type | Meaning |
|-------|------|---------|
| `enrolled` | `LinkedHashSet<String>` | holds a seat |
| `waitlist` | `LinkedHashSet<String>` | waiting, in join order |

A `LinkedHashSet` keeps order (FIFO) and refuses duplicates, so a learner cannot appear twice in one list.

Configuration (`OfferingProperties`): `code`, `capacity` (at least 1), `prerequisites` (trimmed, upper case).

## 4. API

| Request | Outcomes |
|---------|----------|
| `POST /api/offering/enrollments` | 201 ENROLLED, 202 WAITLISTED (+ `waitlistPosition`), 200 ALREADY_ENROLLED, 200 ALREADY_WAITLISTED, 422 NOT_ELIGIBLE, 404 UNKNOWN_LEARNER, 400 problem |
| `GET /api/offering/enrollments/{id}` | 200 ENROLLED or WAITLISTED (+ `waitlistPosition`), 404 NOT_REGISTERED |
| `DELETE /api/offering/enrollments/{id}` | 200 DROPPED (+ `promotedLearnerId`), 200 LEFT_WAITLIST, 404 NOT_REGISTERED |
| `GET /api/offering` | capacity, seatsAvailable, enrolled, waitlist |
| `PUT /api/learners/{id}/completed-courses` | 200 with the list of learners promoted by the update, 400 problem |

**Error model.** Two kinds of "no":
- *Business outcomes* (not eligible, unknown learner, not registered, already enrolled) are normal results with a `status` field. They never throw.
- *Malformed input* (blank id, blank course code, bad JSON) throws `InvalidRequestException` and becomes an RFC 7807 `application/problem+json` `400`.

Other unexpected exceptions are not caught, so a real bug shows up as a `500` and is not hidden as a client error.

## 5. Invariants

These hold after every request, including failed ones:

1. `enrolled.size() <= capacity`
2. A learner is in at most one of `enrolled` and `waitlist`, and at most once in each.
3. Nobody joins the waitlist or takes a seat without meeting the prerequisite at that moment.
4. `waitlist` order is join order. Skipping a learner never changes the order.
5. A seat is never open while an eligible learner is waiting. (Promotion runs whenever a seat opens or records change.)
6. An invalid request or a repeated drop changes nothing.

`OfferingRoster` enforces 1 and 2 itself (it throws `IllegalStateException` if a caller tries to break them), `EnrollmentService`
enforces 3, 5 and 6, and 4 follows from the data structure. `RosterInvariantsTest` checks 1, 2, 4 and 5 after every random request.

## 6. Assumptions

**Prerequisite rule.** A learner is eligible if their completed courses contain *all* codes in `offering.prerequisites`. Codes are compared case-insensitively. An empty prerequisite list means everyone is eligible. A learner with no record at all is rejected as `UNKNOWN_LEARNER`.

**Eligibility is checked twice**:
1. at the enrollment request, so an ineligible learner is never enrolled and never joins the waitlist
2. again at promotion time, because records can change while someone waits (for example a corrected grade)

**Ineligible learner at the front of the queue: skipped, but keeps their place.** Promotion walks the waitlist from the front and gives the seat to the first eligible learner. Learners passed over stay where they were. If their records later make them eligible, they are ahead of everyone who joined after them. This one rule is used for drops and for record updates.

**Open seats are re-offered.** If a seat is open and everyone waiting is ineligible, the seat stays open. It is offered to the waitlist again when `PUT .../completed-courses` is called. A new eligible learner who enrolls while a seat is open takes it directly. That is fair because anyone ahead of them in the queue was already checked and could not take it.

**Other choices**
- Enrolling twice is **idempotent**: it returns `ALREADY_ENROLLED` / `ALREADY_WAITLISTED` with `200` and records nothing new.
- A learner on the waitlist who drops simply leaves the queue; no seat moves.
- A repeated or unknown drop returns `404 NOT_REGISTERED` and changes nothing.
- A learner who dropped can enroll again and goes to the back of the line if the course is full.
- Learner ids are trimmed, and are case-sensitive.
- A learner who already holds a seat keeps it if their records change later. Only waiting learners are re-checked.

## 7. Flows

### Enroll

```mermaid
flowchart TD
    A[enroll request] --> B{id blank?}
    B -- yes --> X[400 problem]
    B -- no --> C{already enrolled?}
    C -- yes --> R1[200 ALREADY_ENROLLED]
    C -- no --> D{already waitlisted?}
    D -- yes --> R2[200 ALREADY_WAITLISTED + position]
    D -- no --> E{records found?}
    E -- no --> R3[404 UNKNOWN_LEARNER]
    E -- yes --> F{prerequisites met?}
    F -- no --> R4[422 NOT_ELIGIBLE]
    F -- yes --> G{seat open?}
    G -- yes --> R5[201 ENROLLED]
    G -- no --> R6[202 WAITLISTED + position]
```

### Drop and promotion

```mermaid
sequenceDiagram
    participant C as Client
    participant S as EnrollmentService
    participant R as OfferingRoster
    participant L as LearnerRecords
    C->>S: DELETE /enrollments/amy
    S->>R: removeEnrolled(amy)
    R-->>S: true (seat opened)
    S->>R: promote(isEligible)
    loop waitlist, front to back, while a seat is open
        R->>S: eligible(candidate)?
        S->>L: completedCourses(candidate)
        L-->>S: courses
        S-->>R: yes / no (no = skipped, keeps place)
    end
    R-->>S: promoted learners
    S-->>C: 200 DROPPED, promotedLearnerId
```

### A learner's life

```mermaid
stateDiagram-v2
    [*] --> NOT_REGISTERED
    NOT_REGISTERED --> ENROLLED: enroll, seat open
    NOT_REGISTERED --> WAITLISTED: enroll, course full
    WAITLISTED --> ENROLLED: seat opens, first eligible in queue
    WAITLISTED --> NOT_REGISTERED: drop
    ENROLLED --> NOT_REGISTERED: drop
```

## 8. Concurrency and persistence

- All public methods of `EnrollmentService` are `synchronized`, so each request reads and changes the roster as one step. That is what prevents two threads from taking the last seat, or promoting the same waitlisted learner twice.
- The lock is held only for in-memory work (plus a map lookup in `LearnerRecords`), so it is cheap.
- `InMemoryLearnerRecords` uses a `ConcurrentHashMap` so it stays safe if it is ever called outside the lock.
- Persistence is in memory by design for this slice. If a database is added, the same guarantee comes from one transaction per request that locks the offering row (`SELECT ... FOR UPDATE`) before reading the counts.
- Observability: every seat decision is logged at INFO with the offering code and learner id; `/actuator/health` is exposed.

## 9. Test strategy

| Level | Class | Purpose |
|-------|-------|---------|
| Domain | `OfferingRosterTest` | invariants of the roster in isolation |
| Rules | `EnrollmentServiceTest` | each acceptance criterion with readable scenarios |
| Property-style | `RosterInvariantsTest` | random request sequences from fixed seeds; invariants checked after every request; replayable |
| Concurrency | `EnrollmentConcurrencyTest` | 50 simultaneous enrollments into 5 seats, 30 duplicate requests, 10 simultaneous drops with FIFO checked |
| HTTP | `EnrollmentApiTest` | status codes, JSON, problem responses, health |

The build enforces 90% line coverage (`jacoco:check`); actual coverage is about 98%.

## 10. Trade-offs

| Choice | Reason | Cost |
|--------|--------|------|
| In-memory store | Allowed by the brief, keeps focus on rules | Lost on restart |
| One lock for the whole offering | Easy to reason about, correct | No parallelism, fine for one class |
| Skip-and-keep-place policy | Fair to learners and simple | Seat may sit open while all waiting are ineligible |
| Results instead of exceptions for business outcomes | Clear, testable outcomes | Slightly more types |
| Separate `OfferingRoster` | Invariants in one small class that is easy to test | One more class than a single service |
| Learner records via a `PUT` endpoint | The prerequisite rule needs data | Self-reported; replace with a real records service |
