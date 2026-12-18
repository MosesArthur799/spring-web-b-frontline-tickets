package com.frontline.tickets.controller;

import com.frontline.tickets.dto.EventRequest;
import com.frontline.tickets.dto.EventResponse;
import com.frontline.tickets.service.EventService;
import com.frontline.tickets.web.StaffAccess;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;

@RestController
@RequestMapping(value = "/api/events", produces = MediaType.APPLICATION_JSON_VALUE)
public class EventController {

    private final EventService service;
    private final StaffAccess staffAccess;

    public EventController(EventService service, StaffAccess staffAccess) {
        this.service = service;
        this.staffAccess = staffAccess;
    }

    @GetMapping
    public List<EventResponse> list() {
        return service.list();
    }

    @GetMapping("/{id}")
    public EventResponse get(@PathVariable Long id) {
        return service.get(id);
    }

    @PostMapping
    public ResponseEntity<EventResponse> create(@Valid @RequestBody EventRequest request,
                                                @RequestHeader(value = StaffAccess.HEADER, required = false) String staffToken) {
        staffAccess.requireStaffForAdmin(staffToken);
        EventResponse created = service.create(request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}").buildAndExpand(created.id()).toUri();
        return ResponseEntity.created(location).body(created);
    }

    @PutMapping("/{id}")
    public EventResponse update(@PathVariable Long id, @Valid @RequestBody EventRequest request,
                                @RequestHeader(value = StaffAccess.HEADER, required = false) String staffToken) {
        staffAccess.requireStaffForAdmin(staffToken);
        return service.update(id, request);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id,
                                       @RequestHeader(value = StaffAccess.HEADER, required = false) String staffToken) {
        staffAccess.requireStaffForAdmin(staffToken);
        service.delete(id);
        return ResponseEntity.noContent().build();
    }
}
