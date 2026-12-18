package com.frontline.tickets.dto;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

// What a caller who is not staff sees.
class ClaimResponseTest {

    @Test
    void masksThePhoneToItsLastFourDigits() {
        assertEquals("********4567", ClaimResponse.maskPhone("233241234567"));
    }

    @Test
    void masksTheEmailToItsFirstLetterAndDomain() {
        assertEquals("a***@example.com", ClaimResponse.maskEmail("ama@example.com"));
    }

    @Test
    void masksTheNameToTheFirstNameAndInitials() {
        assertEquals("Ama M.", ClaimResponse.maskName("Ama Mensah"));
        assertEquals("Kofi", ClaimResponse.maskName("Kofi"));
        assertEquals("Esi A. B.", ClaimResponse.maskName("Esi  Ama Boateng"));
    }
}
