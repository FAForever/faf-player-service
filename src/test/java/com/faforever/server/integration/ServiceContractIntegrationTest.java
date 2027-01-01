package com.faforever.server.integration;

import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.Test;
import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;
import tools.jackson.databind.JsonNode;

import java.util.Set;
import java.util.function.LongFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@QuarkusTest
@WithTestResource(FafDbMigrationResource.class)
class ServiceContractIntegrationTest extends IntegrationTestBase {

    @Test
    void messageForSessionNamesSession() throws Exception {
        long sessionId = connect(1);

        assertEnvelope(nextOutbound(forSession(sessionId), "welcome"), """
                                                                       {"@type": "session", "session_id": %d}
                                                                       """.formatted(sessionId));
    }

    @Test
    void messageForPlayerNamesPlayer() throws Exception {
        send(ClientMessageCase.CLOSE_LOBBY, newSessionId(), 1);

        assertEnvelope(nextOutbound(forPlayer(2), "notice"), """
                                                             {"@type": "player", "player_id": 2}
                                                             """);
    }

    @Test
    void messageForEveryoneNamesNoOne() throws Exception {
        send(ClientMessageCase.BROADCAST, newSessionId(), 1);

        assertEnvelope(nextOutbound(forAll(), "notice"), """
                                                         {"@type": "all"}
                                                         """);
    }

    @Test
    void avatarUpdateNamesPlayerAndAvatar() throws Exception {
        send(ClientMessageCase.SELECT_AVATAR, newSessionId(), 1);

        JSONAssert.assertEquals("""
                                {"player_id": 1, "avatar_id": 2}
                                """, rabbit.lobbyMessages().next("player_avatar.update.success").body(),
                                JSONCompareMode.NON_EXTENSIBLE);
    }

    @Test
    void avatarUpdateWithoutAvatarHasNullAvatar() throws Exception {
        send(ClientMessageCase.REMOVE_AVATAR, newSessionId(), 1);

        JSONAssert.assertEquals("""
                                {"player_id": 1, "avatar_id": null}
                                """, rabbit.lobbyMessages().next("player_avatar.update.success").body(),
                                JSONCompareMode.NON_EXTENSIBLE);
    }

    @Test
    void schemaDetailsHaveCommandDirectionRouteAndSchema() throws Exception {
        rabbit.publishToLobby("schema.request.player-service", "{}", RabbitMQTestClient.LOBBY_QUEUE);

        JsonNode details = json(rabbit.lobbyMessages().next(RabbitMQTestClient.LOBBY_QUEUE));

        assertEquals(Set.of("command", "direction", "route", "schema"), Set.copyOf(details.propertyNames()));
        assertTrue(details.path("command").isString());
        assertTrue(Set.of("inbound", "outbound").contains(details.path("direction").asString()));
        assertTrue(details.path("route").isString());
        assertTrue(details.path("schema").isObject());
    }

    @Test
    void newSessionStateIsAccepted() {
        assertSessionStateAccepted("""
                                   {
                                       "player_id": 1,
                                       "session_id": %d,
                                       "ip_address": "127.0.0.1",
                                       "state": {
                                           "@type": "new",
                                           "seconds_to_expiry": 300,
                                           "user_agent": {"agent": "faf-client", "version": "2.0"}
                                       }
                                   }
                                   """::formatted);
    }

    @Test
    void existingSessionStateIsAccepted() {
        assertSessionStateAccepted("""
                                   {
                                       "player_id": 1,
                                       "session_id": %d,
                                       "ip_address": "127.0.0.1",
                                       "state": {
                                           "@type": "existing",
                                           "seconds_to_expiry": 300,
                                           "user_agent": {"agent": "faf-client", "version": "2.0"}
                                       }
                                   }
                                   """::formatted);
    }

    @Test
    void sessionStateWithoutIpAddressIsAccepted() {
        assertSessionStateAccepted("""
                                   {
                                       "player_id": 1,
                                       "session_id": %d,
                                       "ip_address": null,
                                       "state": {"@type": "new", "seconds_to_expiry": 300}
                                   }
                                   """::formatted);
    }

    @Test
    void goneSessionStateIsAccepted() {
        long sessionId = connect(1);

        rabbit.publishToLobby("player.session.update", """
                                                       {
                                                           "player_id": 1,
                                                           "session_id": %d,
                                                           "ip_address": "127.0.0.1",
                                                           "state": {"@type": "gone"}
                                                       }
                                                       """.formatted(sessionId));

        eventually().until(() -> !playerTracker.hasSession(sessionId));
    }

    @Test
    void ratingUpdateFromRatingServiceIsAccepted() throws Exception {
        connect(1);
        playerTracker.sendUpdateForDirtyPlayers();
        nextOutbound(forAll(), "player_info");

        rabbit.publishToLobby("success.rating.update", """
                                                       {
                                                           "game_id": 1,
                                                           "player_id": 1,
                                                           "rating_type": "global",
                                                           "new_rating_mean": 1600.0,
                                                           "new_rating_deviation": 90.0,
                                                           "old_rating_mean": 1500.0,
                                                           "old_rating_deviation": 100.0,
                                                           "outcome": "VICTORY"
                                                       }
                                                       """);

        eventually().until(() -> playerTracker.isDirty(1));
    }

    private void assertSessionStateAccepted(LongFunction<String> sessionState) {
        long sessionId = newSessionId();

        rabbit.publishToLobby("player.session.update", sessionState.apply(sessionId));

        eventually().until(() -> playerTracker.hasSession(sessionId));
        disconnect(sessionId, 1);
    }

    private static void assertEnvelope(JsonNode outbound, String expectedTarget) throws Exception {
        assertEquals(Set.of("target", "message"), Set.copyOf(outbound.propertyNames()));
        JSONAssert.assertEquals(expectedTarget, outbound.path("target").toString(), JSONCompareMode.NON_EXTENSIBLE);
    }
}
