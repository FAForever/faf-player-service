package com.faforever.server.player;

import com.faforever.server.domain.FriendOrFoeEntity;
import com.faforever.server.geoip.GeoIpService;
import com.faforever.server.message.client.ConnectionMessage;
import com.faforever.server.message.client.LobbyMessage;
import com.faforever.server.message.client.SocialMessage;
import com.faforever.server.message.client.dto.AvatarInfo;
import com.faforever.server.message.client.dto.LeaderboardStats;
import com.faforever.server.message.client.dto.PlayerInfo;
import com.faforever.server.message.service.OutboundLobbyMessage;
import com.faforever.server.message.service.PlayerAvatarUpdate;
import com.faforever.server.message.service.PlayerSessionState;
import com.faforever.server.message.service.RatingUpdate;
import com.faforever.server.player.dto.Avatar;
import com.faforever.server.player.dto.FriendOrFoe;
import com.faforever.server.player.dto.LeaderboardRating;
import io.quarkus.test.InjectMock;
import io.quarkus.test.component.QuarkusComponentTest;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;
import org.eclipse.microprofile.reactive.messaging.Emitter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@QuarkusComponentTest
class PlayerRegistryTest {

    private static final int PLAYER_ID = 1;
    private static final long SESSION_ID = 0;
    private static final int GAME_ID = 10;
    private static final String PLAYER_NAME = "test";
    private static final String CLAN_TAG = "TEST";
    private static final String AVATAR_URL = "temp";
    private static final String AVATAR_DESCRIPTION = "temporary";
    private static final String LEADERBOARD = "leaderboard";
    private static final int LEADERBOARD_MEAN = 1000;
    private static final int LEADERBOARD_DEVIATION = 100;
    private static final LeaderboardStats.Rating LEADERBOARD_RATING = new LeaderboardStats.Rating(LEADERBOARD_MEAN,
                                                                                                  LEADERBOARD_DEVIATION);
    private static final int LEADERBOARD_NUMBER_OF_GAMES = 1;
    private static final LeaderboardStats LEADERBOARD_STATS = new LeaderboardStats(LEADERBOARD_NUMBER_OF_GAMES,
                                                                                   LEADERBOARD_RATING);
    private static final AvatarInfo AVATAR_INFO = new AvatarInfo(AVATAR_URL, AVATAR_DESCRIPTION);

    private static final Avatar AVATAR = new Avatar(AVATAR_URL, AVATAR_DESCRIPTION);
    private static final String IP_ADDRESS = "127.0.0.1";
    private static final PlayerSessionState.UserAgent USER_AGENT = new PlayerSessionState.UserAgent("faf-client", "2.0");
    private static final Instant INSTANT = Instant.now();
    private static final String COUNTRY = "USA";

    @Inject
    PlayerRegistry playerRegistry;

    @InjectMock
    private GeoIpService geoIpService;
    @InjectMock
    private PlayerTrackerRepository playerTrackerRepository;
    @InjectMock
    private Emitter<Map<String, String>> playerConnectionsRequestEmitter;
    @InjectMock
    private Emitter<OutboundLobbyMessage<LobbyMessage.Server>> outboundLobbyMessageEmitter;
    @InjectMock
    private PlayerMetrics playerMetrics;

    @Test
    void testExistingPlayersRegistered() {
        assertThat(playerRegistry.getDirtyPlayerInfoIdMap().keySet(), hasSize(0));

        verify(playerConnectionsRequestEmitter).send(Map.of());
    }

    @Test
    void testMapsMonitored() {
        // Calling the bean first creates it, which is when the maps are registered.
        Map<Integer, PlayerInfo> dirtyPlayers = playerRegistry.getDirtyPlayerInfoIdMap();
        Map<Long, PlayerRegistry.SessionDetails> sessions = playerRegistry.getSessionMap();

        verify(playerMetrics).monitorOnlinePlayers(any());
        verify(playerMetrics).monitorDirtyPlayers(dirtyPlayers);
        verify(playerMetrics).monitorSessions(sessions);
    }

    @Nested
    class Unregistered {

