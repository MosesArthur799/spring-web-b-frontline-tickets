package com.frontline.tickets.service;

import com.frontline.tickets.dto.TicketTypeRequest;
import com.frontline.tickets.dto.TicketTypeResponse;
import com.frontline.tickets.exception.NotFoundException;
import com.frontline.tickets.model.TicketType;
import com.frontline.tickets.repository.EventRepository;
import com.frontline.tickets.repository.TicketTypeRepository;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class TicketTypeService {

    private final TicketTypeRepository ticketTypes;
    private final EventRepository events;
    private final InventoryLock inventoryLock;

    public TicketTypeService(TicketTypeRepository ticketTypes, EventRepository events, InventoryLock inventoryLock) {
        this.ticketTypes = ticketTypes;
        this.events = events;
        this.inventoryLock = inventoryLock;
    }

    public List<TicketTypeResponse> listForEvent(Long eventId) {
        requireEvent(eventId);
        return ticketTypes.findByEventId(eventId).stream().map(TicketTypeService::toResponse).toList();
    }

    public TicketTypeResponse get(Long eventId, Long id) {
        return toResponse(find(eventId, id));
    }

    public TicketTypeResponse create(Long eventId, TicketTypeRequest r) {
        requireEvent(eventId);
        return toResponse(ticketTypes.save(new TicketType(null, eventId, r.name(), r.price(), r.capacity())));
    }

    /**
     * Uses the claim lock, so the capacity cannot change in the middle of a seat count
     * (see InventoryLock). Cutting capacity below the active claims keeps them; new claims get 409.
     */
    public TicketTypeResponse update(Long eventId, Long id, TicketTypeRequest r) {
        // Shared with ClaimService; it protects one running copy of the app only (one JVM).
        synchronized (inventoryLock) {
            find(eventId, id);
            return toResponse(ticketTypes.save(new TicketType(id, eventId, r.name(), r.price(), r.capacity())));
        }
    }

    /** Uses the claim lock, so a ticket type cannot disappear in the middle of a claim. Its claims are kept. */
    public void delete(Long eventId, Long id) {
        // Shared with ClaimService; it protects one running copy of the app only (one JVM).
        synchronized (inventoryLock) {
            find(eventId, id);
            ticketTypes.deleteById(id);
        }
    }

    private TicketType find(Long eventId, Long id) {
        requireEvent(eventId);
        return ticketTypes.findById(id)
                .filter(t -> t.getEventId().equals(eventId))
                .orElseThrow(() -> new NotFoundException("Ticket type " + id + " not found for event " + eventId));
    }

    private void requireEvent(Long eventId) {
        if (!events.existsById(eventId)) {
            throw new NotFoundException("Event " + eventId + " not found");
        }
    }

    static TicketTypeResponse toResponse(TicketType t) {
        return new TicketTypeResponse(t.getId(), t.getEventId(), t.getName(), t.getPrice(), t.getCapacity());
    }
}
