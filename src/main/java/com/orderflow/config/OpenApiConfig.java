package com.orderflow.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.servers.Server;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI orderFlowOpenApi(@Value("${server.port:8080}") final int port) {
        return new OpenAPI()
                .info(new Info()
                        .title("OrderFlow — Inventory & Order Management API")
                        .version("1.0.0")
                        .description("Production REST API for managing categories, inventory products, customers, and transactional orders with Redis caching and distributed rate limiting.")
                        .contact(new Contact().name("OrderFlow Engineering")))
                .servers(List.of(
                        new Server()
                                .url("http://localhost:" + port)
                                .description("Local Development Server")));
    }
}
