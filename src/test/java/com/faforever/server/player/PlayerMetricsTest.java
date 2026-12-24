package com.faforever.server.player;

import com.faforever.server.message.client.dto.PlayerInfo;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.quarkus.test.component.QuarkusComponentTest;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

@QuarkusComponentTest
class PlayerMetricsTest {

    private static final Instant INSTANT = Instant.now();

    @Inject
    PlayerMetrics playerMetrics;

    @Inject
    MeterRegistry meterRegistry;

    @Test
    void testOnlinePlayersGauge() {
        Map<Integer, Player> onlinePlayers = new HashMap<>();
        playerMetrics.monitorOnlinePlayers(onlinePlayers);

        assertEquals(0, gaugeValue(PlayerMetrics.PLAYERS, "online"));

        onlinePlayers.put(1, new Player(1, "one", null, null, null));
        onlinePlayers.put(2, new Player(2, "two", null, null, null));

        assertEquals(2, gaugeValue(PlayerMetrics.PLAYERS, "online"));
    }

    @Test
    void testDirtyPlayersGauge() {
        Map<Integer, PlayerInfo> dirtyPlayers = new HashMap<>();
        playerMetrics.monitorDirtyPlayers(dirtyPlayers);

        assertEquals(0, gaugeValue(PlayerMetrics.PLAYERS, "dirty"));

        dirtyPlayers.put(1, new PlayerInfo(1, "one", null, null, null, Map.of(), null));

        assertEquals(1, gaugeValue(PlayerMetrics.PLAYERS, "dirty"));
    }

    @Test
    void testSessionGauges() {
        Map<Long, PlayerRegistry.SessionDetails> sessions = new HashMap<>();
        playerMetrics.monitorSessions(sessions);

        assertEquals(0, gaugeValue(PlayerMetrics.SESSIONS, "online"));
        assertEquals(0, gaugeValue(PlayerMetrics.SESSIONS, "expired"));

        sessions.put(1L, new PlayerRegistry.SessionDetails(1, INSTANT.plus(Duration.ofSeconds(1))));
        sessions.put(2L, new PlayerRegistry.SessionDetails(1, INSTANT));
        sessions.put(3L, new PlayerRegistry.SessionDetails(2, INSTANT.minus(Duration.ofSeconds(1))));

        assertEquals(3, gaugeValue(PlayerMetrics.SESSIONS, "online"));
        assertEquals(1, gaugeValue(PlayerMetrics.SESSIONS, "expired"));
    }

    private double gaugeValue(String name, String state) {
        return meterRegistry.get(name).tag(PlayerMetrics.STATE_TAG, state).gauge().value();
    }

    // A client proxy would not forward MeterRegistry's final methods, so the gauges would land on the proxy instance.
    @Singleton
    static class TestMeterRegistry extends SimpleMeterRegistry {}

    static class ClockProducer {
        @Produces
        Clock clock() {
            return Clock.fixed(INSTANT, ZoneOffset.UTC);
        }
    }
}
