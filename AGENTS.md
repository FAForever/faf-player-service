# AGENTS.md

Guidance for AI coding agents working in this repository. For the full architecture, messaging and configuration
reference, read [README.md](README.md). This file covers what you need to change code safely.

## What this is

`faf-player-service` is a Quarkus 4 / Java 25 service in the FAF backend. It tracks player state in memory (online
sessions, leaderboard ratings, avatars, country, clan, friends and foes), and talks to the lobby gateway and FAF clients
only through RabbitMQ: it consumes session state events and client `social`/`admin` commands, and publishes messages for
clients (welcome messages, batched `player_info` updates, notices), JSON schemas for its commands, and avatar updates.
Player data is read from and written to the FAF MariaDB database.

## Commands

Use the Gradle wrapper (`./gradlew` on POSIX, `.\gradlew.bat` on Windows).

| Task                                    | Command                                                                                                                                                    |
|:----------------------------------------|:-----------------------------------------------------------------------------------------------------------------------------------------------------------|
| Compile (runs Error Prone and NullAway) | `./gradlew compileJava compileTestJava`                                                                                                                    |
| Run all tests (needs Docker)            | `./gradlew test`                                                                                                                                           |
| Run tests without Docker                | `./gradlew test -PskipIntegrationTests` (leaves out the `integration`-tagged `@QuarkusTest`s)                                                              |
| Run one test class                      | `./gradlew test --tests 'com.faforever.server.player.PlayerTrackerTest'`                                                                                   |
| Full build (what CI runs, needs Docker) | `./gradlew build`                                                                                                                                          |
| Dev mode                                | `./gradlew quarkusDev` (profiles `dev,tiltservices`: needs MariaDB and RabbitMQ from the FAForever gitops-stack Tilt setup)                                |
| Dev mode with Dev Services              | `./gradlew quarkusDev -Dquarkus.profile=dev,devservices` (needs Docker; the database starts empty, so the schema version check fails until it is migrated) |

All tests are in `src/test`: `@QuarkusComponentTest`s that need no external services, and `@QuarkusTest` integration
tests (package `integration`, classes ending in `IntegrationTest`) that run the whole application against MariaDB and
RabbitMQ started by Quarkus Dev Services. `./gradlew test` and `./gradlew build` therefore need Docker, unless you pass
`-PskipIntegrationTests`, which excludes the JUnit tag `integration` set on `IntegrationTestBase`. The `quarkusDev`
profile default and the tag exclusion are set up in `build.gradle.kts`.
CI (`.github/workflows/build.yaml`) runs `./gradlew build` on JDK 25 (Temurin) for every push, PR and merge-queue run,
and on `main` and tags also builds and pushes the Docker image.

## Layout

All code is in `src/main/java/com/faforever/server/`:

- `player/`: `PlayerTracker` (the in-memory player and session state, session lifecycle, scheduled rating sync, session
  expiry and dirty-player batching), the `Player` model, `PlayerTrackerRepository` and DTOs.
- `social/`: `SocialMessageHandler` (friends/foes, avatar listing and selection) and its repository.
- `admin/`: `AdminMessageHandler` (broadcast, close lobby, close game, with permission checks) and its repository.
- `message/client/`: messages exchanged with clients (`LobbyMessage`, `ConnectionMessage`, `SocialMessage`,
  `AdminMessage`, and `dto/`). These are sealed hierarchies split into `Client` (inbound) and `Server` (outbound)
  subtypes.
- `message/service/`: messages exchanged with other services over RabbitMQ (`InboundLobbyMessage`,
  `OutboundLobbyMessage` with `OutboundTarget`, `PlayerSessionState`, `PlayerAvatarUpdate`, `LobbySchemaDetails`).
- `message/utility/`: `LobbySchemaRegistrar` (generates and publishes the command JSON schemas) and `JsonConverter`.
- `interceptor/message/`: SmallRye outgoing interceptors that set RabbitMQ metadata (persistence, reply-to, routing
  key),
  with reusable bases in `util/`.
- `interceptor/cdi/`: the MDC logging interceptor (`@MDCPopulated`).
- `domain/`: Hibernate entities mapped onto the existing FAF database schema.
- `flyway/`: `SchemaVersionVerifier`, which refuses to start when the database schema is older than
  `faf.minimum-database-version`.
