package com.faforever.server.integration;

import com.faforever.server.domain.PlayerEntity;
import com.faforever.server.domain._PlayerEntity;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.data.restrict.Restrict;
import org.junit.jupiter.api.Test;
import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;
import tools.jackson.databind.JsonNode;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@QuarkusTest
@WithTestResource(FafDbMigrationResource.class)
class PlayerSessionIntegrationTest extends IntegrationTestBase {

    private static final String TEST_PLAYER_INFO = """
                                                   {
                                                       "id": 1,
                                                       "login": "test_player",
                                                       "clan": "TST",
                                                       "avatar": {
                                                           "url": "https://content.faforever.com/faf/avatars/avatar-one.png",
                                                           "tooltip": "Avatar one"
                                                       },
                                                       "ratings": {
                                                           "global": {"number_of_games": 42, "rating": [1500.0, 100.0]}
                                                       }
                                                   }
                                                   """;

    @Test
    void newSessionGetsWelcomeMessages() throws Exception {
        long sessionId = connect(1);

        JsonNode welcome = nextOutbound(forSession(sessionId), "welcome");
        JSONAssert.assertEquals(TEST_PLAYER_INFO, welcome.path("message").path("me").toString(),
                                JSONCompareMode.LENIENT);

        JsonNode social = nextOutbound(forSession(sessionId), "social");
        JSONAssert.assertEquals("""
                                {
                                    "channels": ["#aeolus", "#TST_clan", "#moderators"],
                                    "autojoin": ["#aeolus", "#TST_clan", "#moderators"],
                                    "friends": [2],
                                    "foes": [3]
                                }
                                """, social.path("message").toString(), JSONCompareMode.LENIENT);

        JsonNode playerInfo = nextOutbound(forSession(sessionId), "player_info");
        JSONAssert.assertEquals("[" + TEST_PLAYER_INFO + "]", playerInfo.path("message").path("players").toString(),
                                JSONCompareMode.LENIENT);

        assertTrue(testDatabase.exists(PlayerEntity.class, Restrict.all(_PlayerEntity.id.equalTo(1),
                                                                        _PlayerEntity.ip.equalTo("127.0.0.1"),
                                                                        _PlayerEntity.userAgent.equalTo(USER_AGENT))));
    }

    @Test
    void longUserAgentIsCutToTheColumnLength() {
        connect(1, "a".repeat(49) + "\uD83D\uDE00" + "b".repeat(10));

        assertTrue(testDatabase.exists(PlayerEntity.class, Restrict.all(_PlayerEntity.id.equalTo(1),
                                                                        _PlayerEntity.userAgent.equalTo(
                                                                                "a".repeat(49) + "\uD83D\uDE00"))));
    }

    @Test
    void newSessionIsAnnouncedToEveryone() throws Exception {
        connect(1);

        playerTracker.sendUpdateForDirtyPlayers();

        JsonNode playerInfo = nextOutbound(forAll(), "player_info");
        JSONAssert.assertEquals("[" + TEST_PLAYER_INFO + "]", playerInfo.path("message").path("players").toString(),
                                JSONCompareMode.LENIENT);
        assertEquals(1, playerInfo.path("message").path("players").size());
        assertTrue(playerInfo.path("message").path("players").get(0).path("state").isNull());
    }

    @Test
    void existingSessionIsRegisteredWithoutWelcomeMessages() throws Exception {
        long sessionId = connectExisting(1);

        rabbit.clientMessages().assertNoMessage(OUTBOUND, Duration.ofMillis(500));
        assertTrue(playerTracker.hasSession(sessionId));
    }

    @Test
    void goneSessionAnnouncesPlayerOffline() throws Exception {
        long sessionId = connect(1);
        playerTracker.sendUpdateForDirtyPlayers();
        nextOutbound(forAll(), "player_info");

        disconnect(sessionId, 1);
        playerTracker.sendUpdateForDirtyPlayers();

        JsonNode playerInfo = nextOutbound(forAll(), "player_info");
        JSONAssert.assertEquals("""
                                [{"id": 1, "login": "test_player", "state": "offline"}]
                                """, playerInfo.path("message").path("players").toString(), JSONCompareMode.LENIENT);
    }

    @Test
    void avatarUpdateChangesPlayersAvatar() throws Exception {
        connect(1);
        playerTracker.sendUpdateForDirtyPlayers();
        nextOutbound(forAll(), "player_info");

        rabbit.publishToLobby("player_avatar.update.success", """
                                                              {"player_id": 1, "avatar_id": 2}
                                                              """);
        eventually().until(() -> playerTracker.isDirty(1));
        playerTracker.sendUpdateForDirtyPlayers();

        JsonNode playerInfo = nextOutbound(forAll(), "player_info");
        JSONAssert.assertEquals("""
                                [{
                                    "id": 1,
                                    "avatar": {
                                        "url": "https://content.faforever.com/faf/avatars/avatar-two.png",
                                        "tooltip": "Avatar two"
                                    }
                                }]
                                """, playerInfo.path("message").path("players").toString(), JSONCompareMode.LENIENT);
    }

    @Test
    void ratingUpdateChangesPlayersRating() throws Exception {
        connect(1);
        playerTracker.sendUpdateForDirtyPlayers();
        nextOutbound(forAll(), "player_info");

        rabbit.publishToLobby("success.rating.update", """
                                                       {"game_id": 1, "player_id": 1, "rating_type": "global",
                                                        "new_rating_mean": 1600.0, "new_rating_deviation": 90.0}
                                                       """);
        eventually().until(() -> playerTracker.isDirty(1));
        playerTracker.sendUpdateForDirtyPlayers();

        JsonNode playerInfo = nextOutbound(forAll(), "player_info");
        JSONAssert.assertEquals("""
                                [{
                                    "id": 1,
                                    "ratings": {
                                        "global": {"number_of_games": 43, "rating": [1600.0, 90.0]}
                                    }
                                }]
                                """, playerInfo.path("message").path("players").toString(), JSONCompareMode.LENIENT);
    }

    @Test
    void avatarUpdateWithoutAvatarRemovesPlayersAvatar() throws Exception {
        connect(1);
        playerTracker.sendUpdateForDirtyPlayers();
        nextOutbound(forAll(), "player_info");

        rabbit.publishToLobby("player_avatar.update.success", """
                                                              {"player_id": 1, "avatar_id": null}
                                                              """);
        eventually().until(() -> playerTracker.isDirty(1));
        playerTracker.sendUpdateForDirtyPlayers();

        JsonNode playerInfo = nextOutbound(forAll(), "player_info");
        assertEquals(1, playerInfo.path("message").path("players").get(0).path("id").asInt());
        assertTrue(playerInfo.path("message").path("players").get(0).path("avatar").isNull());
    }
}