        @Test
        void testRegisterSession() {
            Player player = new Player(PLAYER_ID, PLAYER_NAME, null, null, null);
            when(playerTrackerRepository.loadPlayer(PLAYER_ID)).thenReturn(Optional.of(player));

            when(geoIpService.findCountry(IP_ADDRESS)).thenReturn(COUNTRY);

            Duration secondsToExpiry = Duration.ofSeconds(1);
            playerRegistry.handlePlayerSessionStatus(new PlayerSessionState(PLAYER_ID, SESSION_ID, IP_ADDRESS,
                                                                            new PlayerSessionState.State.New(
                                                                                   secondsToExpiry, USER_AGENT)));

            verify(playerTrackerRepository).updatePlayerIpAddress(PLAYER_ID, IP_ADDRESS);
            verify(playerTrackerRepository).updatePlayerUserAgent(PLAYER_ID, "faf-client");
            verify(playerTrackerRepository).updatePlayerLastLogin(PLAYER_ID);

            PlayerInfo expectedPlayerInfo = new PlayerInfo(PLAYER_ID, PLAYER_NAME, null, null, COUNTRY, Map.of(), null);

            Map<Integer, PlayerInfo> dirtyPlayers = playerRegistry.getDirtyPlayerInfoIdMap();
            assertEquals(expectedPlayerInfo, dirtyPlayers.get(PLAYER_ID));

            ConnectionMessage.LoginSuccessResponse expectedLoginResponse = new ConnectionMessage.LoginSuccessResponse(
                    expectedPlayerInfo, INSTANT);
            verify(outboundLobbyMessageEmitter).send(
                    OutboundLobbyMessage.forSession(SESSION_ID, expectedLoginResponse));

            SocialMessage.SocialInfo expectedSocialInfo = new SocialMessage.SocialInfo(Set.of("#aeolus"), Set.of(),
                                                                                       Set.of());
            verify(outboundLobbyMessageEmitter).send(OutboundLobbyMessage.forSession(SESSION_ID, expectedSocialInfo));

            verify(outboundLobbyMessageEmitter).send(OutboundLobbyMessage.forSession(SESSION_ID,
                                                                                     new SocialMessage.PlayerInfoList(
                                                                                             Set.of(expectedPlayerInfo))));

            assertEquals(INSTANT.plus(secondsToExpiry),
                         playerRegistry.getSessionMap().get(SESSION_ID).getExpirationTime());
            assertEquals(PLAYER_ID, playerRegistry.getSessionMap().get(SESSION_ID).getPlayerId());
            assertTrue(player.hasSession(SESSION_ID));
        }

        @Test
        void testRegisterSessionTruncatesLongUserAgent() {
            registerWithUserAgent(new PlayerSessionState.UserAgent("a".repeat(51), "2.0"));

            verify(playerTrackerRepository).updatePlayerUserAgent(PLAYER_ID, "a".repeat(50));
        }

        @Test
        void testRegisterSessionClearsUserAgentClientDidNotSend() {
            registerWithUserAgent(new PlayerSessionState.UserAgent(null, null));

            verify(playerTrackerRepository).updatePlayerUserAgent(PLAYER_ID, null);
        }

        @Test
        void testRegisterSessionKeepsUserAgentWhenStateHasNone() {
            registerWithUserAgent(null);

            verify(playerTrackerRepository, never()).updatePlayerUserAgent(anyInt(), any());
        }

        private void registerWithUserAgent(PlayerSessionState.UserAgent userAgent) {
            when(playerTrackerRepository.loadPlayer(PLAYER_ID)).thenReturn(
                    Optional.of(new Player(PLAYER_ID, PLAYER_NAME, null, null, null)));

            playerRegistry.handlePlayerSessionStatus(new PlayerSessionState(PLAYER_ID, SESSION_ID, IP_ADDRESS,
                                                                            new PlayerSessionState.State.New(
                                                                                   Duration.ofSeconds(1), userAgent)));
        }

