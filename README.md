# Frontline Tickets: Events API

A layered Spring Boot API (Spring Boot 4.1, JDK 21) for Frontline Tickets. It already listed events and the ticket types on sale. This change adds the **claim-a-ticket** feature: a buyer claims one ticket, the claim is safe to retry when the network sends the same request twice, and the claim history is kept so a disputed purchase can always be reconstructed. Data is stored in memory.

> **Design first:** [docs/API-DESIGN.md](docs/API-DESIGN.md) was written and reviewed before the feature code. It holds the resource model, endpoints, status codes, the retry rules, known limits and the test plan. This README describes what was built and where to find it.

## 1. Deliverables map

| # | Brief deliverable | Where it is |
|---|---|---|
| 1 | Design note, agreed before coding | [docs/API-DESIGN.md](docs/API-DESIGN.md) |
| 2 | Claim feature across controller, service and repository, rules in the service | `ClaimController`, `ClaimService`, `ClaimRepository`; sections 4 and 5 below |
| 3 | DTOs with validation | `dto/ClaimRequest.java`, `dto/ClaimResponse.java`; section 7 |
| 4 | 400 (with field detail), 404 and 409 handling, plus 422 for key reuse | `exception/` package and `GlobalExceptionHandler`; section 7 |
| 5 | 201 Created with `Location` | `ClaimController.claim`; section 4 |
| 6 | OpenAPI description updated | Swagger annotations on `ClaimController` (errors documented with the `ApiError` shape, `Location` and `Idempotent-Replayed` headers) and the API title in `OpenApiConfig`, checked by a test; section 10 |
| 7 | Tests: happy path, each error path, a retry test, and a test note | `src/test/java/...`; section 8 |
| 8 | Design rationale, including the coming tiers | Sections 5 and 6 |
| 9 | One improvement | Claim cancellation; section 9 |

## 2. Business rules

- **One claim = one ticket = one seat.** A buyer who wants two tickets makes two claims.
- **Seats are per ticket type.** Seats left = capacity − active claims. When none are left, a claim gets **409**.
- **A claim is a receipt.** It copies the event name, ticket type name and price at the moment it is made, so later edits never change what the buyer paid.
- **Claims are never deleted or edited.** The only change is a one-way cancellation.
- **Every claim needs an `Idempotency-Key` header** (a UUID, one per purchase). Sending the same key with the same request returns the original claim instead of making a second one.
- **"The same request"** means the same event, ticket type, buyer name (ignoring case), phone (digits only, leading `+` removed) and email (lowercased). Surrounding spaces are trimmed.
- **Buyer emails are not unique.** One buyer may claim several tickets, each with its own key.

## 3. Project structure

New files are marked ★; changed starter files are marked ✎.

```
src/
├── main/java/com/frontline/tickets/
│   ├── controller/
│   │   ├── ClaimController.java          ★
│   │   ├── EventController.java
│   │   └── TicketTypeController.java
│   ├── dto/
│   │   ├── ClaimRequest.java             ★
│   │   ├── ClaimResponse.java            ★
│   │   ├── EventRequest.java / EventResponse.java
│   │   └── TicketTypeRequest.java / TicketTypeResponse.java
│   ├── exception/
│   │   ├── IdempotencyKeyReusedException.java   ★
│   │   ├── InvalidIdempotencyKeyException.java  ★
│   │   ├── NotFoundException.java
│   │   └── SoldOutException.java                ★
│   ├── model/
│   │   ├── Claim.java                    ★
│   │   ├── ClaimStatus.java              ★
│   │   ├── Event.java
│   │   └── TicketType.java
│   ├── repository/
│   │   ├── ClaimRepository.java          ★
│   │   ├── EventRepository.java
│   │   └── TicketTypeRepository.java
│   ├── service/
│   │   ├── ClaimService.java             ★
│   │   ├── EventService.java
│   │   └── TicketTypeService.java
│   ├── web/
│   │   ├── GlobalExceptionHandler.java   ✎
│   │   └── OpenApiConfig.java            ★
│   └── TicketsApiApplication.java
└── test/java/com/frontline/tickets/
    ├── ClaimApiTest.java                 ★
    ├── ClaimCancellationTest.java        ★
    ├── ClaimRetryTest.java               ★
    ├── EventApiTest.java
    ├── TicketTypeApiTest.java
    ├── repository/ClaimRepositoryTest.java          ★
    ├── service/ClaimServiceConcurrencyTest.java     ★
    ├── service/ClaimServiceTest.java                ★
    └── web/GlobalExceptionHandlerTest.java          ★
```

## 4. How a claim works

**Endpoints**

