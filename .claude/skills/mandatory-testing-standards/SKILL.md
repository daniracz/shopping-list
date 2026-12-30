---
name: spring-boot-testing-standards
description: Enforces mandatory unit and service integration testing for the Spring Boot backend. Unit tests (JUnit 5, Mockito, AssertJ) go in backend/src/test (./gradlew test); service, repository and controller tests against real PostgreSQL go in backend/src/serviceTest, extend TestcontainersBase and run with ./gradlew serviceTest. Apply whenever creating, modifying, refactoring, or fixing application functionality.
---

# Spring Boot Testing Standards

## 1. Mandatory Testing Policy

Testing is a mandatory part of every development task.

Whenever creating, modifying, refactoring, or fixing application code, you MUST evaluate the testing requirements and create appropriate automated tests.

Never wait for the developer to explicitly request tests.

Never consider an implementation complete simply because the code compiles or the application starts successfully.

Every applicable change must have appropriate tests.

The application must have two primary testing layers:

1. Unit tests: Verify individual components and business logic in isolation.
2. Service integration tests: Verify actual application service functionality using a real PostgreSQL database provisioned through Testcontainers.

Both testing layers must be considered for every development task.

Follow the existing project's conventions wherever possible. Do not introduce duplicate frameworks or unnecessary dependencies.

## 2. Technology Standards

Use the following testing technologies unless the existing project has an established alternative:

| Technology | Purpose |
|---|---|
| JUnit 5 | Test framework |
| Mockito | Mocking dependencies in unit tests |
| AssertJ | Readable and expressive assertions |
| Spring Boot Test | Spring application testing |
| Spring Test | Application context and test configuration |
| Testcontainers | Containerized infrastructure |
| PostgreSQL Testcontainer | Real PostgreSQL database |
| Spring Data JPA | Repository and persistence testing, where applicable |

Use JUnit Jupiter rather than JUnit 4 for new tests.

Use the versions managed by the existing Spring Boot dependency management or an aligned Testcontainers BOM. Do not arbitrarily mix incompatible versions.

## 3. Dependency Configuration

Before introducing dependencies, inspect `backend/build.gradle`. It already provides everything required:

- `testImplementation`: the Spring Boot `*-test` starters (JUnit 5, Mockito, AssertJ, Spring Test, MockMvc,
  `@DataJpaTest`). The `serviceTest` source set inherits these.
- `serviceTestImplementation` only: `spring-boot-testcontainers`, `org.testcontainers:testcontainers-junit-jupiter`,
  `org.testcontainers:testcontainers-postgresql` (Testcontainers 2.x: `org.testcontainers.postgresql.PostgreSQLContainer`).
  Keep Testcontainers out of `testImplementation`, so unit tests cannot start a container by accident.

Versions come from Spring Boot's dependency management; do not pin them separately.

Do not introduce a second testing framework when the existing dependencies already provide the required functionality.

## 4. Unit Testing Requirements

Unit tests MUST be created for new or modified business logic.

Unit tests must be isolated from the Spring application context and external infrastructure wherever practical.

Use:

- JUnit 5 for test execution.
- Mockito for mocking collaborators.
- AssertJ for assertions.
- MockitoExtension for Mockito initialization.

Example:

```java
@ExtendWith(MockitoExtension.class)
class OrderServiceTest {

    @Mock
    private OrderRepository orderRepository;

    @Mock
    private CustomerRepository customerRepository;

    @InjectMocks
    private OrderService orderService;

    @Test
    void createOrder_shouldSaveOrder_whenCustomerExists() {
        // given
        var customer = new Customer();
        customer.setId(1L);

        var request = new CreateOrderRequest(1L);

        when(customerRepository.findById(1L))
                .thenReturn(Optional.of(customer));

        when(orderRepository.save(any(Order.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        // when
        var result = orderService.createOrder(request);

        // then
        assertThat(result).isNotNull();
        verify(orderRepository).save(any(Order.class));
    }
}
```

Adapt the example to the actual application classes and constructors. Never invent application APIs or assume fields that do not exist.

### Unit test coverage

Cover:

- Happy paths.
- Validation failures.
- Business rule violations.
- Missing entities.
- Invalid inputs.
- Null and empty values where applicable.
- Boundary conditions.
- Exception handling.
- Conditional execution paths.
- Different dependency responses.

### Mocking rules

1. Mock external collaborators when isolating the class under test.
2. Do not mock the class being tested.
3. Do not mock away the business logic being verified.
4. Do not use Mockito to simulate database behaviour in service integration tests.
5. Avoid unnecessary verification of internal implementation details.
6. Prefer assertions about observable behaviour and returned results.
7. Avoid excessive mocking that makes tests brittle.

## 5. Service Integration Testing Requirements

