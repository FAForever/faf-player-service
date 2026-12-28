package com.faforever.server.player;

import com.faforever.server.domain.FriendOrFoeEntity;
import com.faforever.server.geoip.GeoIpService;
import com.faforever.server.interceptor.cdi.MDCInterceptor;
import com.faforever.server.interceptor.cdi.MDCPopulated;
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
import com.faforever.server.micrometer.PlayerSessionStateResolver;
import com.faforever.server.player.dto.Avatar;
import com.faforever.server.player.dto.FriendOrFoe;
import com.faforever.server.player.dto.LeaderboardRating;
import io.micrometer.core.annotation.Timed;
import io.micrometer.core.aop.MeterTag;
import io.quarkus.scheduler.Scheduled;
import io.smallrye.common.annotation.RunOnVirtualThread;
import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.ApplicationScoped;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.eclipse.microprofile.reactive.messaging.Channel;
import org.eclipse.microprofile.reactive.messaging.Emitter;
import org.eclipse.microprofile.reactive.messaging.Incoming;
import org.jspecify.annotations.Nullable;
import org.slf4j.MDC;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.stream.Collectors;

@Slf4j
@ApplicationScoped
class PlayerRegistry {

    // Length of login.user_agent. The client chooses the value, and a longer one would fail the update and the login.
    private static final int MAX_USER_AGENT_LENGTH = 50;

    private final GeoIpService geoIpService;

    private final Emitter<Map<String, String>> playerConnectionsRequestEmitter;
    private final Emitter<OutboundLobbyMessage<LobbyMessage.Server>> outboundLobbyMessageEmitter;

    private final Clock clock;

    private final PlayerTrackerRepository playerTrackerRepository;

    private final String defaultChannelName;

    private final Map<Integer, Player> playerIdMap;

    @Getter
    private final Map<Long, SessionDetails> sessionMap;
    @Getter
    private final Map<Integer, PlayerInfo> dirtyPlayerInfoIdMap;

    PlayerRegistry(GeoIpService geoIpService,
                   @Channel("player-session-request") Emitter<Map<String, String>> playerConnectionsRequestEmitter,
                   @Channel(
                          "lobby-outbound") Emitter<OutboundLobbyMessage<LobbyMessage.Server>> outboundLobbyMessageEmitter,
                   Clock clock, PlayerTrackerRepository playerTrackerRepository,
                   @ConfigProperty(name = "faf.default-channel-name",
                                   defaultValue = "#aeolus") String defaultChannelName, PlayerMetrics playerMetrics) {
        this.geoIpService = geoIpService;
        this.playerConnectionsRequestEmitter = playerConnectionsRequestEmitter;
        this.outboundLobbyMessageEmitter = outboundLobbyMessageEmitter;
        this.clock = clock;
        this.playerTrackerRepository = playerTrackerRepository;
        this.defaultChannelName = defaultChannelName;
        this.playerIdMap = new ConcurrentHashMap<>();
        this.dirtyPlayerInfoIdMap = new ConcurrentHashMap<>();
        this.sessionMap = new ConcurrentHashMap<>();
        playerMetrics.monitorOnlinePlayers(playerIdMap);
        playerMetrics.monitorDirtyPlayers(dirtyPlayerInfoIdMap);
        playerMetrics.monitorSessions(sessionMap);
    }

    @PostConstruct
    void registerExistingPlayers() {
        playerConnectionsRequestEmitter.send(Map.of());
    }

    @Incoming("player-session-state")
    @Timed(value = "faf.player.session.update", histogram = true)
    @MDCPopulated
    @RunOnVirtualThread
    void handlePlayerSessionStatus(@MeterTag(key = "state",
                                             resolver = PlayerSessionStateResolver.class) PlayerSessionState playerSessionStatus) {
        switch (playerSessionStatus.state()) {
            case PlayerSessionState.State.New(
                    Duration secondsToExpiry, PlayerSessionState.UserAgent userAgent
            ) -> {
                Player player = registerPlayerSession(playerSessionStatus.sessionId(), playerSessionStatus.playerId(),
                                                      playerSessionStatus.ipAddress(), userAgent, secondsToExpiry);
                // Not for existing sessions, which the broker sends again when this service restarts.
                playerTrackerRepository.updatePlayerLastLogin(playerSessionStatus.playerId());

                sendWelcomeMessages(playerSessionStatus.sessionId(), player);
                LOG.info("Registered new session");
            }

            case PlayerSessionState.State.Existing(
                    Duration secondsToExpiry, PlayerSessionState.UserAgent userAgent
            ) ->
                    registerPlayerSession(playerSessionStatus.sessionId(), playerSessionStatus.playerId(),
                                          playerSessionStatus.ipAddress(), userAgent, secondsToExpiry);
            case PlayerSessionState.State.Gone() -> unregisterSession(playerSessionStatus.sessionId());
        }
    }

