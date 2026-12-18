# API Design Note: Claim a Ticket

Design check-in for the claim-a-ticket feature, written **before** any feature code changes. Revised after review (snapshots, top-level lookup, cancellation, lock scope, exact matching rules, known limits, test plan), and again after the code review (staff-only access and masking, one shared lock, key index, logging).

## 1. Resource model

There are three things, and each one sits inside the one before it:

![Resource model: an Event has many Ticket types, and a Ticket type has many Claims](resource-model.png)

| Thing | What it is in real life | Example | In the project? |
|---|---|---|---|
| **Event** | The show | "Highlife Night" at Accra Arena | Already exists |
| **Ticket type** | A kind of ticket for that show, with its own price and number of seats | "Early bird": price 100.00, 50 seats | Already exists |
| **Claim** | One ticket given to one buyer | Ama got 1 Early bird ticket | **New: this feature** |

**Why the new resource is called "Claim":** it uses the business's own words ("claim-a-ticket feature", "claim history"), and it avoids confusion with the existing **ticket types**.

**Why claims are made under a ticket type, not the event:** the number of seats is stored on the ticket type, so "sold out" is checked per kind of ticket. Early bird can be sold out while General admission still has seats.

**Tiers that are coming (Standard, VIP):** each tier is simply another ticket type with its own price and seats. The claim feature needs **no change** when they arrive.

**A claim is a receipt: it copies what was bought.** The existing ticket type `PUT` can change a ticket type's name and price, and the event `PUT` can rename the event. So when a claim is made, it copies the **event name**, the **ticket type name** and the **price** at that moment, and keeps them forever. Years later the claim still shows what the buyer actually paid, which is what a price dispute needs.

**Claims are never deleted.** Their buyer details, copied names, price and claim time never change. The only change a claim can ever have is a **one-way cancellation** (section 7): its status goes from `ACTIVE` to `CANCELLED` once, with the time it happened, and it can never go back.

**What happens when an event or ticket type is deleted:** the existing `DELETE` endpoints keep working as they do today (this feature does not change them). The claims under it are **kept**, and still show the copied event name, ticket type name and price. They can no longer be reached through the nested history URI (that returns 404, because the parent is gone), but they are still reachable through the **top-level claim URIs** in section 2: by claim id, or by buyer email. New claims for a deleted ticket type get 404.

## 2. Endpoints (all new; existing endpoints are unchanged)

| Verb | URI | Purpose |
|---|---|---|
| POST | `/api/events/{eventId}/ticket-types/{ticketTypeId}/claims` | Claim one ticket |
| GET | `/api/events/{eventId}/ticket-types/{ticketTypeId}/claims` | **Staff only.** Claim history for that ticket type, oldest first by claim time (cancelled claims included) |
| GET | `/api/claims/{claimId}` | One claim, even if its event or ticket type was deleted. This is where `Location` points |
| GET | `/api/claims?buyerEmail={email}` | **Staff only.** All claims for one buyer, oldest first, so a disputed purchase can be found without knowing an id |
| POST | `/api/claims/{claimId}/cancellation` | **Staff only.** Cancel a claim (the improvement, section 7) |

Example: `POST /api/events/1/ticket-types/2/claims` means "give me one Early bird ticket for Highlife Night".

**Why two places:** a claim is *made* under its ticket type, because that is where the seats are. It is *looked up* at the top level, because a claim must stay reachable after its event or ticket type is deleted.

**No PUT and no DELETE on claims.** The founder needs the claim history kept so a disputed purchase can always be reconstructed. If a claim could be edited or deleted, that record could change or disappear. Cancellation is a separate, one-way action that keeps the claim.

**Who may see buyer details.** Staff send the `X-Staff-Token` header with the token set in `STAFF_TOKEN` (one shared secret, compared in constant time). Without a valid token the history, the email lookup and the cancellation answer **401**. Every other caller (the buyer included) sees the phone and email masked, for example `********4567` and `a***@example.com`; staff see them in full.

## 3. Request and response

**Request body (POST a claim)**

| Field | Required | Rule | Stored and compared as |
|---|---|---|---|
| `buyerName` | Yes | Not blank after trimming; at most 100 characters | Trimmed; compared **ignoring case** |
| `buyerPhone` | Yes | After trimming: an optional leading `+` followed by 9 to 15 digits, nothing else (no spaces or dashes) | The digits only, with the leading `+` removed. `+233241234567` is stored as `233241234567` |
| `buyerEmail` | Yes | A valid email after trimming, with a dot in the domain (`ama@x` is refused) | Trimmed and **lowercased** |

