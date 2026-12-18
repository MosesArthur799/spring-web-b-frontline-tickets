package com.frontline.tickets.web;

import com.frontline.tickets.exception.IdempotencyKeyReusedException;
import com.frontline.tickets.exception.NotFoundException;
import com.frontline.tickets.exception.UnauthorizedException;
import com.frontline.tickets.web.GlobalExceptionHandler.ApiError;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.ResponseEntity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

// The safety net and the logging: errors become the API's error shape, and every one leaves a trace.
@ExtendWith(OutputCaptureExtension.class)
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void anUnexpectedErrorBecomesA500WithoutInternalDetailsAndIsLoggedWithItsCause(CapturedOutput output) {
        ResponseEntity<ApiError> response = handler.unexpected(new IllegalStateException("database password is wrong"));

        ApiError body = response.getBody();
        assertEquals(500, response.getStatusCode().value());
        assertEquals(500, body.status());
        assertEquals("Internal Server Error", body.error());
        assertFalse(body.message().contains("password"), "internal details are not sent to the client");

        assertTrue(output.getOut().contains("Unexpected error"), "the failure is logged");
        assertTrue(output.getOut().contains("IllegalStateException: database password is wrong"),
                "the cause is logged for us");
    }

    @Test
    void aReusedKeyBecomes422() {
        ResponseEntity<ApiError> response = handler.keyReused(new IdempotencyKeyReusedException("reused"));

        assertEquals(422, response.getStatusCode().value());
        assertEquals("reused", response.getBody().message());
    }

    @Test
    void aMissingStaffTokenBecomes401() {
        ResponseEntity<ApiError> response = handler.unauthorized(new UnauthorizedException("Staff only"));

        assertEquals(401, response.getStatusCode().value());
        assertEquals("Unauthorized", response.getBody().error());
    }

    @Test
    void aRefusedRequestIsLogged(CapturedOutput output) {
        handler.notFound(new NotFoundException("Claim 42 not found"));

        assertTrue(output.getOut().contains("Refused request: 404 Claim 42 not found"));
    }
}
