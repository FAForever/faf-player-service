package com.faforever.server.player;

import com.faforever.server.player.dto.Avatar;
import com.faforever.server.player.dto.LeaderboardRating;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

class Player {

    @Getter
    private final int id;
    @Getter
    private final String username;
    @Getter
    private final @Nullable String clan;

    @Getter
    @Setter(AccessLevel.PACKAGE)
    private String country = "";
    @Getter
    private @Nullable Avatar avatar;

    private final Set<Long> sessionIds = ConcurrentHashMap.newKeySet();
    private final Map<String, LeaderboardRating> leaderboardRatings = new ConcurrentHashMap<>();

    Player(int id, String username, @Nullable String clan, @Nullable String avatarUrl,
           @Nullable String avatarDescription) {
        this.id = id;
        this.username = username;
        this.clan = clan;
        this.avatar = avatarUrl != null && avatarDescription != null ? new Avatar(avatarUrl, avatarDescription) : null;
    }

    void updateLeaderboardRatings(Collection<LeaderboardRating> leaderboardRatings) {
        for (LeaderboardRating leaderboardRating : leaderboardRatings) {
            this.leaderboardRatings.put(leaderboardRating.leaderboard(), leaderboardRating);
        }
    }

    /// Applies the new rating from one rated game, so the leaderboard's game count goes up by one.
    void applyRatedGame(String leaderboard, double mean, double deviation) {
        leaderboardRatings.compute(leaderboard, (_, current) -> new LeaderboardRating(leaderboard,
                                                                                      current == null ?
                                                                                      1 :
                                                                                      current.totalGames() + 1, mean,
                                                                                      deviation));
    }

    Set<LeaderboardRating> getLeaderboardRatings() {
        return Set.copyOf(leaderboardRatings.values());
    }


    void setAvatar(Avatar avatar) {
        if (Objects.equals(avatar, this.avatar)) {
            return;
        }

        this.avatar = avatar;
    }

    void clearAvatar() {
        if (this.avatar == null) {
            return;
        }

        this.avatar = null;
    }

    void addSession(long sessionId) {
        sessionIds.add(sessionId);
    }

    void removeSession(long sessionId) {
        sessionIds.remove(sessionId);
    }

    boolean hasAnySession() {
        return !sessionIds.isEmpty();
    }

    boolean hasSession(long sessionId) {
        return sessionIds.contains(sessionId);
    }
}