        @Test
        void testRegisterSessionAsModerator() {
            when(playerTrackerRepository.loadPlayer(PLAYER_ID)).thenReturn(
                    Optional.of(new Player(PLAYER_ID, PLAYER_NAME, null, null, null)));
            when(geoIpService.findCountry(IP_ADDRESS)).thenReturn(COUNTRY);

            when(playerTrackerRepository.isPlayerModerator(PLAYER_ID)).thenReturn(true);

            playerRegistry.handlePlayerSessionStatus(new PlayerSessionState(PLAYER_ID, SESSION_ID, IP_ADDRESS,
                                                                            new PlayerSessionState.State.New(
                                                                                   Duration.ofSeconds(1), USER_AGENT)));

            SocialMessage.SocialInfo expectedSocialInfo = new SocialMessage.SocialInfo(Set.of("#aeolus", "#moderators"),
                                                                                       Set.of(), Set.of());
            verify(outboundLobbyMessageEmitter).send(OutboundLobbyMessage.forSession(SESSION_ID, expectedSocialInfo));
        }

        @Test
        void testRegisterSessionClan() {
            Player clanPlayer = new Player(PLAYER_ID, PLAYER_NAME, CLAN_TAG, null, null);

            when(playerTrackerRepository.loadPlayer(PLAYER_ID)).thenReturn(Optional.of(clanPlayer));
            when(geoIpService.findCountry(IP_ADDRESS)).thenReturn(COUNTRY);

            playerRegistry.handlePlayerSessionStatus(new PlayerSessionState(PLAYER_ID, SESSION_ID, IP_ADDRESS,
                                                                            new PlayerSessionState.State.New(
                                                                                   Duration.ofSeconds(1), USER_AGENT)));

            PlayerInfo expectedPlayerInfo = new PlayerInfo(PLAYER_ID, PLAYER_NAME, CLAN_TAG, null, COUNTRY, Map.of(),
                                                           null);
            ConnectionMessage.LoginSuccessResponse expectedLoginResponse = new ConnectionMessage.LoginSuccessResponse(
                    expectedPlayerInfo, INSTANT);
            verify(outboundLobbyMessageEmitter).send(
                    OutboundLobbyMessage.forSession(SESSION_ID, expectedLoginResponse));

            SocialMessage.SocialInfo expectedSocialInfo = new SocialMessage.SocialInfo(Set.of("#aeolus", "#TEST_clan"),
                                                                                       Set.of(), Set.of());
            verify(outboundLobbyMessageEmitter).send(OutboundLobbyMessage.forSession(SESSION_ID, expectedSocialInfo));

            verify(outboundLobbyMessageEmitter).send(OutboundLobbyMessage.forSession(SESSION_ID,
                                                                                     new SocialMessage.PlayerInfoList(
                                                                                             Set.of(expectedPlayerInfo))));
        }

        @Test
        void testRegisterSessionAvatar() {
            Player player = new Player(PLAYER_ID, PLAYER_NAME, null, AVATAR_URL, AVATAR_DESCRIPTION);
            when(playerTrackerRepository.loadPlayer(PLAYER_ID)).thenReturn(Optional.of(player));
            when(geoIpService.findCountry(IP_ADDRESS)).thenReturn(COUNTRY);

            playerRegistry.handlePlayerSessionStatus(new PlayerSessionState(PLAYER_ID, SESSION_ID, IP_ADDRESS,
                                                                            new PlayerSessionState.State.New(
                                                                                   Duration.ofSeconds(1), USER_AGENT)));

            PlayerInfo expectedPlayerInfo = new PlayerInfo(PLAYER_ID, PLAYER_NAME, null, AVATAR_INFO, COUNTRY, Map.of(),
                                                           null);
            Map<Integer, PlayerInfo> dirtyPlayers = playerRegistry.getDirtyPlayerInfoIdMap();
            assertEquals(expectedPlayerInfo, dirtyPlayers.get(PLAYER_ID));
            assertEquals(AVATAR, player.getAvatar());

            ConnectionMessage.LoginSuccessResponse expectedLoginResponse = new ConnectionMessage.LoginSuccessResponse(
                    expectedPlayerInfo, INSTANT);
            verify(outboundLobbyMessageEmitter).send(
                    OutboundLobbyMessage.forSession(SESSION_ID, expectedLoginResponse));

            verify(outboundLobbyMessageEmitter).send(OutboundLobbyMessage.forSession(SESSION_ID,
                                                                                     new SocialMessage.PlayerInfoList(
                                                                                             Set.of(expectedPlayerInfo))));
        }

