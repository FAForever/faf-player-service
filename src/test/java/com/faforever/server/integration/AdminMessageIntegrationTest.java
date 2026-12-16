package com.faforever.server.integration;

import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.Test;
import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;
import tools.jackson.databind.JsonNode;

@QuarkusTest
@WithTestResource(FafDbMigrationResource.class)
class AdminMessageIntegrationTest extends IntegrationTestBase {

    @Test
    void broadcastSendsNoticeToEveryone() throws Exception {
        send(ClientMessageCase.BROADCAST, newSessionId(), 1);

        JsonNode notice = nextOutbound(forAll(), "notice");
        JSONAssert.assertEquals("""
                                {"command": "notice", "text": "Server restart soon", "style": "info"}
                                """, notice.path("message").toString(), JSONCompareMode.NON_EXTENSIBLE);
    }

    @Test
    void closeLobbySendsKickToPlayer() throws Exception {
        send(ClientMessageCase.CLOSE_LOBBY, newSessionId(), 1);

        JsonNode notice = nextOutbound(forPlayer(2), "notice");
        JSONAssert.assertEquals("""
                                {"command": "notice", "text": null, "style": "kick"}
                                """, notice.path("message").toString(), JSONCompareMode.NON_EXTENSIBLE);
    }

    @Test
    void closeGameSendsKillToPlayer() throws Exception {
        send(ClientMessageCase.CLOSE_GAME, newSessionId(), 1);

        JsonNode notice = nextOutbound(forPlayer(2), "notice");
        JSONAssert.assertEquals("""
                                {"command": "notice", "text": null, "style": "kill"}
                                """, notice.path("message").toString(), JSONCompareMode.NON_EXTENSIBLE);
    }
}
