package com.faforever.server.message.utility;

import com.faforever.server.jackson.JacksonCustomizer;
import com.faforever.server.message.client.AdminMessage;
import com.faforever.server.message.client.ConnectionMessage;
import com.faforever.server.message.client.LobbyMessage;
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
import io.quarkus.test.component.SkipInject;
import jakarta.inject.Inject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.FieldSource;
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

    // ---- Outbound: hand-written JSON ----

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

    @Test
    void testPlayerInfoRejectsUnknownState() {
        assertInvalid(Direction.OUTBOUND, "social", "player_info", """
                                                                   {
                                                                       "command": "player_info",
                                                                       "players": [{
                                                                           "id": 1,
                                                                           "login": "test",
                                                                           "country": "",
                                                                           "ratings": {},
                                                                           "state": "online"
                                                                       }]
                                                                   }
                                                                   """);
    }

    @Test
    void testPlayerInfoRejectsPlayerWithoutId() {
        assertInvalid(Direction.OUTBOUND, "social", "player_info", """
                                                                   {
                                                                       "command": "player_info",
                                                                       "players": [{"login": "test", "country": "", "ratings": {}}]
                                                                   }
                                                                   """);
    }

    @Test
    void testWelcomeRejectsMissingPlayer() {
        assertInvalid(Direction.OUTBOUND, "connection", "welcome", """
                                                                   {"command": "welcome", "current_time": "2026-01-02T03:04:05Z"}
                                                                   """);
    }

    @Test
    void testWelcomeRejectsNumericCurrentTime() {
        assertInvalid(Direction.OUTBOUND, "connection", "welcome", """
                                                                   {
                                                                       "command": "welcome",
                                                                       "me": {"id": 1, "login": "test", "country": "", "ratings": {}},
                                                                       "current_time": 1767323045
                                                                   }
                                                                   """);
    }

    @Test
    void testSocialRejectsStringFriendIds() {
        assertInvalid(Direction.OUTBOUND, "social", "social", """
                                                              {
                                                                  "command": "social",
                                                                  "channels": [],
                                                                  "autojoin": [],
                                                                  "friends": ["2"],
                                                                  "foes": [],
                                                                  "power": 0
                                                              }
                                                              """);
    }

    @Test
    void testSocialRejectsMissingAutojoin() {
        assertInvalid(Direction.OUTBOUND, "social", "social", """
                                                              {"command": "social", "channels": [], "friends": [], "foes": [], "power": 0}
                                                              """);
    }

    @Test
    void testAvatarListRejectsAvatarsInsteadOfAvatarlist() {
        assertInvalid(Direction.OUTBOUND, "social", "avatar", """
                                                              {"command": "avatar", "request_id": "req-1", "avatars": []}
                                                              """);
    }

    @Test
    void testAvatarListRejectsDescriptionInsteadOfTooltip() {
        assertInvalid(Direction.OUTBOUND, "social", "avatar", """
                                                              {
                                                                  "command": "avatar",
                                                                  "request_id": "req-1",
                                                                  "avatarlist": [{"url": "http://avatar.url/avatar.png", "description": "My Avatar"}]
                                                              }
                                                              """);
    }

    @Test
    void testNoticeRejectsUnknownStyle() {
        assertInvalid(Direction.OUTBOUND, "admin", "notice", """
                                                             {"command": "notice", "text": "Server restart", "style": "warning"}
                                                             """);
    }

    @Test
    void testNoticeRejectsMissingStyle() {
        assertInvalid(Direction.OUTBOUND, "admin", "notice", """
                                                             {"command": "notice", "text": "Server restart"}
                                                             """);
    }

    // ---- Outbound: the application's own messages, serialized with its JsonMapper ----

    /// A server message with the route and command it is published under.
    private record OutboundCase(
            String route,
            String command,
            LobbyMessage.Server message
    ) {}

    private static final Instant CURRENT_TIME = Instant.parse("2026-01-02T03:04:05.123Z");
    private static final AvatarInfo AVATAR = new AvatarInfo("http://avatar.url/avatar.png", "My Avatar");

    private static final List<OutboundCase> OUTBOUND_MESSAGES = List.of(
            new OutboundCase("connection", "welcome",
                             new ConnectionMessage.LoginSuccessResponse(ONLINE_PLAYER, CURRENT_TIME)),
            new OutboundCase("connection", "welcome",
                             new ConnectionMessage.LoginSuccessResponse(OFFLINE_PLAYER, CURRENT_TIME)),
            new OutboundCase("social", "player_info",
                             new SocialMessage.PlayerInfoList(List.of(ONLINE_PLAYER, OFFLINE_PLAYER))),
            new OutboundCase("social", "player_info", new SocialMessage.PlayerInfoList(List.of())),
            new OutboundCase("social", "social",
                             new SocialMessage.SocialInfo(Set.of("#aeolus", "#TEST_clan"), Set.of(2), Set.of(3))),
            new OutboundCase("social", "social", new SocialMessage.SocialInfo(Set.of(), Set.of(), Set.of())),
            new OutboundCase("social", "avatar", new SocialMessage.AvatarInfoList("req-9", List.of(AVATAR))),
            new OutboundCase("social", "avatar", new SocialMessage.AvatarInfoList("req-9", List.of())),
            new OutboundCase("admin", "notice", new AdminMessage.NoticeInfo("Server restart", AdminMessage.Style.INFO)),
            new OutboundCase("admin", "notice", new AdminMessage.NoticeInfo("Failed", AdminMessage.Style.ERROR)),
            new OutboundCase("admin", "notice", new AdminMessage.NoticeInfo(null, AdminMessage.Style.KICK)),
            new OutboundCase("admin", "notice", new AdminMessage.NoticeInfo(null, AdminMessage.Style.KILL)));

    @ParameterizedTest
    @FieldSource("OUTBOUND_MESSAGES")
    void testSerializedOutboundMessageMatchesSchema(@SkipInject OutboundCase outboundCase) {
        assertValid(Direction.OUTBOUND, outboundCase.route(), outboundCase.command(),
                    jsonMapper.writeValueAsString(outboundCase.message()));
    }

    /// A new server message gets a published schema from its `@JsonSubTypes` entry alone, so this makes sure it is
    /// also added to [#OUTBOUND_MESSAGES].
    @Test
    void testEveryOutboundSchemaHasSerializedCase() {
        Set<String> outboundSchemas = lobbySchemaRegistrar.getLobbySchemaDetails()
                                                          .stream()
                                                          .filter(details -> details.direction() == Direction.OUTBOUND)
                                                          .map(details -> key(details.direction(), details.route(),
                                                                              details.command()))
                                                          .collect(Collectors.toSet());
        Set<String> covered = OUTBOUND_MESSAGES.stream()
                                               .map(outboundCase -> key(Direction.OUTBOUND, outboundCase.route(),
                                                                        outboundCase.command()))
                                               .collect(Collectors.toSet());

        assertEquals(outboundSchemas, covered);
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
