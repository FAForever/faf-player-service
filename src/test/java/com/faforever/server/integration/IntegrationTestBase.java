package com.faforever.server.integration;

import com.faforever.server.player.PlayerRegistryTestAccess;
import jakarta.inject.Inject;
import org.awaitility.core.ConditionFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;

import static org.awaitility.Awaitility.await;

/// Tagged `integration`, so `./gradlew test -PskipIntegrationTests` can leave the integration tests out.
///
/// `PlayerTracker` keeps sessions in memory for the whole run, where the database cleanup can't reset them, so open
/// them with [#connect(int)] or [#connectExisting(int)]: the base class ends them after each test.
@Tag(IntegrationTestBase.TAG)
abstract class IntegrationTestBase {

    static final String TAG = "integration";

    static final String OUTBOUND = "outbound";

    static final String USER_AGENT = "faf-client";

    private static final AtomicLong SESSION_IDS = new AtomicLong(System.currentTimeMillis());

    @Inject
    RabbitMQTestClient rabbit;

    @Inject
    JsonMapper jsonMapper;

    @Inject
    TestDatabase testDatabase;

    @Inject
    PlayerRegistryTestAccess playerTracker;

    private final Map<Long, Integer> openSessions = new ConcurrentHashMap<>();

    @BeforeEach
    void setUp() {
        testDatabase.loadTestData();
        rabbit.clear();
    }

    @AfterEach
    void tearDown() throws InterruptedException {
        try {
            Map.copyOf(openSessions).forEach(this::disconnect);
            if (playerTracker.sendUpdateForDirtyPlayers()) {
                // Wait for the broadcast, so it can't arrive during the next test
                nextOutbound(forAll(), "player_info");
            }
        } finally {
            testDatabase.cleanUp();
        }
    }

    static ConditionFactory eventually() {
        return await().atMost(RabbitMQTestClient.TIMEOUT);
    }

    static long newSessionId() {
        return SESSION_IDS.incrementAndGet();
    }

    /// Also waits until the player is dirty: the application registers the session before it sends the welcome
    /// messages and marks the player, so a following `sendUpdateForDirtyPlayers()` could otherwise miss it.
    long connect(int playerId) {
        return connect(playerId, USER_AGENT);
    }

    long connect(int playerId, String userAgent) {
        long sessionId = openSession(playerId, "new", userAgent);
        eventually().until(() -> playerTracker.isDirty(playerId));
        return sessionId;
    }

    long connectExisting(int playerId) {
        return openSession(playerId, "existing", USER_AGENT);
    }

    private long openSession(int playerId, String state, String userAgent) {
        long sessionId = newSessionId();
        openSessions.put(sessionId, playerId);
        rabbit.publishToLobby("player.session.update", sessionState(playerId, sessionId, state, userAgent));
        eventually().until(() -> playerTracker.hasSession(sessionId));
        return sessionId;
    }

    void disconnect(long sessionId, int playerId) {
        rabbit.publishToLobby("player.session.update", sessionState(playerId, sessionId, "gone"));
        eventually().until(() -> !playerTracker.hasSession(sessionId));
        openSessions.remove(sessionId);
    }

    static String sessionState(int playerId, long sessionId, String state) {
        return sessionState(playerId, sessionId, state, USER_AGENT);
    }

    private static String sessionState(int playerId, long sessionId, String state, String userAgent) {
        String expiry = state.equals("gone") ? "" : """
                , "seconds_to_expiry": 300, "user_agent": {"agent": "%s", "version": "2.0"}""".formatted(userAgent);
        return """
               {
                   "player_id": %d,
                   "session_id": %d,
                   "ip_address": "127.0.0.1",
                   "state": {"@type": "%s"%s}
               }
               """.formatted(playerId, sessionId, state, expiry);
    }

    void send(ClientMessageCase message, long sessionId, int playerId) {
        rabbit.publishToClient(message.routingKey(), inbound(sessionId, playerId, message.json));
    }

    static String inbound(long sessionId, int playerId, String message) {
        return """
               {
                   "session_id": %d,
                   "player_id": %d,
                   "message": %s
               }
               """.formatted(sessionId, playerId, message);
    }

    /// Discards the messages before the match.
    JsonNode nextOutbound(Predicate<JsonNode> target, String command) throws InterruptedException {
        return json(nextOutboundMessage(target, command));
    }

    RabbitMQTestClient.Received nextOutboundMessage(Predicate<JsonNode> target, String command)
            throws InterruptedException {
        return rabbit.clientMessages().next(OUTBOUND, received -> {
            JsonNode body = json(received);
            return body.path("message").path("command").asString("").equals(command) &&
                   target.test(body.path("target"));
        });
    }

    static Predicate<JsonNode> forSession(long sessionId) {
        return target -> target.path("@type").asString("").equals("session") &&
                         target.path("session_id").asLong() == sessionId;
    }

    static Predicate<JsonNode> forPlayer(int playerId) {
        return target -> target.path("@type").asString("").equals("player") &&
                         target.path("player_id").asInt() == playerId;
    }

    static Predicate<JsonNode> forAll() {
        return target -> target.path("@type").asString("").equals("all");
    }

    JsonNode json(RabbitMQTestClient.Received received) {
        return jsonMapper.readTree(received.body());
    }
}