- The event and ticket type come from the URL, not the body.
- **One claim = one ticket = one seat.** A buyer who wants two tickets makes two claims.
- **The email is not unique.** One buyer may claim several tickets; blocking that would lose sales.
- Phone numbers are **not** converted between local and international forms: `0241234567` and `+233241234567` are different values.
- The purchase reference used for retries is sent as a **header**, not in the body (section 5).

**Response body (every claim endpoint)**

```json
{
  "id": 7,
  "eventId": 1,
  "ticketTypeId": 2,
  "eventName": "Highlife Night",
  "ticketTypeName": "Early bird",
  "price": 100.00,
  "buyerName": "Ama Mensah",
  "buyerPhone": "233241234567",
  "buyerEmail": "ama@example.com",
  "status": "ACTIVE",
  "claimedAt": "2026-12-17T10:15:30Z",
  "cancelledAt": null
}
```

- `eventName`, `ticketTypeName` and `price` are the copies made when the claim was created (section 1).
- `status` is `ACTIVE` or `CANCELLED`; `cancelledAt` is `null` until the claim is cancelled.
- Request and response use **DTOs**; the internal `Claim` model never leaves the service. The idempotency key is not returned.
- Errors keep the API's existing error shape: `{ timestamp, status, error, message, fields }`.

## 4. Status codes

**POST a claim**

| Situation | Status | Reason |
|---|---|---|
| New claim issued | **201 Created** + `Location: /api/claims/{claimId}` | A new resource was created; `Location` tells the client where it lives |
| Same request sent again with the same key | **200 OK**, the stored claim as it is now, the same `Location`, plus `Idempotent-Replayed: true` | Nothing new was created; the client gets the result of the first request |
| Missing key, key that is not a UUID, or invalid body | **400 Bad Request**, with **every** failing field listed in one answer (header and body together) | The client sent bad input; listing all problems at once saves a round trip |
| Event or ticket type not found, or the ticket type belongs to another event | **404 Not Found** | The target does not exist (same rule the existing ticket-type endpoints use) |
| Ticket type sold out, or the event has already started | **409 Conflict** | The request is valid, but no seats are left. Not 400, because the client did nothing wrong |
| Same key sent with a **different** request | **422 Unprocessable Content** | The key was reused for a different purchase; refusing is safer than guessing |
| `Accept` header that does not allow JSON | **406 Not Acceptable**, JSON body | Refused before the claim is made, so no seat is used |

**Other claim endpoints**

| Situation | Status |
|---|---|
| GET a claim by id that exists | **200** |
| GET a claim by id that does not exist | **404** |
| GET by buyer email | **200** with a list (empty if none) |
| GET by buyer email without the `buyerEmail` parameter, or with a blank one | **400** |
| A claim id that is not a whole number (for example `/api/claims/abc`) | **400**, field `claimId` |
| GET history when the event or ticket type does not exist (or was deleted) | **404** |
| Cancel an active claim | **200**, the claim with `status: CANCELLED` and `cancelledAt` set |
| Cancel a claim that is already cancelled | **200**, the claim unchanged (the first `cancelledAt` is kept) |
| Cancel a claim that does not exist | **404** |
| History, email lookup or cancel without a valid `X-Staff-Token` header | **401 Unauthorized** |

**Every error, on any endpoint, uses the same shape** `{ timestamp, status, error, message, fields }`. That includes Spring's own errors (405 wrong method, 415 wrong content type, 404 unknown path) and unexpected failures, which return a plain **500** with no internal details and are logged with their cause.

## 5. Same request sent twice (retry safety)

**The problem:** on a slow network the buyer's browser may send the same purchase again. Without protection that creates two tickets for one purchase.

**The mechanism: a purchase reference in an `Idempotency-Key` header.**

- The client creates one key per purchase and sends it with the POST.
- If the browser retries, it sends the **same key** again.
- The server stores the key with the claim it created, so it can recognise a repeat.
- The key is **required**: a POST without it gets **400**.

**Key rules**

- **Format:** the key **must be a UUID** (for example `3f1c2a9e-7b4d-4e8a-9c1f-5d6e7a8b9c0d`). Anything else gets **400**. It is stored in lowercase, so upper and lower case versions of the same UUID are the same key.
- **What counts as "the same request":** all of these match, after the clean-up in section 3:
  - the same event id and ticket type id
  - the same buyer name (trimmed, ignoring case)
  - the same phone (digits only, leading `+` removed)
  - the same email (trimmed, lowercased)

  If any of these differ, it is a different request.
- **Scope:** one key belongs to one purchase across the whole API. The same key sent for a different ticket type is a different request, so it gets **422**.
- **How long it is kept:** the key is stored with its claim, and claims are never deleted, so the key is remembered for as long as the claim exists. (Stripe, by comparison, forgets keys after 24 hours.)

**Assumptions about the client (the website)**