        @Test
        void testRegisterSessionFriendAndFoe() {
            when(playerTrackerRepository.loadFriendsAndFoes(PLAYER_ID)).thenReturn(
                    List.of(new FriendOrFoe(FriendOrFoeEntity.Status.FRIEND, 3),
                            new FriendOrFoe(FriendOrFoeEntity.Status.FOE, 4)));

            when(playerTrackerRepository.loadPlayer(PLAYER_ID)).thenReturn(
                    Optional.of(new Player(PLAYER_ID, PLAYER_NAME, null, null, null)));


            playerRegistry.handlePlayerSessionStatus(new PlayerSessionState(PLAYER_ID, SESSION_ID, IP_ADDRESS,
                                                                            new PlayerSessionState.State.New(
                                                                                   Duration.ofSeconds(1), USER_AGENT)));

            SocialMessage.SocialInfo expectedSocialInfo = new SocialMessage.SocialInfo(Set.of("#aeolus"), Set.of(3),
                                                                                       Set.of(4));
            verify(outboundLobbyMessageEmitter).send(OutboundLobbyMessage.forSession(SESSION_ID, expectedSocialInfo));
        }

        @Test
        void testRegisterSessionLeaderboardRating() {
            Player player = new Player(PLAYER_ID, PLAYER_NAME, null, null, null);
            when(playerTrackerRepository.loadPlayer(PLAYER_ID)).thenReturn(Optional.of(player));
            when(playerTrackerRepository.loadPlayerRatings(PLAYER_ID)).thenReturn(
                    List.of(new LeaderboardRating(LEADERBOARD, LEADERBOARD_NUMBER_OF_GAMES, LEADERBOARD_MEAN,
                                                  LEADERBOARD_DEVIATION)));
            when(geoIpService.findCountry(IP_ADDRESS)).thenReturn(COUNTRY);

            playerRegistry.handlePlayerSessionStatus(new PlayerSessionState(PLAYER_ID, SESSION_ID, IP_ADDRESS,
                                                                            new PlayerSessionState.State.New(
                                                                                   Duration.ofSeconds(1), USER_AGENT)));

            verify(playerTrackerRepository).updatePlayerIpAddress(PLAYER_ID, IP_ADDRESS);
            verify(playerTrackerRepository).updatePlayerUserAgent(PLAYER_ID, "faf-client");

            Map<Integer, PlayerInfo> dirtyPlayers = playerRegistry.getDirtyPlayerInfoIdMap();
            PlayerInfo expectedPlayerInfo = new PlayerInfo(PLAYER_ID, PLAYER_NAME, null, null, COUNTRY,
                                                           Map.of(LEADERBOARD, LEADERBOARD_STATS), null);
            assertEquals(expectedPlayerInfo, dirtyPlayers.get(PLAYER_ID));

            assertEquals(Set.of(new LeaderboardRating(LEADERBOARD, LEADERBOARD_NUMBER_OF_GAMES, LEADERBOARD_MEAN,
                                                      LEADERBOARD_DEVIATION)), player.getLeaderboardRatings());

            ConnectionMessage.LoginSuccessResponse expectedLoginResponse = new ConnectionMessage.LoginSuccessResponse(
                    expectedPlayerInfo, INSTANT);
            verify(outboundLobbyMessageEmitter).send(
                    OutboundLobbyMessage.forSession(SESSION_ID, expectedLoginResponse));

            verify(outboundLobbyMessageEmitter).send(OutboundLobbyMessage.forSession(SESSION_ID,
                                                                                     new SocialMessage.PlayerInfoList(
                                                                                             Set.of(expectedPlayerInfo))));
        }

        @Test
        void testRegisterSessionBadId() {
            assertThrows(IllegalStateException.class, () -> playerRegistry.handlePlayerSessionStatus(
                    new PlayerSessionState(PLAYER_ID, SESSION_ID, IP_ADDRESS,
                                           new PlayerSessionState.State.New(Duration.ofSeconds(1), USER_AGENT))));
        }

        @Test
        void testNoActionWhenNoDirty() {
            assertThat(playerRegistry.getDirtyPlayerInfoIdMap().keySet(), hasSize(0));
            playerRegistry.sendUpdateForDirtyPlayers();
            verifyNoInteractions(outboundLobbyMessageEmitter);
        }

