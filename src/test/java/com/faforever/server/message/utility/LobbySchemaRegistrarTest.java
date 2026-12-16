package com.faforever.server.message.utility;

import com.faforever.server.jackson.JacksonCustomizer;
import com.faforever.server.message.client.AdminMessage;
import com.faforever.server.message.client.ConnectionMessage;
import com.faforever.server.message.client.SocialMessage;
import com.faforever.server.message.client.dto.AvatarInfo;
import com.faforever.server.message.client.dto.LeaderboardStats;
import com.faforever.server.message.client.dto.PlayerInfo;
import com.faforever.server.message.service.LobbySchemaDetails;
import com.faforever.server.message.service.LobbySchemaDetails.Direction;
import com.networknt.schema.Error;
import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import io.quarkus.jackson.runtime.JsonMapperProducer;
import io.quarkus.test.component.QuarkusComponentTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@QuarkusComponentTest({JacksonCustomizer.class, JsonMapperProducer.class})
public class LobbySchemaRegistrarTest {

    private static final PlayerInfo ONLINE_PLAYER = new PlayerInfo(1, "test", "TEST",
                                                                   new AvatarInfo("http://avatar.url/avatar.png",
                                                                                  "My Avatar"), "DE", Map.of("global",
                                                                                                             new LeaderboardStats(
                                                                                                                     5,
                                                                                                                     new LeaderboardStats.Rating(
                                                                                                                             1500.0,
                                                                                                                             50.0)),
                                                                                                             "ladder_1v1",
                                                                                                             new LeaderboardStats(
                                                                                                                     2,
                                                                                                                     new LeaderboardStats.Rating(
                                                                                                                             1200.0,
                                                                                                                             150.0))),
                                                                   null);
    private static final PlayerInfo OFFLINE_PLAYER = new PlayerInfo(2, "other", null, null, "", Map.of(),
                                                                    PlayerInfo.State.OFFLINE);

    private static final SchemaRegistry SCHEMA_REGISTRY = SchemaRegistry.withDefaultDialect(
            SpecificationVersion.DRAFT_2020_12);

    @Inject
    LobbySchemaRegistrar lobbySchemaRegistrar;

    @Inject
    JsonMapper jsonMapper;

    @BeforeEach
    void setup() {
        lobbySchemaRegistrar.registerSchemasAndSendSchemas();
    }

    @Test
    void testRegisteredSchemas() {
        Set<String> registered = lobbySchemaRegistrar.getLobbySchemaDetails()
                                                     .stream()
                                                     .map(details -> key(details.direction(), details.route(),
                                                                         details.command()))
                                                     .collect(Collectors.toSet());

        assertEquals(
                Set.of(key(Direction.OUTBOUND, "admin", "notice"), key(Direction.OUTBOUND, "connection", "welcome"),
                       key(Direction.OUTBOUND, "social", "player_info"), key(Direction.OUTBOUND, "social", "avatar"),
                       key(Direction.OUTBOUND, "social", "social"), key(Direction.INBOUND, "admin", "admin"),
                       key(Direction.INBOUND, "social", "social_add"),
                       key(Direction.INBOUND, "social", "social_remove"), key(Direction.INBOUND, "social", "avatar")),
                registered);
    }

    @Test
    void testBroadcastRequest() {
        assertValid("admin", "admin", """
                                      {
                                          "command": "admin",
                                          "request_id": "req-1",
                                          "action": "broadcast",
                                          "message": "Server restart"
                                      }
                                      """);
    }

    @Test
    void testClosePlayerGameRequest() {
        assertValid("admin", "admin", """
                                      {
                                          "command": "admin",
                                          "request_id": "req-2",
                                          "action": "closeFA",
                                          "user_id": 42
                                      }
                                      """);
    }

    @Test
    void testKickPlayerRequest() {
        assertValid("admin", "admin", """
                                      {
                                          "command": "admin",
                                          "request_id": "req-3",
                                          "action": "closelobby",
                                          "user_id": 42
                                      }
                                      """);
    }

    @Test
    void testAdminRequestRejectsMissingRequestId() {
        assertInvalid("admin", "admin", """
                                        {
                                            "command": "admin",
                                            "action": "broadcast",
                                            "message": "missing request id"
                                        }
                                        """);
    }

    @Test
    void testAdminRequestRejectsUnknownAction() {
        assertInvalid("admin", "admin", """
                                        {
                                            "command": "admin",
                                            "request_id": "req-1",
                                            "action": "unknown"
                                        }
                                        """);
    }

    @Test
    void testAdminRequestRejectsAdditionalProperty() {
        assertInvalid("admin", "admin", """
                                        {
                                            "command": "admin",
                                            "request_id": "req-1",
                                            "action": "broadcast",
                                            "message": "test",
                                            "unexpected": true
                                        }
                                        """);
    }

    @Test
    void testSocialAddRequest() {
        assertValid("social", "social_add", """
                                            {
                                                "command": "social_add",
                                                "request_id": "req-4",
                                                "friend": 42,
                                                "foe": null
                                            }
                                            """);
    }