- It creates **one new key per purchase**, never one key per buyer. A buyer's second purchase gets a new key.
- It re-sends the **same key only when retrying** that same purchase.
- It keeps the key until it gets a final answer (for example in session storage), so a page refresh does not create a new key.

**Order of checks for every POST**

1. Check the header and body are valid → otherwise **400**.
2. Look up the key:
   - seen before **with the same request** → return the stored claim as it is now, **200**. No new claim, no seat used.
   - seen before **with a different request** → **422**.
3. Check the event and ticket type exist and belong together → otherwise **404**.
4. Count the **active** claims for that ticket type. If it has reached the number of seats → **409**.
5. Copy the event name, ticket type name and price, save the new claim with its key → **201** + `Location`.

**Exact state after a retry**

| | Claims stored | Seats used | Response |
|---|---|---|---|
| First request | 1 (id 7) | 1 | 201, claim 7 |
| Retry, same key | still 1 (id 7) | still 1 | 200, the same claim 7 |

- **Retry after the ticket type sold out:** **200** with claim 7, because step 2 comes before step 4 and the buyer already owns that ticket.
- **Retry after the event or ticket type was deleted:** **200** with claim 7, because step 2 comes before step 3. The claim still exists and its `Location` (`/api/claims/7`) still works.
- **Retry after the claim was cancelled:** **200** with claim 7 showing `status: CANCELLED`. A retry **never revives** a cancelled claim and never creates a new one. A buyer who wants a ticket again after cancelling must start a **new purchase with a new key**.
- A request that failed (400, 404, 409 or 422) stores nothing, so retrying it is treated as a brand-new request.

**Two requests at the same moment:** steps 2 to 5 run as one locked step (`synchronized (inventoryLock)`) in `ClaimService`, so two buyers can never both take the last seat, and two copies of the same key can never create two claims. A second copy that arrives while the first is still being processed simply waits, then gets the **200** replay. (The IETF Idempotency-Key draft suggests **409** for "same key still in progress"; the lock means that case never reaches the client, so **409** in this API only ever means "sold out".)

**What the lock covers, and what it does not:**

- **Covered:** creating a claim, cancelling a claim, editing or deleting a ticket type, and deleting an event. All of them use the same lock (`InventoryLock`), so a seat count is never read while the capacity is being changed or the ticket type is being removed.
- **If capacity is cut below the claims already made:** those claims stay valid, and every new claim gets **409** until enough are cancelled.
- **Not covered:** event name edits (claims copy the name when they are made, so nothing can go wrong), and a second running copy of the app (section 9).
- **The key is also unique in storage:** `ClaimRepository` keeps a key → claim id index that works like a database unique index. A second claim with the same key is refused (500, a bug, never a duplicate), and finding a claim by key is one lookup, not a scan.
- **Capacity cut below the claims already made** (for example 50 seats, 40 claims, then capacity changed to 30): the 40 claims **stay valid**, and **every new claim gets 409** until active claims fall below the new capacity (through cancellations).

**Why this mechanism**

- **Not PUT with a client-chosen claim id:** the server should give out ticket numbers, and POST is the natural verb for "issue me a ticket".
- **Not "one claim per email":** one buyer may genuinely want several tickets; blocking that would lose sales.
- An `Idempotency-Key` header is the common industry pattern for making a POST safe to retry (used by payment providers such as Stripe, and described in an IETF draft standard). Missing key → 400 and reused key with a different request → 422 follow that draft.
- **Replay status 200, not 201:** Stripe replays the original response, including its 201. This API returns **200** on a replay because nothing new was created by that request; the body, the `Location` and the `Idempotent-Replayed: true` header still tell the client it is the same claim.

## 6. Layers and REST principles

**Where the logic lives (controller → service → repository, constructor injection)**

| Layer | Job in this feature |
|---|---|
| `ClaimRequest` (DTO) | Trims surrounding spaces as the request is read, so validation checks the trimmed values |
| `ClaimController` | HTTP only: read the path ids, the `Idempotency-Key` header, the query parameter and the body; validate the header and body together; call the service; turn the result into 201 or 200 with `Location` |
| `ClaimService` | **All the rules:** normalising the phone and email for comparison, the key lookup (replay or 422), event and ticket type checks (404), the seat count (409), copying names and price, cancellation, and the lock that makes them one step. Logs every decision with the key, never with buyer details |
| `ClaimRepository` | Storage only: save a claim, find by id, find by key, find by buyer email, list and count by ticket type |

The retry-safety and conflict logic is in the **service, not the controller**, as the brief requires.

**Stateless:** every request carries everything the server needs (the ids in the URL, the key in a header, the buyer in the body). The server keeps no session between requests; what makes a retry recognisable is the stored claim, not a memory of the client.