        @Test
        void testUnregisterSession() {
            playerRegistry.handlePlayerSessionStatus(
                    new PlayerSessionState(PLAYER_ID, SESSION_ID, IP_ADDRESS, new PlayerSessionState.State.Gone()));

            assertThat(playerRegistry.getDirtyPlayerInfoIdMap().keySet(), hasSize(0));
        }

        @Test
        void testRatingUpdateOfOfflinePlayerIsIgnored() {
            playerRegistry.handleRatingUpdate(new RatingUpdate(GAME_ID, PLAYER_ID, LEADERBOARD, 100, 10));

            assertThat(playerRegistry.getDirtyPlayerInfoIdMap().keySet(), hasSize(0));
        }

        @Test
        void testUpdatePlayerAvatar() {
            playerRegistry.handlePlayerAvatar(new PlayerAvatarUpdate(PLAYER_ID, 2));

            Map<Integer, PlayerInfo> dirtyPlayers = playerRegistry.getDirtyPlayerInfoIdMap();
            assertThat(dirtyPlayers.keySet(), hasSize(0));

            verifyNoInteractions(playerTrackerRepository);
        }

    }

    @Nested
    class Registered {

        final Player player = new Player(PLAYER_ID, PLAYER_NAME, CLAN_TAG, AVATAR_URL, AVATAR_DESCRIPTION);

        @BeforeEach
        void setup() {
            when(playerTrackerRepository.loadPlayer(PLAYER_ID)).thenReturn(Optional.of(player));
            when(playerTrackerRepository.loadPlayerRatings(PLAYER_ID)).thenReturn(
                    List.of(new LeaderboardRating(LEADERBOARD, LEADERBOARD_NUMBER_OF_GAMES, LEADERBOARD_MEAN,
                                                  LEADERBOARD_DEVIATION)));
            when(geoIpService.findCountry(IP_ADDRESS)).thenReturn(COUNTRY);

            playerRegistry.handlePlayerSessionStatus(new PlayerSessionState(PLAYER_ID, SESSION_ID, IP_ADDRESS,
                                                                            new PlayerSessionState.State.Existing(
                                                                                   Duration.ofSeconds(1), USER_AGENT)));
        }

        @Test
        void testExistingSessionIsNotALogin() {
            verify(playerTrackerRepository, never()).updatePlayerLastLogin(anyInt());
        }

        @Test
        void testFurtherNewSessionIsALogin() {
            playerRegistry.handlePlayerSessionStatus(new PlayerSessionState(PLAYER_ID, SESSION_ID + 1, IP_ADDRESS,
                                                                            new PlayerSessionState.State.New(
                                                                                   Duration.ofSeconds(1), USER_AGENT)));

            verify(playerTrackerRepository).updatePlayerLastLogin(PLAYER_ID);
        }

        @Test
        void testDoubleRegistrationThrowsWhenDifferentPlayers() {
            when(playerTrackerRepository.loadPlayer(2)).thenReturn(
                    Optional.of(new Player(PLAYER_ID + 2, "other", null, null, null)));
            assertThrows(IllegalStateException.class, () -> playerRegistry.handlePlayerSessionStatus(
                    new PlayerSessionState(2, SESSION_ID, IP_ADDRESS,
                                           new PlayerSessionState.State.New(Duration.ofSeconds(1), USER_AGENT))));
            assertThrows(IllegalStateException.class, () -> playerRegistry.handlePlayerSessionStatus(
                    new PlayerSessionState(2, SESSION_ID, IP_ADDRESS,
                                           new PlayerSessionState.State.Existing(Duration.ofSeconds(1), USER_AGENT))));
        }

        @Test
        void testDoubleRegistrationDoesNotThrowWhenSamePlayer() {
            assertDoesNotThrow(() -> playerRegistry.handlePlayerSessionStatus(
                    new PlayerSessionState(PLAYER_ID, SESSION_ID, IP_ADDRESS,
                                           new PlayerSessionState.State.New(Duration.ofSeconds(1), USER_AGENT))));
            assertDoesNotThrow(() -> playerRegistry.handlePlayerSessionStatus(
                    new PlayerSessionState(PLAYER_ID, SESSION_ID, IP_ADDRESS,
                                           new PlayerSessionState.State.Existing(Duration.ofSeconds(1), USER_AGENT))));
        }