- `geoip/`: `GeoIpService` (MaxMind GeoLite2 country lookup, reloaded periodically).
- `micrometer/`: tag resolvers for `@Timed`/`@Counted` metrics.
- `jackson/`: `JacksonCustomizer` (snake_case naming).
- `time/`: `ClockProducer`. Inject `Clock` instead of calling `Instant.now()` so tests can control time.
- `src/main/resources/application.yml`: all runtime config, RabbitMQ channel definitions and profiles.

Tests are in `src/test/java/com/faforever/server/`, in the same package as the class under test.

## Code conventions

- **Null safety is a compile error.** NullAway runs in JSpecify mode with `onlyNullMarked`, and `module-info.java` is
  `@NullMarked`, so all main code is non-null by default. Mark nullable fields, parameters and returns with
  `org.jspecify.annotations.Nullable` (for nested types: `Outer.@Nullable Inner`). Test code is only checked in packages
  that have a `package-info.java` with `@NullMarked` (like `integration`); add one to new test packages.
- **JPMS module.** The app is the named module `com.faforever.server.player`. If you add a dependency whose packages you
  use, add the matching `requires` to `src/main/java/module-info.java` or compilation fails.
- **Dependencies** go in `gradle/libs.versions.toml`, then `build.gradle.kts`. Leave out the version for anything the
  Quarkus BOM manages. Renovate handles version bumps.
- **Modern Java 25.** Use records, sealed types, pattern matching, unnamed variables (`_`) and virtual threads
  (`@RunOnVirtualThread` on message handlers). Write doc comments as Markdown `///` comments, not `/** */`.
- **Comments.** Keep them minimal. Don't restate what the code or a name already says. Comment to explain why: the
  reason behind complicated logic, or a library's behaviour that the code depends on and that isn't obvious from it.
- **Lombok.** Use `@Slf4j`. `lombok.config` renames the logger field to `LOG`, so log with `LOG.info(...)`.
- **CDI.** Prefer constructor injection and `final` fields. Use `@Produces` methods for shared objects (see
  `ClockProducer`).