Service integration tests are mandatory for application functionality involving service-layer interactions with persistence.

These tests MUST use Testcontainers with a real PostgreSQL database.

The database must run as an actual PostgreSQL container.

The following are NOT acceptable substitutes:

- H2 in-memory database.
- Embedded databases.
- Mockito mocks of repositories.
- Fake repository implementations.
- Manually simulated database responses.

The objective is to verify that actual application functionality works against PostgreSQL.

### What service tests must verify

Examples include:

- Creating records through application services.
- Retrieving persisted records.
- Updating existing records.
- Deleting records.
- Complex repository queries.
- Filtering and pagination.
- Entity relationships.
- Cascading operations.
- Unique constraints.
- Foreign key constraints.
- Database-generated identifiers.
- Transactions and rollback behaviour.
- Database migrations.
- Persistence of calculated values.
- Data integrity.
- Behaviour when requested records do not exist.

### Service testing approach

Use `@SpringBootTest` when testing application service workflows that require the Spring application context.

Use the actual application service, actual repository implementations, and actual PostgreSQL database.

Do not mock repositories or persistence components in tests whose purpose is to verify database-backed service functionality.

Mock unrelated external systems only when necessary, such as third-party HTTP APIs, email services, or message brokers.

## 6. Testcontainers PostgreSQL Configuration

Every test that needs PostgreSQL lives in `src/serviceTest` and **extends the shared `TestcontainersBase`**
(`backend/src/serviceTest/java/com/shoppinglist/TestcontainersBase.java`). Do not declare a container, a
`@ServiceConnection` bean or datasource properties in individual test classes.

```java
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
```

A test class only adds its Spring test slice:

```java
@SpringBootTest
class OrderServiceIntegrationTest extends TestcontainersBase {

    @Autowired
    private OrderService orderService;

    @Test
    void createOrder_shouldPersistOrder() {
        // Arrange: create the required data with fresh random ids.
        // Act: execute the actual service method.
        // Assert: verify the returned result and the persisted database state.
    }
}
```

### PostgreSQL version

Use the version the application runs on: `infra/docker-compose.yml` uses Postgres 17, so the base class uses
`postgres:17-alpine`. Change both together.

### Connection configuration

The base class uses `@DynamicPropertySource`. Do not also add `@ServiceConnection` (or a
`@TestConfiguration` container bean): configure the connection in exactly one place.

### Container lifecycle

1. The container is a **singleton**: started once per test JVM in a static initializer, shared by every class.
2. Do **not** use `@Testcontainers` / `@Container` on it. JUnit's extension stops a `@Container` after each test
   class, while Spring's test context cache keeps the application context (and its datasource URL) for the next
   class, which then points at a stopped container.
3. Testcontainers' Ryuk sidecar removes the container when the JVM exits; no manual shutdown.
4. The database is **shared and never reset**. Never assume it is empty: create fresh users, households and
   lists with random UUIDs in each test and assert only on those (e.g. filter by your own ids, not `findAll()`).

## 7. Service Test Example

Service integration tests must verify actual application functionality, not simply whether a mocked dependency was called.

Example:

```java
@SpringBootTest
class OrderServiceIntegrationTest extends TestcontainersBase {

    @Autowired
    private OrderService orderService;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private CustomerRepository customerRepository;

    @Test
    void createOrder_shouldPersistOrder_whenCustomerExists() {
        // Arrange
        var customer = new Customer();
        customer.setName("Test Customer");

        var savedCustomer = customerRepository.save(customer);

        var request = new CreateOrderRequest(
                savedCustomer.getId()
        );

        // Act
        var result = orderService.createOrder(request);

        // Assert
        assertThat(result).isNotNull();

        var persistedOrder = orderRepository
                .findById(result.getId());

        assertThat(persistedOrder).isPresent();

        assertThat(persistedOrder.get().getCustomer().getId())
                .isEqualTo(savedCustomer.getId());
    }

    @Test
    void createOrder_shouldFail_whenCustomerDoesNotExist() {
        // Arrange
        var request = new CreateOrderRequest(999999L);

        // Act and Assert
        assertThatThrownBy(
                () -> orderService.createOrder(request)
        ).isInstanceOf(EntityNotFoundException.class);

        assertThat(orderRepository.findAll()).isEmpty();
    }
}
```

Adapt the exception type, constructors, entity fields, and service methods to the actual application.

These examples illustrate the testing approach, not APIs that must be introduced into the application.

### Important: Verify the database

When testing persistence:

- Verify that records actually exist in PostgreSQL.
- Verify that updated values are persisted.
- Verify that deleted records are absent.
- Verify relationships and foreign keys.
- Verify database constraints.
- Verify queries return the correct results.

Do not rely solely on the returned service response.