        @Test
        void testUnregisterSession() {
            playerRegistry.handlePlayerSessionStatus(
                    new PlayerSessionState(PLAYER_ID, SESSION_ID, IP_ADDRESS, new PlayerSessionState.State.Gone()));

            assertFalse(player.hasSession(SESSION_ID));
            assertFalse(playerRegistry.getSessionMap().containsKey(SESSION_ID));

            playerRegistry.sendUpdateForDirtyPlayers();
            verify(outboundLobbyMessageEmitter).send(OutboundLobbyMessage.forAll(new SocialMessage.PlayerInfoList(
                    Set.of(new PlayerInfo(PLAYER_ID, PLAYER_NAME, CLAN_TAG, AVATAR_INFO, COUNTRY,
                                          Map.of(LEADERBOARD, LEADERBOARD_STATS), PlayerInfo.State.OFFLINE)))));
        }

        @Test
        void testUnregisterNonRegisteredSession() {
            playerRegistry.handlePlayerSessionStatus(
                    new PlayerSessionState(PLAYER_ID, 2, IP_ADDRESS, new PlayerSessionState.State.Gone()));

            assertThat(playerRegistry.getDirtyPlayerInfoIdMap().keySet(), hasSize(0));
            assertTrue(playerRegistry.getSessionMap().containsKey(SESSION_ID));
            assertTrue(player.hasSession(SESSION_ID));
        }

        @Test
        void testUnregisterSessionMultipleSessions() {
            Duration secondsToExpiry = Duration.ofSeconds(1);
            long newSessionId = 2;
            playerRegistry.handlePlayerSessionStatus(new PlayerSessionState(PLAYER_ID, newSessionId, IP_ADDRESS,
                                                                            new PlayerSessionState.State.New(
                                                                                   secondsToExpiry, USER_AGENT)));

            assertTrue(playerRegistry.getDirtyPlayerInfoIdMap().containsKey(PLAYER_ID));

            Instant expirationTime = INSTANT.plus(secondsToExpiry);
            assertEquals(expirationTime, playerRegistry.getSessionMap().get(SESSION_ID).getExpirationTime());
            assertEquals(expirationTime, playerRegistry.getSessionMap().get(newSessionId).getExpirationTime());
            assertEquals(PLAYER_ID, playerRegistry.getSessionMap().get(SESSION_ID).getPlayerId());
            assertEquals(PLAYER_ID, playerRegistry.getSessionMap().get(newSessionId).getPlayerId());
            assertTrue(player.hasSession(SESSION_ID));
            assertTrue(player.hasSession(newSessionId));

            playerRegistry.handlePlayerSessionStatus(
                    new PlayerSessionState(PLAYER_ID, SESSION_ID, IP_ADDRESS, new PlayerSessionState.State.Gone()));

            assertTrue(playerRegistry.getDirtyPlayerInfoIdMap().containsKey(PLAYER_ID));

            assertEquals(expirationTime, playerRegistry.getSessionMap().get(newSessionId).getExpirationTime());
            assertFalse(playerRegistry.getSessionMap().containsKey(SESSION_ID));
            assertFalse(playerRegistry.getSessionMap().containsKey(SESSION_ID));
            assertEquals(PLAYER_ID, playerRegistry.getSessionMap().get(newSessionId).getPlayerId());
            assertTrue(player.hasSession(newSessionId));
            assertFalse(player.hasSession(SESSION_ID));
        }

        @Test
        void testUpdatePlayer() {
            playerRegistry.updatePlayer(PLAYER_ID, _ -> {});
            assertTrue(playerRegistry.getDirtyPlayerInfoIdMap().containsKey(PLAYER_ID));

            playerRegistry.sendUpdateForDirtyPlayers();

            verify(outboundLobbyMessageEmitter).send(OutboundLobbyMessage.forAll(new SocialMessage.PlayerInfoList(
                    Set.of(new PlayerInfo(PLAYER_ID, PLAYER_NAME, CLAN_TAG, AVATAR_INFO, COUNTRY,
                                          Map.of(LEADERBOARD, LEADERBOARD_STATS), null)))));
            assertThat(playerRegistry.getDirtyPlayerInfoIdMap().keySet(), hasSize(0));
        }

