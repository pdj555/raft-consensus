package io.distributed.consensus.raft.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;

/**
 * Seed sweep over three- and five-node clusters. Each seed is a full run of {@link Simulation}: ten seconds of
 * faults, then five seconds to recover. A failure prints the seed and the command that replays it with a trace.
 *
 * <p>{@code -Dsim.seeds=N} sets seeds per cluster size (default 5000). {@code -Dsim.seed=S -Dsim.size=N} with
 * {@code -Dtest=SimulationTest#replay} replays one run and prints every event.
 */
final class SimulationTest {

    private static final long SEEDS = Long.getLong("sim.seeds", 5000);

    @Test
    void sweep() {
        final long started = System.nanoTime();
        final List<Simulation.Result> results = LongStream.rangeClosed(1, SEEDS * 2).parallel()
                .mapToObj(n -> Simulation.run((n + 1) / 2, n % 2 == 1 ? 3 : 5))
                .toList();
        final long millis = (System.nanoTime() - started) / 1_000_000;
        final List<Simulation.Result> failures = results.stream().filter(Simulation.Result::failed).toList();
        final long events = results.stream().mapToLong(Simulation.Result::events).sum();
        final long checks = results.stream().mapToLong(Simulation.Result::checks).sum();
        final long committed = results.stream().mapToLong(Simulation.Result::committed).sum();
        final long leaders = results.stream().mapToLong(Simulation.Result::leaders).sum();
        System.out.printf("simulation: %d runs, %d failed, %d events, %d invariant checks, %d commands committed,"
                + " %d terms with a leader, %d ms%n", results.size(), failures.size(), events, checks, committed,
                leaders, millis);
        assertTrue(failures.isEmpty(), () -> failures.size() + " of " + results.size() + " runs failed:\n"
                + failures.stream().limit(20)
                        .map(r -> "  seed " + r.seed() + ", " + r.size() + " nodes, at " + r.atMillis() + " ms: "
                                + r.violation() + "\n    replay: " + r.replay())
                        .collect(Collectors.joining("\n")));
    }

    @Test
    void sameSeedReplaysTheSameRun() {
        final List<String> first = new ArrayList<>();
        final List<String> second = new ArrayList<>();
        new Simulation(42, 5, first::add).run();
        new Simulation(42, 5, second::add).run();
        assertTrue(first.size() > 1000, "trace too short: " + first.size());
        assertEquals(first, second);
    }

    @Test
    void replay() {
        final Long seed = Long.getLong("sim.seed");
        assumeTrue(seed != null, "set -Dsim.seed to replay one run");
        final Simulation.Result result = new Simulation(seed, Integer.getInteger("sim.size", 5), System.out::println)
                .run();
        assertTrue(!result.failed(), result::violation);
    }
}