| Method | Path | What it does |
|---|---|---|
| POST | `/api/events/{eventId}/ticket-types/{ticketTypeId}/claims` | Claim one ticket |
| GET | `/api/events/{eventId}/ticket-types/{ticketTypeId}/claims` | Claim history for a ticket type, oldest first |
| GET | `/api/claims/{claimId}` | One claim (where `Location` points) |
| GET | `/api/claims?buyerEmail=...` | All claims for one buyer |
| POST | `/api/claims/{claimId}/cancellation` | Cancel a claim |

The existing event and ticket type endpoints are unchanged.

**The path of a POST**

1. `ClaimController` reads the path ids, the `Idempotency-Key` header and the body, and validates the header and body **together**: any problems come back in one 400 with every failing field listed.
2. `ClaimService.claim` checks the key again (so the rule holds for any caller) and normalises the phone and email for comparison.
3. `claim()` is a `synchronized` method, so only one claim (or cancellation) runs at a time:
   1. **Key lookup.** If the key was seen with the same request, the stored claim comes back as a replay. If it was seen with a different request → **422**.
   2. **404 checks.** The event and ticket type must exist and belong together.
   3. **Seat count.** Active claims ≥ capacity → **409**.
   4. **Save.** The names and price are copied onto a new `ACTIVE` claim, which is saved with its key.
4. The controller answers **201** with `Location: /api/claims/{id}` for a new claim, or **200** with the same `Location` and `Idempotent-Replayed: true` for a replay.

**Example**

```bash
KEY=$(uuidgen)   # one new UUID per purchase
curl -i -X POST http://localhost:8080/api/events/1/ticket-types/2/claims \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: $KEY" \
  -d '{"buyerName":"Ama Mensah","buyerPhone":"+233241234567","buyerEmail":"ama@example.com"}'
```

Sent twice with the same `$KEY`: the first answer is `201 Created`, the second is `200 OK` with the same claim id. Only one seat is used.

## 5. Key decisions and why

| Problem | Decision |
|---|---|
| A slow network can send the same purchase twice | `Idempotency-Key` header, one UUID per purchase. Same key + same request → 200 replay; same key + different request → 422. This is the pattern Stripe uses and an IETF draft describes. |
| Two buyers could take the last seat at the same moment | `claim()` and `cancel()` in `ClaimService` are `synchronized` methods: only one runs at a time, so the key lookup, the checks, the seat count and the save happen as one step. |
| Retry and conflict logic must not live in the controller | The controller only handles HTTP. All rules are in `ClaimService`; `ClaimRepository` only stores. |
| A ticket type's price or name can be changed by `PUT` | The claim copies the event name, ticket type name and price when it is made. |
| An event or ticket type can be deleted | Claims are kept and stay reachable at `/api/claims/{id}` and by buyer email. |
| Replay status | 200, not 201, because the replayed request created nothing. The same `Location` and `Idempotent-Replayed: true` tell the client it is the same claim. |
| No version prefix | The existing API has no `/v1`, and the change only adds routes, so nothing breaks. |

## 6. The coming tiers (Standard, VIP)

Each tier is just **another ticket type** with its own name, price and number of seats, created through the existing `POST /api/events/{eventId}/ticket-types`. The claim feature needs **no code change**:

- seats are counted per ticket type, so VIP can sell out while Standard still has seats;
- the claim copies the tier's name and price, so the receipt shows which tier was bought and for how much.

## 7. Validation and exception handling

Services throw exceptions; `GlobalExceptionHandler` turns **every** one into the API's error shape `{ timestamp, status, error, message, fields }`. Nothing leaves the API in another shape.

| Failure | Exception | Raised in | Status | Tested in |
|---|---|---|---|---|
| Bad body and/or bad key on a claim POST (blank name, bad phone, bad email, missing or non-UUID key) | `HandlerMethodValidationException` | `ClaimController` validation | 400, every failing field listed in one answer | `ClaimApiTest` |
| Bad body on the existing endpoints | `MethodArgumentNotValidException` (from `@Valid`) | Event and ticket type controllers | 400, each failing field listed | `TicketTypeApiTest` |
| Key missing or not a UUID when the service is called directly | `InvalidIdempotencyKeyException` | `ClaimService` | 400, field `Idempotency-Key` | `ClaimServiceTest` |
| `buyerEmail` parameter missing, or blank | `MissingServletRequestParameterException` / `HandlerMethodValidationException` | Spring | 400, field `buyerEmail` | `ClaimApiTest` |
| Id that is not a whole number (`/api/claims/abc`) | `MethodArgumentTypeMismatchException` | Spring | 400, field `claimId` | `ClaimApiTest` |
| Body missing or not JSON | `HttpMessageNotReadableException` | Spring | 400 | `ClaimApiTest` |
| Unknown event, unknown ticket type, ticket type of another event, unknown claim | `NotFoundException` | `ClaimService` | 404 | `ClaimApiTest`, `ClaimRetryTest`, `ClaimCancellationTest` |
| No seats left | `SoldOutException` | `ClaimService` | 409 | `ClaimApiTest`, `ClaimCancellationTest`, `ClaimServiceConcurrencyTest` |
| Key reused for a different request | `IdempotencyKeyReusedException` | `ClaimService` | 422 | `ClaimRetryTest`, `GlobalExceptionHandlerTest` |
| Wrong method, wrong content type, unknown path | `HttpRequestMethodNotSupportedException`, `HttpMediaTypeNotSupportedException`, `NoResourceFoundException` | Spring | 405 / 415 / 404, same shape | `ClaimApiTest` |
| Anything unexpected (a bug) | any other `Exception` | anywhere | 500, plain message, no internal details; logged with its cause | `GlobalExceptionHandlerTest` |