        @Test
        void testRatingUpdateReplacesRatingAndCountsGame() {
            playerRegistry.getDirtyPlayerInfoIdMap().clear();

            playerRegistry.handleRatingUpdate(new RatingUpdate(GAME_ID, PLAYER_ID, LEADERBOARD, 100, 10));

            assertEquals(new PlayerInfo(PLAYER_ID, PLAYER_NAME, CLAN_TAG, AVATAR_INFO, COUNTRY,
                                        Map.of(LEADERBOARD, new LeaderboardStats(LEADERBOARD_NUMBER_OF_GAMES + 1,
                                                                                 new LeaderboardStats.Rating(100, 10))),
                                        null), playerRegistry.getDirtyPlayerInfoIdMap().get(PLAYER_ID));
        }

        @Test
        void testRatingUpdateOnNewLeaderboardCountsFirstGame() {
            String otherLeaderboard = "other";

            playerRegistry.handleRatingUpdate(new RatingUpdate(GAME_ID, PLAYER_ID, otherLeaderboard, 100, 10));

            assertEquals(Map.of(LEADERBOARD, LEADERBOARD_STATS, otherLeaderboard,
                                new LeaderboardStats(1, new LeaderboardStats.Rating(100, 10))),
                         playerRegistry.getDirtyPlayerInfoIdMap().get(PLAYER_ID).ratings());
        }

        @Test
        void testRatingUpdateOfOtherPlayerIsIgnored() {
            playerRegistry.getDirtyPlayerInfoIdMap().clear();

            playerRegistry.handleRatingUpdate(new RatingUpdate(GAME_ID, PLAYER_ID + 1, LEADERBOARD, 100, 10));

            assertThat(playerRegistry.getDirtyPlayerInfoIdMap().keySet(), hasSize(0));
        }

        @Test
        void testUpdatePlayerAvatar() {
            int avatarId = 2;
            String url = "other";
            String description = "other avatar";
            when(playerTrackerRepository.findAvatar(avatarId)).thenReturn(Optional.of(new Avatar(url, description)));

            playerRegistry.handlePlayerAvatar(new PlayerAvatarUpdate(PLAYER_ID, avatarId));

            assertEquals(new PlayerInfo(PLAYER_ID, PLAYER_NAME, CLAN_TAG, new AvatarInfo(url, description), COUNTRY,
                                        Map.of(LEADERBOARD, LEADERBOARD_STATS), null),
                         playerRegistry.getDirtyPlayerInfoIdMap().get(PLAYER_ID));

            playerRegistry.handlePlayerAvatar(new PlayerAvatarUpdate(PLAYER_ID, null));

            assertEquals(new PlayerInfo(PLAYER_ID, PLAYER_NAME, CLAN_TAG, null, COUNTRY,
                                        Map.of(LEADERBOARD, LEADERBOARD_STATS), null),
                         playerRegistry.getDirtyPlayerInfoIdMap().get(PLAYER_ID));
        }

        @Test
        void testExpiredSession() {
            playerRegistry.handlePlayerSessionStatus(new PlayerSessionState(PLAYER_ID, SESSION_ID, IP_ADDRESS,
                                                                            new PlayerSessionState.State.Existing(
                                                                                   Duration.ofNanos(-1), USER_AGENT)));

            playerRegistry.removeExpiredSessions();

            assertFalse(player.hasSession(SESSION_ID));
            assertEquals(new PlayerInfo(PLAYER_ID, PLAYER_NAME, CLAN_TAG, AVATAR_INFO, COUNTRY,
                                        Map.of(LEADERBOARD, LEADERBOARD_STATS), PlayerInfo.State.OFFLINE),
                         playerRegistry.getDirtyPlayerInfoIdMap().get(PLAYER_ID));
            assertThat(playerRegistry.getSessionMap().keySet(), hasSize(0));
        }

        @Test
        void testNoExpiredSession() {
            playerRegistry.removeExpiredSessions();

            assertThat(playerRegistry.getDirtyPlayerInfoIdMap().keySet(), hasSize(0));
            assertThat(playerRegistry.getSessionMap().keySet(), contains(SESSION_ID));
            assertTrue(player.hasSession(SESSION_ID));
        }
    }

    static class ClockProducer {
        @Produces
        Clock clock() {
            return Clock.fixed(INSTANT, ZoneOffset.UTC);
        }
    }
}