    private Player registerPlayerSession(long sessionId, int playerId, String ipAddress,
                                         PlayerSessionState.@Nullable UserAgent userAgent, Duration secondsToExpiry) {
        LOG.debug("Registering session");
        SessionDetails sessionDetails = sessionMap.computeIfAbsent(sessionId, _ -> new SessionDetails(playerId,
                                                                                                      clock.instant()
                                                                                                           .plus(secondsToExpiry)));
        if (sessionDetails.getPlayerId() != playerId) {
            throw new IllegalStateException(
                    "Session already has an existing player of id %d".formatted(sessionDetails.getPlayerId()));
        }
        sessionDetails.setExpirationTime(clock.instant().plus(secondsToExpiry));

        return playerIdMap.compute(playerId, (id, player) -> {
            if (player == null) {
                player = initializePlayer(id, ipAddress, userAgent);
            }
            player.addSession(sessionId);
            return player;
        });
    }

    private Player initializePlayer(int playerId, String ipAddress,
                                    PlayerSessionState.@Nullable UserAgent userAgent) {
        Player player = playerTrackerRepository.loadPlayer(playerId)
                                               .orElseThrow(() -> new IllegalStateException(
                                                       "No user with id %d".formatted(playerId)));

        playerTrackerRepository.updatePlayerIpAddress(playerId, ipAddress);
        if (userAgent != null) {
            playerTrackerRepository.updatePlayerUserAgent(playerId, truncateUserAgent(userAgent.agent()));
        }

        Collection<LeaderboardRating> leaderboardRatings = playerTrackerRepository.loadPlayerRatings(playerId);

        player.updateLeaderboardRatings(leaderboardRatings);
        player.setCountry(geoIpService.findCountry(ipAddress));
        return player;
    }

    private static @Nullable String truncateUserAgent(@Nullable String agent) {
        return agent == null || agent.length() <= MAX_USER_AGENT_LENGTH ?
               agent :
               agent.substring(0, MAX_USER_AGENT_LENGTH);
    }

    private void sendWelcomeMessages(long sessionId, Player player) {
        Set<String> channels = new HashSet<>();
        channels.add(defaultChannelName);
        if (player.getClan() != null) {
            channels.add("#%s_clan".formatted(player.getClan()));
        }
        if (playerTrackerRepository.isPlayerModerator(player.getId())) {
            channels.add("#moderators");
        }

        Map<FriendOrFoeEntity.Status, Set<Integer>> friendsAndFoes = playerTrackerRepository.loadFriendsAndFoes(
                                                                                                    player.getId())
                                                                                            .stream()
                                                                                            .collect(
                                                                                                    Collectors.groupingBy(
                                                                                                            FriendOrFoe::status,
                                                                                                            Collectors.mapping(
                                                                                                                    FriendOrFoe::subjectId,
                                                                                                                    Collectors.toSet())));

        outboundLobbyMessageEmitter.send(OutboundLobbyMessage.forSession(sessionId,
                                                                         new ConnectionMessage.LoginSuccessResponse(
                                                                                 toPlayerInfo(player),
                                                                                 clock.instant())));
        outboundLobbyMessageEmitter.send(OutboundLobbyMessage.forSession(sessionId,
                                                                         new SocialMessage.SocialInfo(channels,
                                                                                                      friendsAndFoes.getOrDefault(
                                                                                                              FriendOrFoeEntity.Status.FRIEND,
                                                                                                              Set.of()),
                                                                                                      friendsAndFoes.getOrDefault(
                                                                                                              FriendOrFoeEntity.Status.FOE,
                                                                                                              Set.of()))));
        outboundLobbyMessageEmitter.send(OutboundLobbyMessage.forSession(sessionId, new SocialMessage.PlayerInfoList(
                playerIdMap.values().stream().map(this::toPlayerInfo).collect(Collectors.toSet()))));

        markDirty(player);
    }

    private void unregisterSession(long sessionId) {
        LOG.info("Removing session");
        SessionDetails sessionDetails = sessionMap.remove(sessionId);
        if (sessionDetails == null) {
            LOG.warn("No player associated with session");
            return;
        }

        playerIdMap.computeIfPresent(sessionDetails.getPlayerId(), (_, player) -> {
            player.removeSession(sessionId);
            if (!player.hasAnySession()) {
                markDirty(player);
                return null;
            } else {
                return player;
            }
        });

    }

    @Incoming("avatar-updates")
    @Timed(value = "faf.player.avatar", histogram = true)
    void handlePlayerAvatar(PlayerAvatarUpdate playerAvatarUpdate) {
        LOG.info("Updating avatar for player id {} to avatar id {}", playerAvatarUpdate.playerId(),
                 playerAvatarUpdate.avatarId());
        updatePlayer(playerAvatarUpdate.playerId(), player -> {
            if (playerAvatarUpdate.avatarId() == null) {
                player.clearAvatar();
            } else {
                player.setAvatar(playerTrackerRepository.findAvatar(playerAvatarUpdate.avatarId()).orElseThrow());
            }
        });
    }