**Input rules** (`ClaimRequest`): surrounding spaces are trimmed as the request is read; `buyerName` not blank, at most 100 characters; `buyerPhone` an optional `+` then 9 to 15 digits; `buyerEmail` a valid email with a dot in the domain (`ama@x` is refused).

A request that fails stores nothing, so retrying it is treated as new.

## 8. Tests

**Results:** the last Maven run (JDK 21.0.12, 2026-12-18) recorded **60 tests, 0 failures, 0 errors, 0 skipped**.

| Test class | Tests | What it proves |
|---|---|---|
| `EventApiTest` | 5 | Original tests: event behaviour unchanged |
| `TicketTypeApiTest` | 7 | Original tests: ticket type behaviour unchanged |
| `ClaimApiTest` | 24 | 201 + `Location` and every response field; lookup by id, by email, and history; price and name kept after a ticket type edit; OpenAPI lists the claim endpoints; each 400 case, including a bad body and missing key reported together; 404 and 409 cases; 405 and 415 in the error shape; capacity cut below existing claims keeps them and refuses new ones |
| `ClaimRetryTest` | 8 | Same request twice → one claim; case and spaces cleaned before comparing; same key with another buyer or another ticket type → 422; retry after sold out, after a delete, and after a cancel all return the original claim; a failed request can be retried as new |
| `ClaimCancellationTest` | 5 | Cancel keeps the claim; cancelling twice changes nothing; 404 for a missing claim; cancelling frees a seat; cancel works after the ticket type is deleted |
| `ClaimServiceConcurrencyTest` | 2 | 20 threads with the same key → exactly 1 claim; 20 threads with different keys on 5 seats → exactly 5 claims and 15 sold out |
| `ClaimServiceTest` | 2 | The service refuses a missing or non-UUID key on its own; it stores the phone as digits and the email lowercased |
| `ClaimRepositoryTest` | 5 | Ids, lookups, oldest-first order, counting only active claims |
| `GlobalExceptionHandlerTest` | 2 | An unexpected error becomes a plain 500 without internal details; a reused key becomes 422 |

**Test note**

- API tests use MockMvc and start from fresh seed data each time (`@DirtiesContext`), so claim ids are predictable.
- The concurrency tests call the service directly (no web layer) and release all threads at once with a latch, so they really meet at the lock. Every wait has a timeout, so a deadlock fails the test instead of hanging the build.
- The 500 test logs an `ERROR ... Unexpected error` line on purpose; it is not a failure.
- Retry tests check the stored state afterwards (number of claims in the history), not only the status code.
- **Not measured:** code coverage (no JaCoCo in the build). **Not tested:** two running copies of the app, which the lock does not cover (design note, section 9).

## 9. The improvement: claim cancellation

`POST /api/claims/{claimId}/cancellation`, no body.

- The claim's status goes from `ACTIVE` to `CANCELLED` and `cancelledAt` is set. Nothing else changes and the claim is never deleted.
- The seat is freed for someone else.
- Cancelling twice returns the same claim unchanged (the first `cancelledAt` is kept).
- A late retry of the original purchase returns the claim still `CANCELLED`. It never brings it back. Buying again needs a new key.

**Why:** unused seats can be resold, and every step stays traceable for disputes.

## 10. Requirements and commands

Needs JDK 21 and Maven.

```bash
mvn test                 # runs all 60 tests
mvn spring-boot:run      # starts the API on http://localhost:8080
```

The API description is at `http://localhost:8080/swagger-ui.html` (JSON at `/v3/api-docs`).

## 11. Known limits

- **In memory:** every claim and key is lost on restart. A real deployment needs a database with a unique constraint on the key.
- **One running copy:** `synchronized` only protects one process.
- **No authentication:** the history and email lookup show buyers' details to anyone. They must be limited to staff before going live.
- **The lock does not cover the existing ticket type edits and deletes.** Accepted; see design note, section 5.
- **The key lookup scans every claim** on each POST. Fine at lab size; a database index on the key removes the cost.
