package com.frontline.tickets.controller;

import com.frontline.tickets.dto.ClaimRequest;
import com.frontline.tickets.dto.ClaimResponse;
import com.frontline.tickets.service.ClaimService;
import com.frontline.tickets.service.ClaimService.ClaimResult;
import com.frontline.tickets.web.GlobalExceptionHandler.ApiError;
import com.frontline.tickets.web.StaffAccess;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;

/**
 * HTTP only: reads ids, headers and the body, checks who is asking, calls the service, and picks
 * the status code. The Idempotency-Key check lives here only (not in the service), so a client sees
 * every input problem, header and body together, in one 400.
 *
 * Staff only (401 without a valid X-Staff-Token): claim history, lookup by email, cancellation.
 * Everyone else sees buyer phones and emails masked.
 *
 * The @ApiResponse lines only describe the API in Swagger; they do not change behaviour.
 */
@RestController
@RequestMapping(produces = MediaType.APPLICATION_JSON_VALUE) // a non-JSON Accept gets 406 before anything is saved
@Tag(name = "Claims", description = "Claim a ticket, look claims up, and cancel them")
public class ClaimController {

    static final String IDEMPOTENCY_KEY = "Idempotency-Key";
    static final String REPLAYED = "Idempotent-Replayed";

    /** What a UUID looks like, for example 3f1c2a9e-7b4d-4e8a-9c1f-5d6e7a8b9c0d (either case). */
    static final String UUID_REGEX =
            "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}";

    private final ClaimService service;
    private final StaffAccess staffAccess;

    public ClaimController(ClaimService service, StaffAccess staffAccess) {
        this.service = service;
        this.staffAccess = staffAccess;
    }

    @PostMapping("/api/events/{eventId}/ticket-types/{ticketTypeId}/claims")
    @Operation(summary = "Claim one ticket",
            description = "Safe to retry: send the same Idempotency-Key and the same body to get the original claim back.")
    @ApiResponse(responseCode = "201", description = "Claim issued",
            headers = @Header(name = "Location", description = "Where the new claim lives: /api/claims/{id}"))
    @ApiResponse(responseCode = "200", description = "Replay of an earlier request with the same key; nothing new was created",
            headers = {
                    @Header(name = "Location", description = "Where the original claim lives: /api/claims/{id}"),
                    @Header(name = REPLAYED, description = "Always \"true\" on a replay")
            })
    @ApiResponse(responseCode = "400", description = "Missing or non-UUID Idempotency-Key, or invalid body (every failing field listed)",
            content = @Content(schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "404", description = "Event or ticket type not found, or they do not belong together",
            content = @Content(schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "409", description = "Ticket type sold out, or the event has already started",
            content = @Content(schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "422", description = "Idempotency-Key already used for a different request",
            content = @Content(schema = @Schema(implementation = ApiError.class)))
    public ResponseEntity<ClaimResponse> claim(
            @PathVariable Long eventId,
            @PathVariable Long ticketTypeId,
            @Parameter(in = ParameterIn.HEADER, required = true, description = "One UUID per purchase, re-sent unchanged on retry",
                    schema = @Schema(type = "string", format = "uuid"))
            @RequestHeader(value = IDEMPOTENCY_KEY, required = false)
            @NotBlank(message = "Idempotency-Key header is required")
            @Pattern(regexp = UUID_REGEX, message = "Idempotency-Key must be a UUID")
            String idempotencyKey,
            @Parameter(description = "Optional. Staff get the buyer's phone and email in full")
            @RequestHeader(value = StaffAccess.HEADER, required = false) String staffToken,
            @Valid @RequestBody ClaimRequest request) {
        ClaimResult result = service.claim(eventId, ticketTypeId, idempotencyKey, request);
        ClaimResponse body = forCaller(result.claim(), staffToken);
        URI location = ServletUriComponentsBuilder.fromCurrentContextPath()
                .path("/api/claims/{id}").buildAndExpand(body.id()).toUri();
        if (result.replayed()) {
            return ResponseEntity.ok().location(location).header(REPLAYED, "true").body(body);
        }
        return ResponseEntity.created(location).body(body);
    }

    @GetMapping("/api/events/{eventId}/ticket-types/{ticketTypeId}/claims")
    @Operation(summary = "Staff only: claim history for a ticket type, oldest first (cancelled claims included)")
    @ApiResponse(responseCode = "200", description = "The claims, oldest first, with full buyer details")
    @ApiResponse(responseCode = "401", description = "Missing or wrong X-Staff-Token",
            content = @Content(schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "404", description = "Event or ticket type not found (or deleted)",
            content = @Content(schema = @Schema(implementation = ApiError.class)))
    public List<ClaimResponse> claimHistory(
            @PathVariable Long eventId,
            @PathVariable Long ticketTypeId,
            @Parameter(description = "Staff token") @RequestHeader(value = StaffAccess.HEADER, required = false) String staffToken) {
        staffAccess.requireStaff(staffToken);
        return service.history(eventId, ticketTypeId);
    }

    @GetMapping("/api/claims/{claimId}")
    @Operation(summary = "One claim, even if its event or ticket type was deleted (phone and email masked unless staff)")
    @ApiResponse(responseCode = "200", description = "The claim")
    @ApiResponse(responseCode = "404", description = "Claim not found",
            content = @Content(schema = @Schema(implementation = ApiError.class)))
    public ClaimResponse getClaim(
            @PathVariable Long claimId,
            @Parameter(description = "Optional. Staff get the buyer's phone and email in full")
            @RequestHeader(value = StaffAccess.HEADER, required = false) String staffToken) {
        return forCaller(service.get(claimId), staffToken);
    }

    @GetMapping("/api/claims")
    @Operation(summary = "Staff only: all claims for one buyer email, oldest first")
    @ApiResponse(responseCode = "200", description = "The buyer's claims (empty list if none), with full buyer details")
    @ApiResponse(responseCode = "400", description = "buyerEmail missing or blank",
            content = @Content(schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "401", description = "Missing or wrong X-Staff-Token",
            content = @Content(schema = @Schema(implementation = ApiError.class)))
    public List<ClaimResponse> findClaimsByBuyerEmail(
            @RequestParam @NotBlank String buyerEmail,
            @Parameter(description = "Staff token") @RequestHeader(value = StaffAccess.HEADER, required = false) String staffToken) {
        staffAccess.requireStaff(staffToken);
        return service.findByBuyerEmail(buyerEmail);
    }

    @PostMapping("/api/claims/{claimId}/cancellation")
    @Operation(summary = "Staff only: cancel a claim (one-way; cancelling twice changes nothing)")
    @ApiResponse(responseCode = "200", description = "The claim, now CANCELLED")
    @ApiResponse(responseCode = "401", description = "Missing or wrong X-Staff-Token",
            content = @Content(schema = @Schema(implementation = ApiError.class)))
    @ApiResponse(responseCode = "404", description = "Claim not found",
            content = @Content(schema = @Schema(implementation = ApiError.class)))
    public ClaimResponse cancelClaim(
            @PathVariable Long claimId,
            @Parameter(description = "Staff token") @RequestHeader(value = StaffAccess.HEADER, required = false) String staffToken) {
        staffAccess.requireStaff(staffToken);
        return service.cancel(claimId);
    }

    /** Staff see the claim in full; everyone else gets the phone and email masked. */
    private ClaimResponse forCaller(ClaimResponse claim, String staffToken) {
        if (staffAccess.isStaff(staffToken)) {
            return claim;
        }
        return claim.masked();
    }
}