    @Scheduled(every = "1m", skipExecutionIf = Scheduled.ApplicationNotRunning.class,
               concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    @Timed(value = "faf.player.session.remove", histogram = true)
    void removeExpiredSessions() {
        Instant evaluationTime = clock.instant();

        Set<Long> expiredSessionIds = sessionMap.entrySet()
                                                .stream()
                                                .filter(entry -> evaluationTime.isAfter(
                                                        entry.getValue().getExpirationTime()))
                                                .map(Map.Entry::getKey)
                                                .collect(Collectors.toSet());
        if (expiredSessionIds.isEmpty()) {
            LOG.debug("No expired sessions found");
            return;
        }

        LOG.info("Removing {} expired sessions", expiredSessionIds.size());
        expiredSessionIds.forEach(expiredSessionId -> {
            MDC.put(MDCInterceptor.SESSION_ID, String.valueOf(expiredSessionId));
            SessionDetails sessionDetails = sessionMap.get(expiredSessionId);
            if (sessionDetails != null) {
                MDC.put(MDCInterceptor.PLAYER_ID, String.valueOf(sessionDetails.getPlayerId()));
            }

            unregisterSession(expiredSessionId);

            MDC.remove(MDCInterceptor.SESSION_ID);
            MDC.remove(MDCInterceptor.PLAYER_ID);
        });
    }

    // Not on a virtual thread: it doesn't block, and handling the messages one at a time in arrival order keeps a
    // player's later rating from being overwritten by an earlier one.
    @Incoming("rating-updates")
    @Timed(value = "faf.player.leaderboard.update", histogram = true)
    void handleRatingUpdate(RatingUpdate ratingUpdate) {
        LOG.debug("Updating {} rating of player id {} after game id {}", ratingUpdate.leaderboard(),
                  ratingUpdate.playerId(), ratingUpdate.gameId());
        updatePlayer(ratingUpdate.playerId(),
                     player -> player.applyRatedGame(ratingUpdate.leaderboard(), ratingUpdate.newRatingMean(),
                                                     ratingUpdate.newRatingDeviation()));
    }

    @Scheduled(every = "1s", skipExecutionIf = Scheduled.ApplicationNotRunning.class,
               concurrentExecution = Scheduled.ConcurrentExecution.SKIP)
    @Timed(value = "faf.player.dirty.update", histogram = true)
    void sendUpdateForDirtyPlayers() {
        Map<Integer, PlayerInfo> frozenDirtyPlayers = Map.copyOf(dirtyPlayerInfoIdMap);
        if (frozenDirtyPlayers.isEmpty()) {
            return;
        }
        LOG.debug("Sending player info for {} players", frozenDirtyPlayers.size());

        outboundLobbyMessageEmitter.send(
                OutboundLobbyMessage.forAll(new SocialMessage.PlayerInfoList(frozenDirtyPlayers.values())));

        frozenDirtyPlayers.forEach(dirtyPlayerInfoIdMap::remove);
    }

    void updatePlayer(int playerId, Consumer<Player> updater) {
        playerIdMap.computeIfPresent(playerId, (_, player) -> {
            updater.accept(player);
            markDirty(player);
            return player;
        });
    }

    private void markDirty(Player player) {
        dirtyPlayerInfoIdMap.put(player.getId(), toPlayerInfo(player));
    }

    private PlayerInfo toPlayerInfo(Player player) {
        Map<String, LeaderboardStats> leaderboardStatsMap = player.getLeaderboardRatings()
                                                                  .stream()
                                                                  .collect(Collectors.toMap(
                                                                          LeaderboardRating::leaderboard,
                                                                          leaderboardRating -> {
                                                                              LeaderboardStats.Rating rating = new LeaderboardStats.Rating(
                                                                                      leaderboardRating.mean(),
                                                                                      leaderboardRating.deviation());
                                                                              return new LeaderboardStats(
                                                                                      leaderboardRating.totalGames(),
                                                                                      rating);
                                                                          }));
        PlayerInfo.State state = player.hasAnySession() ? null : PlayerInfo.State.OFFLINE;
        String clan = player.getClan();
        Avatar playerAvatar = player.getAvatar();
        AvatarInfo avatar = playerAvatar == null ?
                            null :
                            new AvatarInfo(playerAvatar.url(), playerAvatar.description());
        return new PlayerInfo(player.getId(), player.getUsername(), clan, avatar, player.getCountry(),
                              leaderboardStatsMap, state);
    }

    @AllArgsConstructor
    @Setter
    @Getter
    static class SessionDetails {
        private final int playerId;
        private Instant expirationTime;
    }
}
