package com.frontline.tickets.controller;

import com.frontline.tickets.dto.ClaimRequest;
import com.frontline.tickets.dto.ClaimResponse;
import com.frontline.tickets.service.ClaimService;
import com.frontline.tickets.service.ClaimService.ClaimResult;
import com.frontline.tickets.web.GlobalExceptionHandler.ApiError;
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
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;

/**
 * HTTP only: reads ids, the key header and the body, calls the service, and picks 201 or 200.
 * The header and the body are validated together, so a client sees every input problem in one 400.
 *
 * The @ApiResponse lines only describe the API in Swagger; they do not change behaviour.
 * Error responses point at ApiError, the shape every error really has.
 */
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
    @ApiResponse(responseCode = "409", description = "Ticket type sold out",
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
            @Pattern(regexp = ClaimService.UUID_REGEX, message = "Idempotency-Key must be a UUID")
            String idempotencyKey,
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
    @ApiResponse(responseCode = "200", description = "The claims, oldest first")
    @ApiResponse(responseCode = "404", description = "Event or ticket type not found (or deleted)",
            content = @Content(schema = @Schema(implementation = ApiError.class)))
    public List<ClaimResponse> claimHistory(@PathVariable Long eventId, @PathVariable Long ticketTypeId) {
        return service.history(eventId, ticketTypeId);
    }

    @GetMapping("/api/claims/{claimId}")
    @Operation(summary = "One claim, even if its event or ticket type was deleted")
    @ApiResponse(responseCode = "200", description = "The claim")
    @ApiResponse(responseCode = "404", description = "Claim not found",
            content = @Content(schema = @Schema(implementation = ApiError.class)))
    public ClaimResponse getClaim(@PathVariable Long claimId) {
        return service.get(claimId);
    }

    @GetMapping("/api/claims")
    @Operation(summary = "All claims for one buyer email, oldest first")
    @ApiResponse(responseCode = "200", description = "The buyer's claims (empty list if none)")
    @ApiResponse(responseCode = "400", description = "buyerEmail missing or blank",
            content = @Content(schema = @Schema(implementation = ApiError.class)))
    public List<ClaimResponse> findClaimsByBuyerEmail(@RequestParam @NotBlank String buyerEmail) {
        return service.findByBuyerEmail(buyerEmail);
    }

    @PostMapping("/api/claims/{claimId}/cancellation")
    @Operation(summary = "Cancel a claim (one-way; cancelling twice changes nothing)")
    @ApiResponse(responseCode = "200", description = "The claim, now CANCELLED")
    @ApiResponse(responseCode = "404", description = "Claim not found",
            content = @Content(schema = @Schema(implementation = ApiError.class)))
    public ClaimResponse cancelClaim(@PathVariable Long claimId) {
        return service.cancel(claimId);
    }
}