    @Test
    void testSocialRemoveRequest() {
        assertValid("social", "social_remove", """
                                               {
                                                   "command": "social_remove",
                                                   "request_id": "req-5",
                                                   "friend": null,
                                                   "foe": 42
                                               }
                                               """);
    }

    @Test
    void testListAvatarsRequest() {
        assertValid("social", "avatar", """
                                        {
                                            "command": "avatar",
                                            "request_id": "req-6",
                                            "action": "list_avatar"
                                        }
                                        """);
    }

    @Test
    void testSelectAvatarRequest() {
        assertValid("social", "avatar", """
                                        {
                                            "command": "avatar",
                                            "request_id": "req-7",
                                            "action": "select",
                                            "avatar": "http://avatar.url/avatar.png"
                                        }
                                        """);
    }

    @Test
    void testRemoveAvatarRequest() {
        assertValid("social", "avatar", """
                                        {
                                            "command": "avatar",
                                            "request_id": "req-8",
                                            "action": "select",
                                            "avatar": null
                                        }
                                        """);
    }

    @Test
    void testAvatarRequestRejectsWrongCommand() {
        assertInvalid("social", "avatar", """
                                          {
                                              "command": "social_add",
                                              "request_id": "req-1",
                                              "action": "list_avatar"
                                          }
                                          """);
    }

    // Serialized from the application's own message types, so these check what it actually sends.

    @Test
    void testLoginSuccessResponse() {
        assertValidOutbound("connection", "welcome", jsonMapper.writeValueAsString(
                new ConnectionMessage.LoginSuccessResponse(ONLINE_PLAYER, Instant.now())));
    }

    @Test
    void testPlayerInfoList() {
        assertValidOutbound("social", "player_info", jsonMapper.writeValueAsString(
                new SocialMessage.PlayerInfoList(List.of(ONLINE_PLAYER, OFFLINE_PLAYER))));
    }

    @Test
    void testSocialInfo() {
        assertValidOutbound("social", "social", jsonMapper.writeValueAsString(
                new SocialMessage.SocialInfo(Set.of("#aeolus", "#TEST_clan"), Set.of(2), Set.of(3))));
    }

    @Test
    void testAvatarInfoList() {
        assertValidOutbound("social", "avatar", jsonMapper.writeValueAsString(new SocialMessage.AvatarInfoList("req-9",
                                                                                                               List.of(new AvatarInfo(
                                                                                                                       "http://avatar.url/avatar.png",
                                                                                                                       "My Avatar")))));
    }

    @Test
    void testNoticeInfo() {
        List<AdminMessage.NoticeInfo> notices = List.of(
                new AdminMessage.NoticeInfo("Server restart", AdminMessage.Style.INFO),
                new AdminMessage.NoticeInfo(null, AdminMessage.Style.KICK),
                new AdminMessage.NoticeInfo(null, AdminMessage.Style.KILL));
        for (AdminMessage.NoticeInfo notice : notices) {
            assertValidOutbound("admin", "notice", jsonMapper.writeValueAsString(notice));
        }
    }

    @Test
    void testPlayerInfoRejectsMalformedRating() {
        assertInvalid(Direction.OUTBOUND, "social", "player_info", """
                                                                   {
                                                                       "command": "player_info",
                                                                       "players": [{
                                                                           "id": 1,
                                                                           "login": "test",
                                                                           "country": "",
                                                                           "ratings": {"global": {"rating": "high"}}
                                                                       }]
                                                                   }
                                                                   """);
    }

    private void assertValid(String route, String command, String json) {
        assertValid(Direction.INBOUND, route, command, json);
    }

    private void assertValidOutbound(String route, String command, String json) {
        assertValid(Direction.OUTBOUND, route, command, json);
    }

    private void assertValid(Direction direction, String route, String command, String json) {
        Schema schema = getSchema(direction, route, command);

        List<Error> errors = schema.validate(json, InputFormat.JSON);

        assertTrue(errors.isEmpty(),
                   () -> "Schema validation failed: " + errors + "\nJSON: " + json + "\nSchema: " + schema);
    }

    private void assertInvalid(String route, String command, String json) {
        assertInvalid(Direction.INBOUND, route, command, json);
    }

    private void assertInvalid(Direction direction, String route, String command, String json) {
        Schema schema = getSchema(direction, route, command);

        List<Error> errors = schema.validate(json, InputFormat.JSON);

        assertFalse(errors.isEmpty(), () -> "Schema validation unexpectedly passed\nSchema: " + schema);
    }

    private Schema getSchema(Direction direction, String route, String command) {
        LobbySchemaDetails schemaDetails = lobbySchemaRegistrar.getLobbySchemaDetails()
                                                               .stream()
                                                               .filter(details -> details.direction() == direction)
                                                               .filter(details -> details.route().equals(route))
                                                               .filter(details -> details.command().equals(command))
                                                               .findFirst()
                                                               .orElseThrow(() -> new AssertionError(
                                                                       "No schema registered for " +
                                                                       key(direction, route, command)));
        return SCHEMA_REGISTRY.getSchema(schemaDetails.schema());
    }

    private static String key(Direction direction, String route, String command) {
        return direction + "/" + route + "/" + command;
    }
}
