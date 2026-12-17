# API Design Note: Claim a Ticket

Design check-in for the claim-a-ticket feature, written **before** any code changes.

## 1. Resource model

There are three things, and each one sits inside the one before it:

![Resource model: an Event has many Ticket types, and a Ticket type has many Claims](resource-model.png)

| Thing | What it is in real life | Example | In the project? |
|---|---|---|---|
| **Event** | The show | "Highlife Night" at Accra Arena | Already exists |
| **Ticket type** | A kind of ticket for that show, with its own price and number of seats | "Early bird": price 100.00, 50 seats | Already exists |
| **Claim** | One ticket given to one buyer | Ama got 1 Early bird ticket | **New: this feature** |

**Why the new resource is called "Claim":** it uses the business's own words ("claim-a-ticket feature", "claim history"), and it avoids confusion with the existing **ticket types**.

**Why claims belong to a ticket type, not the event:** the number of seats is stored on the ticket type, so "sold out" is checked per kind of ticket. Early bird can be sold out while General admission still has seats.

**Tiers that are coming (Standard, VIP):** each tier is simply another ticket type with its own price and seats. The claim feature needs **no change** when they arrive.

**Claims are never deleted, and their details are never edited.** Like a receipt book, we only add new entries, so a disputed purchase can always be reconstructed. (The planned cancellation in section 7 is recorded *alongside* the claim, with its own time; it does not erase anything.)

## 2. Endpoints (all new; existing endpoints are unchanged)

| Verb | URI | Purpose |
|---|---|---|
| POST | `/api/events/{eventId}/ticket-types/{ticketTypeId}/claims` | Claim one ticket |
| GET | `/api/events/{eventId}/ticket-types/{ticketTypeId}/claims` | Claim history for that ticket type, oldest first |
| GET | `/api/events/{eventId}/ticket-types/{ticketTypeId}/claims/{claimId}` | One claim (where the `Location` header points) |

Example: `POST /api/events/1/ticket-types/2/claims` means "give me one Early bird ticket for Highlife Night".

The POST and the history GET share the same URI; the verb decides the action (add vs list).

**No PUT and no DELETE on claims.** The founder needs the claim history kept so a disputed purchase can always be reconstructed. If a claim could be edited or deleted, that record could change or disappear.

*Alternative considered:* allowing updates while keeping every old version (an audit trail). Not chosen, because nothing in the brief needs a claim to be edited. The same idea is used for the planned improvement below (cancellation recorded as history, not a delete).

## 3. Request and response

**Request body (POST)**

| Field | Required | Rule | Why |
|---|---|---|---|
| `buyerName` | Yes | Not blank | To know who claimed the ticket |
| `buyerPhone` | Yes | Not blank; digits, optional leading `+` | To reach the buyer if something goes wrong |
| `buyerEmail` | Yes | Valid email; stored in lowercase | To identify the buyer (names are not unique) |

- The event and ticket type come from the URL, not the body.
- **One claim = one ticket = one seat.** A buyer who wants two tickets makes two claims.
- **The email is not unique.** One buyer may claim several tickets; blocking that would lose sales.
- The purchase reference used for retries is sent as a **header**, not in the body (see section 5).

**Response body (201 and 200)**

```json
{
  "id": 7,
  "eventId": 1,
  "ticketTypeId": 2,
  "buyerName": "Ama Mensah",
  "buyerPhone": "0241234567",
  "buyerEmail": "ama@example.com",
  "claimedAt": "2026-12-17T10:15:30Z"
}
```

- Request and response use **DTOs**; the internal `Claim` model never leaves the controller.
- Errors keep the API's existing error shape: `{ timestamp, status, error, message, fields }`.

## 4. Status codes

| Situation | Status | Reason |
|---|---|---|
| New claim issued | **201 Created** + `Location: …/claims/{claimId}` | A new resource was created; `Location` tells the client where it lives |
| Same request sent again (a retry with the same purchase reference) | **200 OK**, the original claim, the same `Location`, plus header `Idempotent-Replayed: true` | Nothing new was created; the client gets the result of the first request |
| Missing or badly formed purchase reference, or invalid body | **400 Bad Request**, with the failing fields listed | The client sent bad input |
| Event or ticket type not found, or the ticket type belongs to another event | **404 Not Found** | The target does not exist (same rule the existing ticket-type endpoints already use) |
| Ticket type sold out | **409 Conflict** | The request itself is valid, but it conflicts with the current state: no seats left. Not 400, because the client did nothing wrong |
| Same purchase reference sent with a **different** request (other buyer details or other ticket type) | **422 Unprocessable Content** | The reference was reused for a different purchase; refusing is safer than guessing which one is meant |
| GET a claim that does not exist | **404 Not Found** | |

## 5. Same request sent twice (retry safety)

**The problem:** on a slow network the buyer's browser may send the same purchase again. Without protection that creates two tickets for one purchase.

