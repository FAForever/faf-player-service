package com.faforever.server.player;

import jakarta.enterprise.context.ApplicationScoped;

/// Exposes the package-private [PlayerRegistry] to the integration tests. They run the scheduled update themselves,
/// because the scheduler is disabled in tests.
@ApplicationScoped
public class PlayerRegistryTestAccess {

    private final PlayerRegistry playerRegistry;

    PlayerRegistryTestAccess(PlayerRegistry playerRegistry) {
        this.playerRegistry = playerRegistry;
    }

    public boolean hasSession(long sessionId) {
        return playerRegistry.getSessionMap().containsKey(sessionId);
    }

    public boolean isDirty(int playerId) {
        return playerRegistry.getDirtyPlayerInfoIdMap().containsKey(playerId);
    }

    /// Returns whether any player was dirty, so whether a `player_info` message for everyone was published.
    public boolean sendUpdateForDirtyPlayers() {
        boolean anyDirty = !playerRegistry.getDirtyPlayerInfoIdMap().isEmpty();
        playerRegistry.sendUpdateForDirtyPlayers();
        return anyDirty;
    }
}
