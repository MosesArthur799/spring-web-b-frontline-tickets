package com.frontline.tickets;

import org.junit.jupiter.api.Test;

import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;

// "Now" is read in the configured zone, not the server's own zone.
class ClockConfigTest {

    @Test
    void theClockUsesTheConfiguredZone() {
        assertEquals(ZoneId.of("Africa/Accra"), new ClockConfig().clock("Africa/Accra").getZone());
        assertEquals(ZoneId.of("Africa/Lagos"), new ClockConfig().clock("Africa/Lagos").getZone());
    }
}
