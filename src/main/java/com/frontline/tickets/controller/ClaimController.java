package com.frontline.tickets.controller;

import com.frontline.tickets.dto.ClaimRequest;
import com.frontline.tickets.dto.ClaimResponse;
import com.frontline.tickets.service.ClaimService;
import com.frontline.tickets.service.ClaimService.ClaimResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;

/** HTTP only: reads ids, the key header and the body, calls the service, and picks 201 or 200. */
@RestController
@Tag(name = "Claims", description = "Claim a ticket, look claims up, and cancel them")
public class ClaimController {

    static final String IDEMPOTENCY_KEY = "Idempotency-Key";
    static final String REPLAYED = "Idempotent-Replayed";

    private final ClaimService service;

    public ClaimController(ClaimService service) { this.service = service; }

    @PostMapping("/api/events/{eventId}/ticket-types/{ticketTypeId}/claims")
    @Operation(summary = "Claim one ticket",
            description = "Safe to retry: send the same Idempotency-Key and the same body to get the original claim back.")
    @ApiResponse(responseCode = "201", description = "Claim issued; Location points to /api/claims/{id}")
    @ApiResponse(responseCode = "200", description = "Replay of an earlier request with the same key (Idempotent-Replayed: true)")
    @ApiResponse(responseCode = "400", description = "Missing or non-UUID Idempotency-Key, or invalid body")
    @ApiResponse(responseCode = "404", description = "Event or ticket type not found, or they do not belong together")
    @ApiResponse(responseCode = "409", description = "Ticket type sold out")
    @ApiResponse(responseCode = "422", description = "Idempotency-Key already used for a different request")
    public ResponseEntity<ClaimResponse> claim(
            @PathVariable Long eventId,
            @PathVariable Long ticketTypeId,
            @Parameter(in = ParameterIn.HEADER, required = true, description = "One UUID per purchase, re-sent unchanged on retry",
                    schema = @Schema(type = "string", format = "uuid"))
            @RequestHeader(value = IDEMPOTENCY_KEY, required = false) String idempotencyKey,
            @Valid @RequestBody ClaimRequest request) {
        ClaimResult result = service.claim(eventId, ticketTypeId, idempotencyKey, request);
        URI location = ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/api/claims/{id}").buildAndExpand(result.claim().id()).toUri();
        if (result.replayed()) {
            return ResponseEntity.ok().location(location).header(REPLAYED, "true").body(result.claim());
        }
        return ResponseEntity.created(location).body(result.claim());
    }

    @GetMapping("/api/events/{eventId}/ticket-types/{ticketTypeId}/claims")
    @Operation(summary = "Claim history for a ticket type, oldest first (cancelled claims included)")
    public List<ClaimResponse> history(@PathVariable Long eventId, @PathVariable Long ticketTypeId) {
        return service.history(eventId, ticketTypeId);
    }

    @GetMapping("/api/claims/{claimId}")
    @Operation(summary = "One claim, even if its event or ticket type was deleted")
    public ClaimResponse get(@PathVariable Long claimId) {
        return service.get(claimId);
    }

    @GetMapping("/api/claims")
    @Operation(summary = "All claims for one buyer email, oldest first")
    public List<ClaimResponse> findByBuyer(@RequestParam String buyerEmail) {
        return service.findByBuyerEmail(buyerEmail);
    }

    @PostMapping("/api/claims/{claimId}/cancellation")
    @Operation(summary = "Cancel a claim (one-way; cancelling twice changes nothing)")
    @ApiResponse(responseCode = "200", description = "The claim, now CANCELLED")
    @ApiResponse(responseCode = "404", description = "Claim not found")
    public ClaimResponse cancel(@PathVariable Long claimId) {
        return service.cancel(claimId);
    }
}
