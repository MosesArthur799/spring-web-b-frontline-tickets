package com.frontline.tickets.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * capacity is an Integer (not int) so a missing capacity gets a clear "capacity: must not be null"
 * error instead of an unreadable-body error. Price has at most 2 decimals, because claims copy it
 * onto the receipt.
 */
public record TicketTypeRequest(
        @NotBlank @Size(max = 100) String name,
        @NotNull @DecimalMin("0.00") @Digits(integer = 8, fraction = 2) BigDecimal price,
        @NotNull @Min(1) @Max(100_000) Integer capacity) {
}