## 8. Repository Testing

Repository tests must also use Testcontainers with PostgreSQL: extend `TestcontainersBase` and use `@DataJpaTest`.
`@DataJpaTest` would otherwise try to replace the datasource with an embedded database, so always add
`@AutoConfigureTestDatabase(replace = Replace.NONE)`:

```java
@DataJpaTest
@AutoConfigureTestDatabase(replace = Replace.NONE)
class OrderRepositoryIntegrationTest extends TestcontainersBase {

    @Autowired
    private OrderRepository orderRepository;

    @Test
    void findByStatus_shouldReturnMatchingOrders() {
        // Arrange: persist test data (saveAndFlush, so DB defaults, triggers and constraints apply).
        // Act: execute the actual repository query.
        // Assert: verify the returned database records.
    }
}
```

In Spring Boot 4 the annotations are `org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest` and
`org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase`.

`@DataJpaTest` tests are transactional and rolled back after each test, which keeps the shared database clean.
Use `saveAndFlush` / `flush()` so the SQL actually runs before you assert.

Ensure repository tests verify actual SQL and database behaviour.

Do not replace repository integration tests with Mockito tests when testing query correctness.

## 9. Database Migrations

If the application uses Flyway or Liquibase:

1. Use the application's actual migration mechanism.
2. Do not manually recreate the database schema in integration tests.
3. Verify that migrations execute against a clean PostgreSQL container.
4. Verify that the resulting schema supports the application functionality.
5. Do not bypass migration failures by manually creating missing tables or columns.
6. Keep test database configuration aligned with the application's migration configuration.

The test database must represent the actual application schema.

## 10. Transaction and Test Data Management

Pay special attention to transaction behaviour.

Spring tests using `@Transactional` may automatically roll back transactions after execution.

This is useful for test isolation but can hide problems involving transaction commits, transaction boundaries, and data visibility.

Therefore:

- Use transactional rollback for ordinary isolation where appropriate.
- Avoid unnecessary shared test data.
- Do not assume a transactionally visible record has been committed.
- Use separate transactions or transaction templates when testing commit behaviour.
- Verify transaction propagation and rollback behaviour when those are part of the functionality.
- Do not use `@DirtiesContext` as a routine substitute for proper data cleanup.

Each test must be independently executable.

## 11. Testing Bug Fixes

Whenever fixing a bug:

1. Identify the root cause.
2. Create a regression test reproducing the problem.
3. Run the test and establish that it fails before the fix whenever practical.
4. Implement the fix.
5. Run the regression test again.
6. Run relevant existing tests.
7. Verify that the fix does not introduce regressions.

If a bug involves database persistence, queries, constraints, or transaction behaviour, the regression test must use Testcontainers and PostgreSQL.

Do not consider a database-related bug adequately tested using mocks alone.

## 12. Test Organization

The backend has two independent test source sets, each with its own Gradle task and coverage gate
(see `backend/build.gradle`). `test`, `check` and `build` never run the service tests; `serviceTest` only runs
when invoked explicitly. In GitHub Actions, CI runs `build`; `service-tests.yml` runs `serviceTest` after CI
passes on `main`, and Images requires both.

```text
backend/src/
 ├── main/java/com/shoppinglist/...
 ├── test/java/com/shoppinglist/...         unit tests: no Spring context, no Docker   -> ./gradlew test
 └── serviceTest/java/com/shoppinglist/...  everything that needs PostgreSQL           -> ./gradlew serviceTest
```

- **`src/test`**: pure unit tests only. JUnit 5 + `@ExtendWith(MockitoExtension.class)` + AssertJ (plus
  `MockRestServiceServer` for HTTP clients). Never `@SpringBootTest`, `@DataJpaTest`, `@WebMvcTest` or
  Testcontainers here: this task must stay fast and run without Docker. Controllers are unit-tested by calling
  their methods directly with mocked services; the WebSocket handler with mocked `WebSocketSession`s.
- **`src/serviceTest`**: every test that starts a Spring context with a database. Each class extends
  `TestcontainersBase`. Shared helpers for these tests (e.g. `TestUser`) live here too.
- Keep the package of the class under test (`com.shoppinglist.list` …), not `unit/` or `integration/`
  folders: the source set already says which layer a test is, and package-private entity methods stay reachable.

Naming:

`*Test` is always a unit test in `src/test`; `*IntegrationTest` is always in `src/serviceTest`. A class can have
both (same package, different source sets), so the names must differ:

- `ListServiceTest`, `ListControllerTest`, `LiveListHandlerTest` — unit tests (`src/test`).
- `ListServiceIntegrationTest` — service integration test, `@SpringBootTest` (`src/serviceTest`).
- `ItemRepositoryIntegrationTest` — repository test, `@DataJpaTest` (`src/serviceTest`).
- `ListControllerIntegrationTest`, `LiveListHandlerIntegrationTest` — MockMvc/WebSocket tests of the HTTP layer
  (validation, status codes, security), `@SpringBootTest` (`src/serviceTest`).

