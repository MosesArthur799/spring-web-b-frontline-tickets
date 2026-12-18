package com.frontline.tickets.web;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.info.Info;
import org.springframework.context.annotation.Configuration;

/** The title and description shown at the top of the Swagger page. Changes nothing else. */
@Configuration
@OpenAPIDefinition(info = @Info(
        title = "Frontline Tickets API",
        version = "1.0",
        description = "Events, ticket types, and claiming a ticket safely (retry-safe with an Idempotency-Key header)."))
public class OpenApiConfig {
}
