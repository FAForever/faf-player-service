package com.faforever.server.integration;

import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;
import tools.jackson.databind.JsonNode;

import java.time.Duration;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

@QuarkusTest
@WithTestResource(FafDbMigrationResource.class)
class MessageRoutingIntegrationTest extends IntegrationTestBase {

    private static final Duration NO_MESSAGE_WAIT = Duration.ofMillis(500);

    @Inject
    @ConfigProperty(name = "mp.messaging.incoming.player-session-state.queue.name")
    String playerSessionStateQueue;

    @Test
    void schemaRequestIsAnsweredOnReplyToQueue() throws Exception {
        rabbit.publishToLobby("schema.request.player-service", "{}", RabbitMQTestClient.LOBBY_QUEUE);

        Set<String> schemas = new HashSet<>();
        for (int i = 0; i < 9; i++) {
            JsonNode schema = json(rabbit.lobbyMessages().next(RabbitMQTestClient.LOBBY_QUEUE));
            schemas.add("%s %s %s".formatted(schema.path("direction").asString(), schema.path("route").asString(),
                                             schema.path("command").asString()));
        }
        assertEquals(Set.of("inbound social social_add",
                            "inbound social social_remove",
                            "inbound social avatar",
                            "inbound admin admin",
                            "outbound connection welcome",
                            "outbound social player_info",
                            "outbound social avatar",
                            "outbound social social",
                            "outbound admin notice"), schemas);
    }

    @Test
    void sessionStateOnLobbyExchangeIsConsumed() {
        long sessionId = newSessionId();

        rabbit.publishToLobby("player.session.update", sessionState(1, sessionId, "new"));

        eventually().until(() -> playerTracker.hasSession(sessionId));
        disconnect(sessionId, 1);
    }

    @Test
    void sessionStateReplyOnDefaultExchangeIsConsumed() {
        long sessionId = newSessionId();

        rabbit.publishToQueue(playerSessionStateQueue, sessionState(1, sessionId, "existing"));

        eventually().until(() -> playerTracker.hasSession(sessionId));
        disconnect(sessionId, 1);
    }

    @Test
    void messagesForClientsArePublishedOnClientExchangeAsJson() throws Exception {
        long sessionId = connect(1);

        RabbitMQTestClient.Received welcome = nextOutboundMessage(forSession(sessionId), "welcome");

        assertEquals(OUTBOUND, welcome.routingKey());
        assertEquals("application/json", welcome.contentType());
        JSONAssert.assertEquals("""
                                {"target": {"@type": "session", "session_id": %d}, "message": {"command": "welcome"}}
                                """.formatted(sessionId), welcome.body(), JSONCompareMode.LENIENT);
    }

    @ParameterizedTest
    @ValueSource(strings = {"inbound.faf.social.avatar", "inbound.faf.social"})
    void socialRequestsAreConsumed(String routingKey) throws Exception {
        long sessionId = newSessionId();

        rabbit.publishToClient(routingKey, inbound(sessionId, 1, ClientMessageCase.LIST_AVATARS.json));

        nextOutbound(forSession(sessionId), "avatar");
    }

    @ParameterizedTest
    @ValueSource(strings = {"inbound.faf.admin.admin", "inbound.faf.admin"})
    void adminRequestsAreConsumed(String routingKey) throws Exception {
        rabbit.publishToClient(routingKey, inbound(newSessionId(), 1, ClientMessageCase.BROADCAST.json));

        nextOutbound(forAll(), "notice");
    }

    @ParameterizedTest
    @ValueSource(strings = {"inbound.faf.other.avatar", "inbound.social.avatar"})
    void requestsWithOtherRoutingKeysAreIgnored(String routingKey) throws Exception {
        rabbit.publishToClient(routingKey, inbound(newSessionId(), 1, ClientMessageCase.LIST_AVATARS.json));

        rabbit.clientMessages().assertNoMessage(OUTBOUND, NO_MESSAGE_WAIT);
    }

    @Test
    void avatarUpdateIsPublishedPersistentOnLobbyExchange() throws Exception {
        send(ClientMessageCase.SELECT_AVATAR, newSessionId(), 1);

        RabbitMQTestClient.Received update = rabbit.lobbyMessages().next("player_avatar.update.success");

        assertEquals(2, update.deliveryMode());
        assertEquals("application/json", update.contentType());
    }

    @ParameterizedTest
    @ValueSource(strings = {"player_avatar.update.success", "success.player_avatar.update"})
    void avatarUpdatesAreConsumed(String routingKey) throws Exception {
        connect(1);
        playerTracker.sendUpdateForDirtyPlayers();
        nextOutbound(forAll(), "player_info");

        rabbit.publishToLobby(routingKey, """
                                          {"player_id": 1, "avatar_id": 2}
                                          """);

        eventually().until(() -> playerTracker.isDirty(1));
    }

    @Test
    void ratingUpdatesAreConsumed() throws Exception {
        connect(1);
        playerTracker.sendUpdateForDirtyPlayers();
        nextOutbound(forAll(), "player_info");

        rabbit.publishToLobby("success.rating.update", """
                                                       {"game_id": 1, "player_id": 1, "rating_type": "global",
                                                        "new_rating_mean": 1600.0, "new_rating_deviation": 90.0}
                                                       """);

        eventually().until(() -> playerTracker.isDirty(1));
    }
}
