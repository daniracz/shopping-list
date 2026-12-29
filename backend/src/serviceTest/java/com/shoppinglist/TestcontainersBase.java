package com.shoppinglist;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Base class for every test that needs the database: a real PostgreSQL (same major version as
 * infra/docker-compose.yml) migrated by the application's own Flyway scripts.
 *
 * <p>The container is a singleton started once per test JVM, not a JUnit {@code @Container}: Spring caches
 * application contexts across test classes, and a per-class container would be stopped while a cached context
 * still points at its port. Testcontainers' Ryuk sidecar removes it when the JVM exits.
 *
 * <p>The database is shared, so tests must not assume it is empty: create fresh users, households and lists with
 * random ids per test (see {@link TestUser}) and assert on those.
 */
public abstract class TestcontainersBase {

	protected static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");

	static {
		postgres.start();
	}

	@DynamicPropertySource
	static void configureProperties(DynamicPropertyRegistry registry) {
		registry.add("spring.datasource.url", postgres::getJdbcUrl);
		registry.add("spring.datasource.username", postgres::getUsername);
		registry.add("spring.datasource.password", postgres::getPassword);
	}

}