**Versioning:** the existing API has no version in its URLs (`/api/...`), and the website already depends on them. The new routes follow the same pattern instead of adding `/v1` to only part of the API. The change is purely additive (new routes only), so no new version is needed.

**Maturity:** Richardson level 2: resources with their own URIs, the right HTTP verbs, and meaningful status codes.

## 7. Improvement: cancel a claim

**Endpoint:** `POST /api/claims/{claimId}/cancellation`, with no body.

**What it does:**

- The claim's `status` changes from `ACTIVE` to `CANCELLED`, and `cancelledAt` is set to the current time.
- Nothing else on the claim changes, and the claim is never deleted.
- The seat is freed: seats left = capacity − **active** claims.
- A cancelled claim can **never** become active again.

**Who:** staff only (`X-Staff-Token`, otherwise **401**); a buyer asks the box office, so nobody can cancel someone else's ticket by guessing an id.

**Status codes:** 200 with the cancelled claim; 200 with the claim unchanged if it was already cancelled (cancelling twice is safe); 401 without a valid staff token; 404 if the claim does not exist. It works even if the event or ticket type was deleted.

**Why POST to a `cancellation` sub-resource, not DELETE or PUT:** DELETE would suggest the claim disappears, and PUT would suggest any field can be edited. Neither is true. Posting a cancellation records one specific, one-way event.

**Business value:** unused seats can be resold, and every step stays traceable for disputes.

## 8. Impact on existing behaviour

- No existing URI, request, response or status code changes. All 12 existing tests must keep passing.
- New error cases (409, 422, and 400 for the key) reuse the existing `GlobalExceptionHandler` and its error shape.
- Ticket type `PUT`/`DELETE` and event `DELETE` now take the shared claim lock (`InventoryLock`). Their requests, responses and status codes are unchanged; they only wait for a claim in progress to finish.
- The handler also now gives the existing endpoints the same error shape for errors that used to come back empty (a non-numeric id, a wrong method, a wrong content type). The status codes stay the same.

## 9. Known limits

- **Data is in memory.** Every claim, and every stored key, is lost when the app restarts. A real deployment needs a database, with a unique constraint on the key.
- **The lock and the key index work for one running copy only.** With two copies behind a load balancer, two buyers could still take the last seat; that needs a database unique constraint on the key and a row lock or atomic update on the seat count.
- **Changing events and ticket types is open by default** (existing contract). `ADMIN_REQUIRES_STAFF=true` puts it behind the staff token.
- **Claim ids are sequential**, so they can be stepped through; non-staff see names, phones and emails masked, but a random public id would be safer.
- **The seat count reads every claim under the lock.** Fine in memory; a database count removes it.
- **Staff access is one shared token, not user accounts.** It is not tied to a person and must be replaced by real staff logins (for example OAuth with roles) before going live.
- **Buyer names are not masked**, only phones and emails.

## 10. Test plan

**Happy paths**

- POST a claim → 201, `Location: /api/claims/{id}`, body has the copied event name, ticket type name and price, and `status: ACTIVE`.
- GET by id, GET by buyer email, GET history → 200 with the claim.
- Change the ticket type's price with the existing PUT after a claim → the claim still shows the old price.

**Error paths**

- Missing key, key that is not a UUID, blank name, bad phone, bad email → 400 with field details.
- A bad body and a missing key together → one 400 listing both.
- A non-numeric claim id, a wrong method, a wrong content type → 400 / 405 / 415 in the error shape; an unexpected failure → 500 with no internal details.
- Unknown event, unknown ticket type, ticket type of another event → 404.
- Ticket type with 5 seats and 5 claims → 409.
- Same key with a different buyer → 422.
- GET a claim that does not exist; cancel a claim that does not exist → 404.

**Retry and concurrency**

- Same key sent twice → first 201, then 200 with the same id and `Idempotent-Replayed: true`; only 1 claim stored.
- **Many threads with the same key** at once → exactly 1 claim stored; all responses carry the same claim id.
- **Many threads with different keys on N seats** (for example 20 threads on the 5-seat Conference pass) → exactly N claims (5) and the rest get 409.
- **The same key for two ticket types** → first 201, second 422.
- **Retry after the ticket type sells out** → 200 with the original claim, not 409.
- **Retry after a delete** of the ticket type → 200 with the original claim; `GET /api/claims/{id}` still works.
- **Cancel followed by a late retry** → 200 with the claim still `CANCELLED`; no new claim; seat count unchanged.
- Cancel twice → both 200, `cancelledAt` unchanged. Cancel frees a seat: on a sold-out ticket type, cancel one claim, then a new key → 201.
- Capacity cut below claims made → existing claims still returned; new claim → 409.

**Existing tests:** all 12 still pass.

