package com.frontline.tickets.web;

import com.frontline.tickets.exception.IdempotencyKeyReusedException;
import com.frontline.tickets.web.GlobalExceptionHandler.ApiError;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

// The safety net: an unexpected failure becomes a plain 500 in the API's error shape.
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void anUnexpectedErrorBecomesA500WithoutInternalDetails() {
        ResponseEntity<ApiError> response = handler.unexpected(new IllegalStateException("database password is wrong"));

        ApiError body = response.getBody();
        assertEquals(500, response.getStatusCode().value());
        assertEquals(500, body.status());
        assertEquals("Internal Server Error", body.error());
        assertFalse(body.message().contains("password"), "internal details are not sent to the client");
    }

    @Test
    void aReusedKeyBecomes422() {
        ResponseEntity<ApiError> response = handler.keyReused(new IdempotencyKeyReusedException("reused"));

        assertEquals(422, response.getStatusCode().value());
        assertEquals("reused", response.getBody().message());
    }
}
