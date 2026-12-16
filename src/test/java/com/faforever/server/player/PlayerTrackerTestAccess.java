package com.faforever.server.player;

import jakarta.enterprise.context.ApplicationScoped;

/// Exposes the package-private [PlayerTracker] to the integration tests. They run the scheduled update themselves,
/// because the scheduler is disabled in tests.
@ApplicationScoped
public class PlayerTrackerTestAccess {

    private final PlayerTracker playerTracker;

    PlayerTrackerTestAccess(PlayerTracker playerTracker) {
        this.playerTracker = playerTracker;
    }

    public boolean hasSession(long sessionId) {
        return playerTracker.getSessionMap().containsKey(sessionId);
    }

    public boolean isDirty(int playerId) {
        return playerTracker.getDirtyPlayerInfoIdMap().containsKey(playerId);
    }

    /// Returns whether any player was dirty, so whether a `player_info` message for everyone was published.
    public boolean sendUpdateForDirtyPlayers() {
        boolean anyDirty = !playerTracker.getDirtyPlayerInfoIdMap().isEmpty();
        playerTracker.sendUpdateForDirtyPlayers();
        return anyDirty;
    }
}
