package com.faforever.server.player;

import com.faforever.server.message.client.dto.PlayerInfo;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.enterprise.context.ApplicationScoped;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;

@ApplicationScoped
class PlayerMetrics {

    static final String PLAYERS = "faf.players";
    static final String SESSIONS = "faf.sessions";
    static final String STATE_TAG = "state";

    private final MeterRegistry meterRegistry;
    private final Clock clock;

    PlayerMetrics(MeterRegistry meterRegistry, Clock clock) {
        this.meterRegistry = meterRegistry;
        this.clock = clock;
    }

    void monitorOnlinePlayers(Map<Integer, Player> onlinePlayers) {
        Gauge.builder(PLAYERS, onlinePlayers, Map::size).tag(STATE_TAG, "online").register(meterRegistry);
    }

    void monitorDirtyPlayers(Map<Integer, PlayerInfo> dirtyPlayers) {
        Gauge.builder(PLAYERS, dirtyPlayers, Map::size).tag(STATE_TAG, "dirty").register(meterRegistry);
    }

    void monitorSessions(Map<Long, PlayerRegistry.SessionDetails> sessions) {
        Gauge.builder(SESSIONS, sessions, Map::size).tag(STATE_TAG, "online").register(meterRegistry);
        Gauge.builder(SESSIONS, sessions, this::countExpired).tag(STATE_TAG, "expired").register(meterRegistry);
    }

    private long countExpired(Map<Long, PlayerRegistry.SessionDetails> sessions) {
        Instant now = clock.instant();
        return sessions.values().stream().filter(session -> now.isAfter(session.getExpirationTime())).count();
    }
}
