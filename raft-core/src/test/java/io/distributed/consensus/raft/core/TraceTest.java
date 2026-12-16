package io.distributed.consensus.raft.core;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/**
 * The web demo replays {@code web/public/trace.json}, one run of the simulator. This test runs that seed again and
 * fails if the file no longer matches, so the page can only show what this code does.
 * {@code -Dsim.writeTrace=true} rewrites the file.
 */
final class TraceTest {

    static final long SEED = 305;
    private static final Path FILE = Path.of("..", "web", "public", "trace.json");

    @Test
    void committedTraceMatchesTheSimulator() throws IOException {
        final Recording recording = new Recording();
        final Simulation.Result result = new Simulation(SEED, 5, null, recording).run();
        assertNull(result.violation());
        final String json = recording.toJson(result);
        if (Boolean.getBoolean("sim.writeTrace")) {
            Files.writeString(FILE, json, StandardCharsets.UTF_8);
        }
        assertTrue(json.equals(Files.readString(FILE, StandardCharsets.UTF_8)),
                "web/public/trace.json is stale: mvn -pl raft-core test -Dtest=TraceTest -Dsim.writeTrace=true");
    }
}