**The mechanism: a purchase reference in an `Idempotency-Key` header.**

- The client creates one unique key (a UUID) per purchase and sends it with the POST.
- If the browser retries, it sends the **same key** again.
- The server stores the key with the claim it created, so it can recognise a repeat.
- The key is **required**: a POST without it gets **400**.

**Key rules**

- **Format:** any non-blank text up to 64 characters; a UUID is recommended. Anything else gets **400**.
- **What counts as "the same request":** the same event, the same ticket type, and the same buyer name, phone and email (email compared in lowercase). If any of these differ, it is a different request.
- **Scope:** one key belongs to one purchase across the whole API. The same key sent for a different ticket type counts as a different request, so it gets **422**.
- **How long it is kept:** the key is stored with its claim, and claims are never deleted, so the key is remembered for as long as the claim exists. (Stripe, by comparison, forgets keys after 24 hours.)

**Assumptions about the client (the website)**

- It creates **one new key per purchase**, never one key per buyer. A buyer's second purchase gets a new key.
- It re-sends the **same key only when retrying** that same purchase.
- It keeps the key until it gets a final answer (for example in session storage), so a page refresh does not create a new key.

**Order of checks for every POST**

1. Check the header and body are valid → otherwise **400**.
2. Look up the key:
   - seen before **with the same request** → return the stored claim, **200**. No new ticket, no seat used.
   - seen before **with a different request** → **422**.
3. Check the event and ticket type exist and belong together → otherwise **404**.
4. Count the active (not cancelled) claims for that ticket type. If it has reached the number of seats → **409**.
5. Save the new claim together with its key → **201** + `Location`.

**Exact state after a retry**

| | Claims stored | Seats used | Response |
|---|---|---|---|
| First request | 1 (id 7) | 1 | 201, claim 7 |
| Retry, same key | still 1 (id 7) | still 1 | 200, the same claim 7 |

- If the ticket type sells out between the first request and the retry, the retry still gets **200** with claim 7, because the buyer already owns that ticket.
- A request that failed (400, 404 or 409) stores nothing, so retrying it is treated as a brand-new request.

**Two requests at the same moment:** steps 2 to 5 run as one locked (`synchronized`) step in the service, so two buyers can never both take the last seat, and two copies of the same key can never create two claims. A second copy that arrives while the first is still being processed simply waits, then gets the **200** replay. (The IETF Idempotency-Key draft suggests **409** for "same key still in progress"; the lock means that case never reaches the client, so **409** in this API only ever means "sold out".)

**Why this mechanism**

- **Not PUT with a client-chosen claim id:** the server should give out ticket numbers, and POST is the natural verb for "issue me a ticket".
- **Not "one claim per email":** one buyer may genuinely want several tickets; blocking that would lose sales.
- An `Idempotency-Key` header is the common industry pattern for making a POST safe to retry (used by payment providers such as Stripe, and described in an IETF draft standard). Missing key → 400 and reused key with a different request → 422 follow that draft.
- **Replay status 200, not 201:** Stripe replays the original response, including its 201. This API returns **200** on a replay because nothing new was created by that request; the body, the `Location` and the `Idempotent-Replayed: true` header still tell the client it is the same claim.

## 6. Layers and REST principles

**Where the logic lives (controller → service → repository, constructor injection)**

| Layer | Job in this feature |
|---|---|
| `ClaimController` | HTTP only: read the path ids, the `Idempotency-Key` header and the validated body; call the service; turn the result into 201 or 200 with `Location` |
| `ClaimService` | **All the rules:** the key lookup (replay or 422), event and ticket type checks (404), the seat count (409), and the lock that makes them one step |
| `ClaimRepository` | Storage only: save a claim, find by id, find by key, list and count by ticket type |

The retry-safety and conflict logic is in the **service, not the controller**, as the brief requires.

**Stateless:** every request carries everything the server needs (the ids in the URL, the key in a header, the buyer in the body). The server keeps no session between requests; what makes a retry recognisable is the stored claim, not a memory of the client.

**Versioning:** the existing API has no version in its URLs (`/api/...`), and the website already depends on them. The new routes follow the same pattern instead of adding `/v1` to only part of the API. The change is purely additive (new routes only), so no new version is needed.

**Maturity:** Richardson level 2: resources with their own URIs, the right HTTP verbs, and meaningful status codes.

## 7. Impact on existing behaviour, and planned improvement

- No existing URI, request, response or status code changes. All 12 existing tests must keep passing.
- New error cases reuse the existing `GlobalExceptionHandler` and its error shape.
- **Planned improvement: cancel a claim** (`POST …/claims/{claimId}/cancellation`). A claim is never deleted; a cancellation is recorded with the time it happened, and the seat is freed for someone else (seats left = capacity − active claims). Cancelling twice changes nothing. Business value: unused seats can be resold, and every step stays traceable for disputes. Its exact design will be added to this note before it is built.


