package com.frontline.tickets;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.time.ZoneId;

/**
 * The clock the services use for "now". Event start times (startsAt) are local times with no zone,
 * so "now" must be read in the events' own zone, not the server's. The zone is configured
 * (frontline.time-zone, default Africa/Accra), so a server set to another zone gives the same answer.
 * Tests replace this clock with a fixed one, so dates never go stale.
 */
@Configuration
public class ClockConfig {

    @Bean
    public Clock clock(@Value("${frontline.time-zone:Africa/Accra}") String timeZone) {
        return Clock.system(ZoneId.of(timeZone));
    }
}
