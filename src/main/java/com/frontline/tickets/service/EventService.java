package com.frontline.tickets.service;

import com.frontline.tickets.dto.EventRequest;
import com.frontline.tickets.dto.EventResponse;
import com.frontline.tickets.exception.NotFoundException;
import com.frontline.tickets.model.Event;
import com.frontline.tickets.repository.EventRepository;
import com.frontline.tickets.repository.TicketTypeRepository;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class EventService {

    private final EventRepository events;
    private final TicketTypeRepository ticketTypes;
    private final InventoryLock inventoryLock;

    public EventService(EventRepository events, TicketTypeRepository ticketTypes, InventoryLock inventoryLock) {
        this.events = events;
        this.ticketTypes = ticketTypes;
        this.inventoryLock = inventoryLock;
    }

    public List<EventResponse> list() {
        return events.findAll().stream().map(EventService::toResponse).toList();
    }

    public EventResponse get(Long id) {
        return toResponse(find(id));
    }

    public EventResponse create(EventRequest r) {
        return toResponse(events.save(new Event(null, r.name(), r.venue(), r.startsAt())));
    }

    public EventResponse update(Long id, EventRequest r) {
        find(id);
        return toResponse(events.save(new Event(id, r.name(), r.venue(), r.startsAt())));
    }

    /**
     * Deletes the event and its ticket types; their claims are kept (they are receipts). Uses the
     * claim lock, so an event cannot disappear in the middle of a claim (see InventoryLock).
     */
    public void delete(Long id) {
        // Shared with ClaimService; it protects one running copy of the app only (one JVM).
        synchronized (inventoryLock) {
            find(id);
            ticketTypes.deleteByEventId(id);
            events.deleteById(id);
        }
    }

    private Event find(Long id) {
        return events.findById(id).orElseThrow(() -> new NotFoundException("Event " + id + " not found"));
    }

    static EventResponse toResponse(Event e) {
        return new EventResponse(e.getId(), e.getName(), e.getVenue(), e.getStartsAt());
    }
}
