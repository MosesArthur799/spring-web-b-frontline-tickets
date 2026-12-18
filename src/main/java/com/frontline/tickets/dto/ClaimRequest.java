package com.frontline.tickets.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * What a buyer sends to claim one ticket. Surrounding spaces are trimmed as the request is read,
 * so the validation rules below check the trimmed values.
 */
public record ClaimRequest(
        @NotBlank @Size(max = 100) String buyerName,
        @NotBlank @Pattern(regexp = "\\+?[0-9]{9,15}",
                message = "must be an optional leading + followed by 9 to 15 digits") String buyerPhone,
        @NotBlank @Email(regexp = ".+@[^@]+\\.[^@]+", message = "must be a valid email, for example ama@example.com")
        String buyerEmail) {

    // Runs every time a ClaimRequest is created (when the JSON is read), before validation.
    public ClaimRequest {
        buyerName = trim(buyerName);
        buyerPhone = trim(buyerPhone);
        buyerEmail = trim(buyerEmail);
    }

    private static String trim(String value) {
        if (value == null) {
            return null;
        }
        return value.trim();
    }
}
