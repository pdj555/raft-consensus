# Raft Consensus

Raft leader election and log replication in Java 21, tested by deterministic simulation.

```bash
mvn verify
```

That runs the unit tests and 10,000 simulated clusters: 5,000 seeds each of 3 and 5 nodes, about
5 seconds on four cores.

## Simulation

Each run puts a real `DefaultRaftNode` per member on one thread and simulated time. For ten seconds
the network drops up to 20% of messages, duplicates up to 10%, and reorders them with 1 to 64 ms
delays, while nodes crash, restart from storage, and get partitioned. Then the faults stop: within
five seconds a leader must commit a new proposal and every node must apply every command a client
was told had committed.

After every event the checker asserts the safety properties from the Raft paper:

- Election Safety: at most one leader per term.
- Log Matching: logs that share an entry's index and term agree up to it.
- Leader Completeness: a new leader holds every committed entry.
- State Machine Safety: no two nodes apply different commands at the same position.

A seed fixes the whole run, so a failure replays exactly, with a trace of every message:

```bash
mvn -pl raft-core test -Dtest=SimulationTest#replay -Dsim.seed=477 -Dsim.size=5
mvn -pl raft-core test -Dtest=SimulationTest#sweep -Dsim.seeds=50000   # 100,000 runs, passes
```

## Bugs it found

On the original node, 332 of 400 runs (seeds 1 to 200 at both sizes) failed. Each fix has a
regression test in `DefaultRaftNodeTest`.

| Bug | First failing run |
| --- | --- |
| A duplicated vote counted twice, so a minority elected a leader | seed 1, 5 nodes |
| Term, vote and log lived only in memory; a restart erased committed entries | seed 1, 3 nodes |
| A deposed leader acknowledged a proposal another leader had overwritten | seed 5, 3 nodes |
| `nextIndex` and `matchIndex` carried over from an earlier term | seed 477, 5 nodes |

Two more came from reading the code, and no seed reaches them. Reordered replies moved a follower's
progress backwards, which costs resends, not safety. A follower vouched for log entries the request
never checked, which is harmless only because this leader always sends its whole suffix.

## Layout

```text
raft-core/       DefaultRaftNode, RaftLog, RaftStorage; the simulator lives in src/test
raft-transport/  Netty TCP transport with protobuf frames
web/             demo page that replays one recorded run (seed 305)
```

The node runs on a single-threaded `ScheduledExecutorService`. Its clock, random source, scheduler
and storage are constructor arguments. In production that is a virtual-thread scheduler and
`System.nanoTime`; in the simulator it is a scheduler on simulated time, a seeded
`SplittableRandom`, and a `MemoryStorage` that outlives the node. The node writes term, vote and log
through `RaftStorage` before it sends any message that depends on them.

`web/public/trace.json` is recorded by `TraceTest`, which fails the build if the file no longer
matches what the simulator produces. Regenerate it with
`mvn -pl raft-core test -Dtest=TraceTest -Dsim.writeTrace=true`.

## Limits

- `MemoryStorage` is the only storage. There is no disk store, so a process restart loses state.
- No snapshots or log compaction, no membership changes, no read path.
- The simulator samples fault schedules at random. Passing seeds are evidence, not proof. Messages
  are lost whole, never corrupted, and a crash lands between event-loop tasks.

MIT · [LICENSE](LICENSE)
