package com.frontline.tickets.service;

import com.frontline.tickets.dto.ClaimRequest;
import com.frontline.tickets.dto.ClaimResponse;
import com.frontline.tickets.exception.IdempotencyKeyReusedException;
import com.frontline.tickets.exception.InvalidIdempotencyKeyException;
import com.frontline.tickets.exception.NotFoundException;
import com.frontline.tickets.exception.SoldOutException;
import com.frontline.tickets.model.Claim;
import com.frontline.tickets.model.ClaimStatus;
import com.frontline.tickets.model.Event;
import com.frontline.tickets.model.TicketType;
import com.frontline.tickets.repository.ClaimRepository;
import com.frontline.tickets.repository.EventRepository;
import com.frontline.tickets.repository.TicketTypeRepository;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * All the claim rules live here: the retry check, the 404 checks, the seat count, the copies made
 * onto the claim, and cancellation.
 *
 * claim() and cancel() are "synchronized": only one of them can run at a time. So two buyers can
 * never both take the last seat, and two copies of the same request can never make two claims.
 */
@Service
public class ClaimService {

    /** What a UUID looks like, for example 3f1c2a9e-7b4d-4e8a-9c1f-5d6e7a8b9c0d (either case). */
    public static final String UUID_REGEX =
            "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}";

    /** The result of a POST: the claim, and whether it was a replay (true) or a new claim (false). */
    public record ClaimResult(ClaimResponse claim, boolean replayed) {}

    private final ClaimRepository claimRepository;
    private final TicketTypeRepository ticketTypeRepository;
    private final EventRepository eventRepository;

    public ClaimService(ClaimRepository claimRepository, TicketTypeRepository ticketTypeRepository,
                        EventRepository eventRepository) {
        this.claimRepository = claimRepository;
        this.ticketTypeRepository = ticketTypeRepository;
        this.eventRepository = eventRepository;
    }

    /** Claim one ticket. Follows the order of checks in the design note, section 5. */
    public synchronized ClaimResult claim(Long eventId, Long ticketTypeId, String idempotencyKey,
                                          ClaimRequest request) {
        // 1. Clean up the input (the body was already validated by the controller).
        String key = cleanKey(idempotencyKey);
        String name = request.buyerName();
        String phone = cleanPhone(request.buyerPhone());
        String email = cleanEmail(request.buyerEmail());

        // 2. Seen this key before? Same request -> give back the stored claim; different request -> 422.
        Optional<Claim> existing = claimRepository.findByIdempotencyKey(key);
        if (existing.isPresent()) {
            Claim stored = existing.get();
            if (isSameRequest(stored, eventId, ticketTypeId, name, phone, email)) {
                return new ClaimResult(toResponse(stored), true);
            }
            throw new IdempotencyKeyReusedException(
                    "Idempotency-Key " + key + " was already used for a different request");
        }

        // 3. The event and ticket type must exist and belong together -> otherwise 404.
        Event event = findEvent(eventId);
        TicketType ticketType = findTicketType(eventId, ticketTypeId);

        // 4. Seats left = capacity - active claims. None left -> 409.
        int seatsTaken = claimRepository.countActiveByTicketTypeId(ticketTypeId);
        if (seatsTaken >= ticketType.getCapacity()) {
            throw new SoldOutException("Ticket type " + ticketTypeId + " is sold out");
        }

        // 5. Copy the names and price onto the claim, then save it with its key -> 201.
        Claim newClaim = new Claim(null, eventId, ticketTypeId,
                event.getName(), ticketType.getName(), ticketType.getPrice(),
                name, phone, email, ClaimStatus.ACTIVE, Instant.now(), null, key);
        Claim saved = claimRepository.save(newClaim);
        return new ClaimResult(toResponse(saved), false);
    }

