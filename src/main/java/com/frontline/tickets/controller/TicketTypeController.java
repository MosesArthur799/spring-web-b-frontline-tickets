package com.frontline.tickets.controller;

import com.frontline.tickets.dto.TicketTypeRequest;
import com.frontline.tickets.dto.TicketTypeResponse;
import com.frontline.tickets.service.TicketTypeService;
import com.frontline.tickets.web.StaffAccess;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping(value = "/api/events/{eventId}/ticket-types", produces = MediaType.APPLICATION_JSON_VALUE)
public class TicketTypeController {

    private final TicketTypeService service;
    private final StaffAccess staffAccess;

    public TicketTypeController(TicketTypeService service, StaffAccess staffAccess) {
        this.service = service;
        this.staffAccess = staffAccess;
    }

    @GetMapping
    public List<TicketTypeResponse> list(@PathVariable Long eventId) {
        return service.listForEvent(eventId);
    }

    @GetMapping("/{id}")
    public TicketTypeResponse get(@PathVariable Long eventId, @PathVariable Long id) {
        return service.get(eventId, id);
    }

    @PostMapping
    public ResponseEntity<TicketTypeResponse> create(@PathVariable Long eventId,
                                                     @Valid @RequestBody TicketTypeRequest request,
                                                     @RequestHeader(value = StaffAccess.HEADER, required = false) String staffToken) {
        staffAccess.requireStaffForAdmin(staffToken);
        TicketTypeResponse created = service.create(eventId, request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}").buildAndExpand(created.id()).toUri();
        return ResponseEntity.created(location).body(created);
    }

    @PutMapping("/{id}")
    public TicketTypeResponse update(@PathVariable Long eventId, @PathVariable Long id,
                                     @Valid @RequestBody TicketTypeRequest request,
                                     @RequestHeader(value = StaffAccess.HEADER, required = false) String staffToken) {
        staffAccess.requireStaffForAdmin(staffToken);
        return service.update(eventId, id, request);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long eventId, @PathVariable Long id,
                                       @RequestHeader(value = StaffAccess.HEADER, required = false) String staffToken) {
        staffAccess.requireStaffForAdmin(staffToken);
        service.delete(eventId, id);
        return ResponseEntity.noContent().build();
    }
}