Service integration tests are **not** `@Transactional`: each service call commits on its own as in production,
and assertions read the committed rows back (`JdbcTemplate` or repositories). Use `@RecordApplicationEvents` to
check published domain events.

Do not create redundant test classes or duplicate coverage without a reason.

## 13. Test Coverage and Test Selection

Use the following guidelines:

| Application change | Unit test | PostgreSQL integration test |
|---|---|---|
| New business logic | Mandatory | When persistence is involved |
| New service method | Mandatory where logic exists | Mandatory when database-backed |
| Repository query | Where applicable | Mandatory |
| Entity relationships | Where applicable | Mandatory |
| Database migrations | Not normally applicable | Mandatory |
| Validation rules | Mandatory | When part of service workflows |
| Bug fix | Mandatory | When persistence or integration is involved |
| Refactoring | Required to preserve behaviour | When integration behaviour is affected |
| Controller changes | Where applicable | When application workflow integration is affected |

Every new service method must be evaluated for both unit and integration testing.

Do not create superficial tests simply to satisfy a checklist.

The objective is meaningful behavioural coverage.

## 14. Test Execution Requirements

After implementing changes:

1. Compile the affected application modules.
2. Run the new unit tests.
3. Run the new service integration tests.
4. Run the new repository integration tests where applicable.
5. Run relevant existing tests.
6. Resolve failures introduced by the changes.
7. Report any tests that cannot be executed.

In `backend/`:

```bash
./gradlew test          # unit tests (src/test) — fast, no Docker
./gradlew check         # unit tests + their JaCoCo gate (line coverage >= 90%); does NOT run service tests
./gradlew serviceTest   # service, repository and controller tests (src/serviceTest) + their own 90% gate — needs Docker
./gradlew serviceTest --tests '*ListServiceIntegrationTest'
```

Neither `test` nor `check`/`build` runs the service tests: they are costly and run only when `serviceTest` is
invoked explicitly. Before declaring a task done, run **both** `./gradlew check` and `./gradlew serviceTest`.

Each layer must keep **its own** line coverage at 90% or more:

- Unit gate (`check`): excludes only wiring classes with no logic to unit-test (`BackendApplication`,
  `SecurityConfig`, `WebSocketConfig`). New logic, including controllers, needs unit tests.
- Service gate (`serviceTest`): excludes only the Keycloak HTTP clients, which service tests mock as an
  external system.

Do not add exclusions to get a gate to pass; write the missing tests.

Docker must be available for Testcontainers execution.

If Docker is unavailable:

- Do not replace PostgreSQL with H2.
- Do not silently skip integration tests.
- Do not claim successful integration testing.
- Explain the environmental limitation.
- Still execute unit tests where possible.

## 15. Definition of Done

Before declaring any development task complete, verify:

- [ ] Unit tests have been considered and created for applicable business logic.
- [ ] Service integration tests have been considered and created for database-backed functionality.
- [ ] Testcontainers is used for PostgreSQL integration tests.
- [ ] Actual application services are exercised.
- [ ] Actual repositories and database operations are exercised.
- [ ] Happy paths and failure scenarios are covered.
- [ ] Database state is verified.
- [ ] Database migrations work where applicable.
- [ ] Test data is isolated.
- [ ] Regression tests are included for bug fixes.
- [ ] Relevant tests have been executed.
- [ ] Existing tests continue to pass.
- [ ] No test failures have been ignored or misrepresented.

If a testing layer is not applicable, explicitly explain why.

## 16. Final Development Report

Every completed development task must include a testing report.

Use this structure:

### Unit Tests
- Tests created or modified.
- Functionality covered.
- Number of tests executed.
- Execution result.

### Service Integration Tests
- Tests created or modified.
- PostgreSQL version used (`TestcontainersBase`).
- Testcontainers configuration.
- Application functionality covered.
- Database interactions verified.
- Execution result.

### Repository Tests
- Tests created or modified.
- Queries and persistence functionality covered.
- Execution result.

### Overall Result
- Build status.
- Unit test status.
- Integration test status.
- Existing regression test status.
- Any tests not executed and the reason.

Never claim that a test passed unless it was actually executed successfully.

Never consider the implementation fully tested when required integration tests remain unexecuted.

# Final Principle

The responsibility of implementing a feature includes proving that it works.

Unit tests prove that individual components behave correctly.

Service integration tests prove that actual application functionality works with PostgreSQL.

Both are essential parts of delivering production-quality Spring Boot applications.

