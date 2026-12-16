package com.faforever.server.integration;

import com.faforever.server.domain.AssignedAvatarEntity;
import com.faforever.server.domain.AvatarEntity;
import com.faforever.server.domain.FriendOrFoeEntity;
import com.faforever.server.domain.PlayerEntity;
import com.faforever.server.domain._AssignedAvatarEntity;
import com.faforever.server.domain._AvatarEntity;
import com.faforever.server.domain._FriendOrFoeEntity;
import com.faforever.server.domain._PlayerEntity;
import io.quarkus.test.common.WithTestResource;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.data.metamodel.NumericAttribute;
import jakarta.data.restrict.Restrict;
import jakarta.data.restrict.Restriction;
import org.junit.jupiter.api.Test;
import org.skyscreamer.jsonassert.JSONAssert;
import org.skyscreamer.jsonassert.JSONCompareMode;
import tools.jackson.databind.JsonNode;

import static org.junit.jupiter.api.Assertions.assertTrue;

@QuarkusTest
@WithTestResource(FafDbMigrationResource.class)
class SocialMessageIntegrationTest extends IntegrationTestBase {

    /// `_AvatarEntity.id` is declared on the mapped superclass, so navigating to an avatar's ID needs an attribute
    /// typed with `AvatarEntity`.
    private static final NumericAttribute<AvatarEntity, Integer> AVATAR_ID = NumericAttribute.of(
            AvatarEntity.class, _AvatarEntity.ID, Integer.class);

    @Test
    void listAvatarsRepliesWithAssignedAvatars() throws Exception {
        long sessionId = newSessionId();

        send(ClientMessageCase.LIST_AVATARS, sessionId, 1);

        JsonNode reply = nextOutbound(forSession(sessionId), "avatar");
        JSONAssert.assertEquals("""
                                {
                                    "command": "avatar",
                                    "request_id": "list-1",
                                    "avatarlist": [
                                        {"url": "https://content.faforever.com/faf/avatars/avatar-one.png", "tooltip": "Avatar one"},
                                        {"url": "https://content.faforever.com/faf/avatars/avatar-two.png", "tooltip": "Avatar two"}
                                    ]
                                }
                                """, reply.path("message").toString(), JSONCompareMode.NON_EXTENSIBLE);
    }

    @Test
    void selectAvatarSavesSelectionAndPublishesAvatarUpdate() throws Exception {
        send(ClientMessageCase.SELECT_AVATAR, newSessionId(), 1);

        rabbit.lobbyMessages().next("player_avatar.update.success");

        assertTrue(testDatabase.exists(PlayerEntity.class, Restrict.all(
                _PlayerEntity.id.equalTo(1), _PlayerEntity.selectedAvatar.navigate(AVATAR_ID).equalTo(2))));
        assertTrue(testDatabase.exists(AssignedAvatarEntity.class, assignedAvatar(1, 1, false)));
        assertTrue(testDatabase.exists(AssignedAvatarEntity.class, assignedAvatar(1, 2, true)));
    }

    @Test
    void selectWithoutAvatarRemovesSelectionAndPublishesAvatarUpdate() throws Exception {
        send(ClientMessageCase.REMOVE_AVATAR, newSessionId(), 1);

        rabbit.lobbyMessages().next("player_avatar.update.success");

        assertTrue(testDatabase.exists(PlayerEntity.class, Restrict.all(
                _PlayerEntity.id.equalTo(1), _PlayerEntity.selectedAvatar.navigate(AVATAR_ID).isNull())));
        assertTrue(testDatabase.exists(AssignedAvatarEntity.class, assignedAvatar(1, 1, false)));
        assertTrue(testDatabase.exists(AssignedAvatarEntity.class, assignedAvatar(1, 2, false)));
    }

    @Test
    void socialAddFriendSavesFriend() {
        send(ClientMessageCase.ADD_FRIEND, newSessionId(), 2);

        eventually().until(() -> testDatabase.exists(FriendOrFoeEntity.class, Restrict.all(
                friendOrFoe(2, 3), _FriendOrFoeEntity.status.equalTo(FriendOrFoeEntity.Status.FRIEND))));
    }

    @Test
    void socialAddFoeSavesFoe() {
        send(ClientMessageCase.ADD_FOE, newSessionId(), 2);

        eventually().until(() -> testDatabase.exists(FriendOrFoeEntity.class, Restrict.all(
                friendOrFoe(2, 3), _FriendOrFoeEntity.status.equalTo(FriendOrFoeEntity.Status.FOE))));
    }

    @Test
    void socialRemoveFriendDeletesFriend() {
        send(ClientMessageCase.REMOVE_FRIEND, newSessionId(), 1);

        eventually().until(() -> !testDatabase.exists(FriendOrFoeEntity.class, friendOrFoe(1, 2)));
        assertTrue(testDatabase.exists(FriendOrFoeEntity.class, friendOrFoe(1, 3)));
    }

    @Test
    void socialRemoveFoeDeletesFoe() {
        send(ClientMessageCase.REMOVE_FOE, newSessionId(), 1);

        eventually().until(() -> !testDatabase.exists(FriendOrFoeEntity.class, friendOrFoe(1, 3)));
        assertTrue(testDatabase.exists(FriendOrFoeEntity.class, friendOrFoe(1, 2)));
    }

    private static Restriction<AssignedAvatarEntity> assignedAvatar(int playerId, int avatarId, boolean selected) {
        return Restrict.all(_AssignedAvatarEntity.playerId.equalTo(playerId),
                            _AssignedAvatarEntity.avatar.navigate(AVATAR_ID).equalTo(avatarId),
                            selected ?
                            _AssignedAvatarEntity.selected.isTrue() :
                            _AssignedAvatarEntity.selected.isFalse());
    }

    private static Restriction<FriendOrFoeEntity> friendOrFoe(int playerId, int subjectId) {
        return Restrict.all(_FriendOrFoeEntity.id_playerId.equalTo(playerId),
                            _FriendOrFoeEntity.id_subjectId.equalTo(subjectId));
    }
}