    /** Claim history for one ticket type, oldest first. 404 if the event or ticket type is gone. */
    public List<ClaimResponse> history(Long eventId, Long ticketTypeId) {
        findEvent(eventId);
        findTicketType(eventId, ticketTypeId);
        return toResponses(claimRepository.findByTicketTypeId(ticketTypeId));
    }

    /** One claim by id; works even after its event or ticket type was deleted. */
    public ClaimResponse get(Long claimId) {
        return toResponse(findClaim(claimId));
    }

    /** All claims for one buyer, oldest first. */
    public List<ClaimResponse> findByBuyerEmail(String buyerEmail) {
        return toResponses(claimRepository.findByBuyerEmail(cleanEmail(buyerEmail)));
    }

    /** One-way cancellation. Cancelling twice changes nothing and keeps the first cancel time. */
    public synchronized ClaimResponse cancel(Long claimId) {
        Claim claim = findClaim(claimId);
        if (!claim.isActive()) {
            return toResponse(claim);
        }
        Claim cancelled = claim.withCancellation(Instant.now());
        return toResponse(claimRepository.save(cancelled));
    }

    // ---- lookups that throw 404 ----

    private Event findEvent(Long eventId) {
        Optional<Event> event = eventRepository.findById(eventId);
        if (event.isEmpty()) {
            throw new NotFoundException("Event " + eventId + " not found");
        }
        return event.get();
    }

    private TicketType findTicketType(Long eventId, Long ticketTypeId) {
        Optional<TicketType> ticketType = ticketTypeRepository.findById(ticketTypeId);
        if (ticketType.isEmpty() || !ticketType.get().getEventId().equals(eventId)) {
            throw new NotFoundException("Ticket type " + ticketTypeId + " not found for event " + eventId);
        }
        return ticketType.get();
    }

    private Claim findClaim(Long claimId) {
        Optional<Claim> claim = claimRepository.findById(claimId);
        if (claim.isEmpty()) {
            throw new NotFoundException("Claim " + claimId + " not found");
        }
        return claim.get();
    }

    // ---- the "same request" rule ----

    private static boolean isSameRequest(Claim stored, Long eventId, Long ticketTypeId,
                                         String name, String phone, String email) {
        return stored.getEventId().equals(eventId)
                && stored.getTicketTypeId().equals(ticketTypeId)
                && stored.getBuyerName().equalsIgnoreCase(name)
                && stored.getBuyerPhone().equals(phone)
                && stored.getBuyerEmail().equals(email);
    }

    // ---- clean-up of input ----

    /** The key must be a UUID. It is stored in lowercase, so upper and lower case count as the same key. */
    static String cleanKey(String key) {
        if (key == null || key.isBlank()) {
            throw new InvalidIdempotencyKeyException("Idempotency-Key header is required");
        }
        String trimmed = key.trim();
        if (!trimmed.matches(UUID_REGEX)) {
            throw new InvalidIdempotencyKeyException("Idempotency-Key must be a UUID");
        }
        return trimmed.toLowerCase();
    }

    /** Digits only: "+233241234567" becomes "233241234567". */
    static String cleanPhone(String phone) {
        if (phone.startsWith("+")) {
            return phone.substring(1);
        }
        return phone;
    }

    static String cleanEmail(String email) {
        return email.trim().toLowerCase();
    }

    // ---- model -> DTO ----

    static ClaimResponse toResponse(Claim c) {
        return new ClaimResponse(c.getId(), c.getEventId(), c.getTicketTypeId(),
                c.getEventName(), c.getTicketTypeName(), c.getPrice(),
                c.getBuyerName(), c.getBuyerPhone(), c.getBuyerEmail(),
                c.getStatus(), c.getClaimedAt(), c.getCancelledAt());
    }

    private static List<ClaimResponse> toResponses(List<Claim> claims) {
        List<ClaimResponse> responses = new ArrayList<>();
        for (Claim claim : claims) {
            responses.add(toResponse(claim));
        }
        return responses;
    }
}
