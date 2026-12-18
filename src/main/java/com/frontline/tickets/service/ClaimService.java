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
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * All the claim rules live here: the retry check, the 404 checks, the seat count, the copies made
 * onto the claim, and cancellation. Creating and cancelling run under one lock so the seat count
 * and the key lookup are never read while another claim or cancellation is half done.
 */
@Service
public class ClaimService {

    private static final Pattern UUID_FORMAT =
            Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

    /** The result of a POST: the claim, and whether it was a replay of an earlier request. */
    public record ClaimResult(ClaimResponse claim, boolean replayed) {}

    private final ClaimRepository claimRepository;
    private final TicketTypeRepository ticketTypeRepository;
    private final EventRepository eventRepository;
    private final Object lock = new Object();

    public ClaimService(ClaimRepository claimRepository, TicketTypeRepository ticketTypeRepository,
                        EventRepository eventRepository) {
        this.claimRepository = claimRepository;
        this.ticketTypeRepository = ticketTypeRepository;
        this.eventRepository = eventRepository;
    }

    /** Claim one ticket. Follows the order of checks in the design note, section 5. */
    public ClaimResult claim(Long eventId, Long ticketTypeId, String idempotencyKey, ClaimRequest request) {
        // 1. Input checks (the body was already validated by the controller).
        String key = normaliseKey(idempotencyKey);
        String name = request.buyerName();
        String phone = normalisePhone(request.buyerPhone());
        String email = normaliseEmail(request.buyerEmail());

        synchronized (lock) {
            // 2. Seen this key before? Same request -> replay; different request -> 422.
            var existing = claimRepository.findByIdempotencyKey(key);
            if (existing.isPresent()) {
                Claim stored = existing.get();
                if (isSameRequest(stored, eventId, ticketTypeId, name, phone, email)) {
                    return new ClaimResult(toResponse(stored), true);
                }
                throw new IdempotencyKeyReusedException(
                        "Idempotency-Key " + key + " was already used for a different request");
            }

            // 3. The event and ticket type must exist and belong together.
            Event event = eventRepository.findById(eventId)
                    .orElseThrow(() -> new NotFoundException("Event " + eventId + " not found"));
            TicketType ticketType = findTicketType(eventId, ticketTypeId);

            // 4. Seats left = capacity - active claims.
            if (claimRepository.countActiveByTicketTypeId(ticketTypeId) >= ticketType.getCapacity()) {
                throw new SoldOutException("Ticket type " + ticketTypeId + " is sold out");
            }

            // 5. Copy the names and price, then save the claim with its key.
            Claim saved = claimRepository.save(new Claim(null, eventId, ticketTypeId,
                    event.getName(), ticketType.getName(), ticketType.getPrice(),
                    name, phone, email, ClaimStatus.ACTIVE, Instant.now(), null, key));
            return new ClaimResult(toResponse(saved), false);
        }
    }

    /** Claim history for one ticket type, oldest first. 404 if the event or ticket type is gone. */
    public List<ClaimResponse> history(Long eventId, Long ticketTypeId) {
        if (!eventRepository.existsById(eventId)) {
            throw new NotFoundException("Event " + eventId + " not found");
        }
        findTicketType(eventId, ticketTypeId);
        return claimRepository.findByTicketTypeId(ticketTypeId).stream().map(ClaimService::toResponse).toList();
    }

    /** One claim by id; works even after its event or ticket type was deleted. */
    public ClaimResponse get(Long claimId) {
        return toResponse(findClaim(claimId));
    }

    /** All claims for one buyer, oldest first. */
    public List<ClaimResponse> findByBuyerEmail(String buyerEmail) {
        return claimRepository.findByBuyerEmail(normaliseEmail(buyerEmail)).stream()
                .map(ClaimService::toResponse).toList();
    }

    /** One-way cancellation. Cancelling twice changes nothing and keeps the first cancel time. */
    public ClaimResponse cancel(Long claimId) {
        synchronized (lock) {
            Claim claim = findClaim(claimId);
            if (!claim.isActive()) {
                return toResponse(claim);
            }
            return toResponse(claimRepository.save(claim.cancelledAt(Instant.now())));
        }
    }

    private Claim findClaim(Long claimId) {
        return claimRepository.findById(claimId)
                .orElseThrow(() -> new NotFoundException("Claim " + claimId + " not found"));
    }

    private TicketType findTicketType(Long eventId, Long ticketTypeId) {
        return ticketTypeRepository.findById(ticketTypeId)
                .filter(t -> t.getEventId().equals(eventId))
                .orElseThrow(() -> new NotFoundException(
                        "Ticket type " + ticketTypeId + " not found for event " + eventId));
    }

    private static boolean isSameRequest(Claim stored, Long eventId, Long ticketTypeId,
                                         String name, String phone, String email) {
        return stored.getEventId().equals(eventId)
                && stored.getTicketTypeId().equals(ticketTypeId)
                && stored.getBuyerName().equalsIgnoreCase(name)
                && stored.getBuyerPhone().equals(phone)
                && stored.getBuyerEmail().equals(email);
    }

    /** The key must be a UUID; it is stored lowercased so case does not matter. */
    static String normaliseKey(String key) {
        if (key == null || key.isBlank()) {
            throw new InvalidIdempotencyKeyException("Idempotency-Key header is required");
        }
        String trimmed = key.strip();
        if (!UUID_FORMAT.matcher(trimmed).matches()) {
            throw new InvalidIdempotencyKeyException("Idempotency-Key must be a UUID");
        }
        return trimmed.toLowerCase(Locale.ROOT);
    }

    /** Digits only: "+233241234567" becomes "233241234567". */
    static String normalisePhone(String phone) {
        return phone.startsWith("+") ? phone.substring(1) : phone;
    }

    static String normaliseEmail(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }

    static ClaimResponse toResponse(Claim c) {
        return new ClaimResponse(c.getId(), c.getEventId(), c.getTicketTypeId(),
                c.getEventName(), c.getTicketTypeName(), c.getPrice(),
                c.getBuyerName(), c.getBuyerPhone(), c.getBuyerEmail(),
                c.getStatus(), c.getClaimedAt(), c.getCancelledAt());
    }
}
