package edu.upb.optifacotry;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.postgresql.PostgreSQLContainer;

final class TestPostgres {
    private TestPostgres() { }

    static void configure(DynamicPropertyRegistry registry, String localUrlVariable,
                          PostgreSQLContainer container) {
        String localUrl = System.getenv(localUrlVariable);
        if (localUrl != null && !localUrl.isBlank()) {
            registry.add("spring.datasource.url", () -> localUrl);
            return;
        }
        container.start();
        registry.add("spring.datasource.url", container::getJdbcUrl);
        registry.add("spring.datasource.username", container::getUsername);
        registry.add("spring.datasource.password", container::getPassword);
    }
}
