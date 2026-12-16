package com.faforever.server.integration;

/// Client messages as the lobby gateway forwards them in the `message` field. They refer to the test data: players 2
/// and 3, and avatar 2.
enum ClientMessageCase {

    LIST_AVATARS("social", "avatar", """
                                     {"command": "avatar", "request_id": "list-1", "action": "list_avatar"}
                                     """),
    SELECT_AVATAR("social", "avatar", """
                                      {
                                          "command": "avatar",
                                          "request_id": "select-1",
                                          "action": "select",
                                          "avatar": "https://content.faforever.com/faf/avatars/avatar-two.png"
                                      }
                                      """),
    REMOVE_AVATAR("social", "avatar", """
                                      {"command": "avatar", "request_id": "remove-1", "action": "select", "avatar": null}
                                      """),
    ADD_FRIEND("social", "social_add", """
                                       {"command": "social_add", "request_id": "add-1", "friend": 3}
                                       """),
    ADD_FOE("social", "social_add", """
                                    {"command": "social_add", "request_id": "add-2", "foe": 3}
                                    """),
    REMOVE_FRIEND("social", "social_remove", """
                                             {"command": "social_remove", "request_id": "remove-1", "friend": 2}
                                             """),
    REMOVE_FOE("social", "social_remove", """
                                          {"command": "social_remove", "request_id": "remove-2", "foe": 3}
                                          """),
    BROADCAST("admin", "admin", """
                                {"command": "admin", "request_id": "broadcast-1", "action": "broadcast", "message": "Server restart soon"}
                                """),
    CLOSE_LOBBY("admin", "admin", """
                                  {"command": "admin", "request_id": "kick-1", "action": "closelobby", "user_id": 2}
                                  """),
    CLOSE_GAME("admin", "admin", """
                                 {"command": "admin", "request_id": "kill-1", "action": "closeFA", "user_id": 2}
                                 """);

    final String route;
    final String command;
    final String json;

    ClientMessageCase(String route, String command, String json) {
        this.route = route;
        this.command = command;
        this.json = json;
    }

    String routingKey() {
        return "inbound.faf.%s.%s".formatted(route, command);
    }
}