- **Persistence.** Repositories are Jakarta Data interfaces (`@Repository`, implemented by `quarkus-data-processor`).
  The database schema belongs to [faf-db](https://github.com/FAForever/db) (`faforever/faf-db-migrations`); this
  service has no migrations and Hibernate must not manage the schema. If you need a newer schema, raise
  `faf.minimum-database-version`: `FafDbMigrationResource` migrates the test database with the
  `faforever/faf-db-migrations:v<version>` image for that setting, so the tests follow it.
- **Jackson 3** (`tools.jackson.*` packages, not `com.fasterxml.jackson.databind`; annotations are still
  `com.fasterxml.jackson.annotation`). The wire format is snake_case. Client message types are chosen by `@JsonTypeInfo`
  / `@JsonSubTypes` on the sealed hierarchies, and `LobbySchemaRegistrar` generates the published schemas from those
  same annotations. A new command in an existing hierarchy only needs its `@JsonSubTypes` entry to get a schema; a new
  hierarchy also has to be added to `LobbySchemaRegistrar`.
- **Configuration.** Settings are read with `@ConfigProperty`. Add new `faf.*` settings to `application.yml` with an
  environment variable and default (`${ENV_VAR:default}`), and document the variable in the README configuration
  table. Values that both the application's channels and the test channels use go under `reference.faf.*`: the
  exchange names (`reference.faf.lobby-exchange` and `reference.faf.client-exchange`, which can still be set with
  environment variables) and the routing keys (`reference.faf.routing-key.*`).
- **Metrics.** Meter names use the `faf.` prefix (for example `faf.players` with a `state` tag, `faf.request` with a
  `type` tag).

## Testing conventions

- For a single bean, use `@QuarkusComponentTest` with `@InjectMock` for collaborators and `@TestConfigProperty` for
  config. Provide a fixed `Clock` with a `@Produces` method in the test when time matters.
- For behaviour across RabbitMQ and the database, write a `@QuarkusTest` in the `integration` package. These run with
  the
  `test,devservices` profiles (`quarkus.test.profile`), so Dev Services start MariaDB and RabbitMQ, and
  `FafDbMigrationResource` runs the FAF database migrations against that MariaDB once. Annotate each class with
  `@WithTestResource(FafDbMigrationResource.class)` and extend `IntegrationTestBase`, so Quarkus
  starts once for all of them. Before each test, `IntegrationTestBase` loads
  `src/test/resources/db/integration-test-data.sql`
  (the minimum the tests need: three players, a clan, two avatars, a friend and a foe, a rating, and the moderator group
  with the admin permissions, with fixed IDs listed at the top of the script; keep it minimal), and after each test
  `integration-test-cleanup.sql` empties those tables again, so every test starts from
  the same data, whatever the test or the application changed. Both run through `TestDatabase` on the application's
  datasource (`allowMultiQueries` is on in the `%test` profile, so each script runs as one statement). When the test
  data
  covers a new table, add it to the cleanup script. Drive the app from the outside with the injected
  `RabbitMQTestClient`, which plays the lobby gateway and other
  services. That bean has its own SmallRye channels (`@Incoming` methods and `Emitter`s), configured in the `%test`
  profile of `application.yml`: one outgoing channel per exchange, and one incoming channel per exchange bound with `#`
  that records every message on it. Pick the expected message by routing key (`lobbyMessages().next(...)`,
  `clientMessages().next(...)`). It clears what it received before each test. `IntegrationTestBase` has the helpers:
  `connect`/`connectExisting`/`disconnect` for player sessions, `inbound(...)` to build a client message as the gateway
  forwards it, `nextOutbound(forSession/forPlayer/forAll, command)` to pick a message for clients,
  `testDatabase.exists(EntityClass.class, restriction)`
  to check what the application wrote (one call per row, with a Jakarta Data restriction built from the generated
  `_Entity` metamodel that names the expected values), and `eventually()` (Awaitility) to wait for asynchronous effects
  instead of
  sleeping. The online players live in `PlayerTracker`'s memory for the whole run, so always open sessions through
  `connect` (unique session IDs; the base class ends them and sends the pending `player_info` update after the test).
  `PlayerTrackerTestAccess` (test sources, package `player`) exposes `PlayerTracker`'s state and its dirty player update
  to the integration tests. The tests are split into `MessageRoutingIntegrationTest` (exchanges, routing keys and
  message
  properties), one class per handler with the happy path of each message, and `ServiceContractIntegrationTest`, which
  pins the exact JSON exchanged with the other services (outbound envelope, avatar updates, schema details, session
  states); when it fails, another service would see the change. The contract with clients, the published JSON schemas,
  is checked in `LobbySchemaRegistrarTest`: client messages against the inbound schemas, and the application's own
  message types, serialized with its `JsonMapper`, against the outbound schemas. Add a case there for a new or changed
  message. Client messages the integration tests send are defined once in the `ClientMessageCase` enum and sent with
  `send(...)`.
- The scheduler is disabled in the `%test` profile. Call the scheduled methods (`sendUpdateForDirtyPlayers`,
  `removeExpiredSessions`, `updatePlayerLeaderboardRatings`) directly when a test needs them; integration tests go
  through `PlayerTrackerTestAccess`, and add to it what they need.
- Database and RabbitMQ connection settings live under `%prod,tiltservices` in `application.yml`. Don't move them to the
  base config or `%dev`: Dev Services only start when they are unset.
- Use JUnit 5, Mockito, Hamcrest and JSONAssert. The Mockito inline agent is attached by `build.gradle.kts`.
- Serialization changes must keep `ClientMessageSerializationTest` passing. It pins the client wire format.

## Things to keep in sync

- **RabbitMQ channels:** `application.yml` is the source of truth for exchanges, queues and routing keys. Exchange
  names (`reference.faf.lobby-exchange`, `reference.faf.client-exchange`), routing keys and binding patterns
  (`reference.faf.routing-key`) are defined once under `reference.faf` and referenced by both the application's
  channels and the test channels, so change them there. The integration tests assert the literal routing keys, as the
  other services see them. Keep the README's
  exchange description, inbound/outbound channel tables, profiles table and environment variable table in sync with it
  in the same change.
- **Behaviour changes:** update the relevant README section (session synchronization, batching, schema registration,
  social, avatar, admin features) in the same change.
- **Client messages:** when you add or change a message type, update `ClientMessageSerializationTest` and the README's
  feature description.

## Git

- Work on a branch, not `main`. Commit messages are short imperative sentences (for example "Centralize exchange
  names").
- Before committing, run `./gradlew build` and make sure it passes. It includes static analysis.
