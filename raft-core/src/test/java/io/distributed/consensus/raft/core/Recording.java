package io.distributed.consensus.raft.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Captures one simulation run for the web replay: cluster state every {@link #SAMPLE_MILLIS}, every delivered
 * message, and the faults and elections in between. Serialized by hand so the output is byte-for-byte stable.
 */
final class Recording {

    static final long SAMPLE_MILLIS = 20;

    private final List<long[]> frames = new ArrayList<>();
    private final List<long[]> messages = new ArrayList<>();
    private final List<String> events = new ArrayList<>();
    private long nextSample;

    /** Records a frame for every sample time before {@code time}, reading the state as of now. */
    void sampleBefore(final long time, final Simulation sim) {
        while (nextSample < time) {
            frames.add(sim.frame(nextSample));
            nextSample += SAMPLE_MILLIS;
        }
    }

    void message(final long sentAt, final long deliveredAt, final int from, final int to, final RaftMessage message) {
        final int kind = switch (message) {
            case RequestVoteRequest m -> 0;
            case RequestVoteResponse m -> m.voteGranted() ? 1 : 2;
            case AppendEntriesRequest m -> m.entries().isEmpty() ? 3 : 4;
            case AppendEntriesResponse m -> 5;
        };
        messages.add(new long[] {sentAt, deliveredAt, from, to, kind});
    }

    void event(final long time, final String text) {
        events.add("[" + time + "," + quote(text) + "]");
    }

    String toJson(final Simulation.Result result) {
        final StringBuilder json = new StringBuilder();
        json.append("{\"seed\":").append(result.seed())
                .append(",\"nodes\":").append(result.size())
                .append(",\"sampleMs\":").append(SAMPLE_MILLIS)
                .append(",\"durationMs\":").append(nextSample - SAMPLE_MILLIS)
                .append(",\"checks\":").append(result.checks())
                .append(",\"committed\":").append(result.committed())
                .append(",\"leaderTerms\":").append(result.leaders())
                .append(",\"violation\":").append(result.violation() == null ? "null" : quote(result.violation()))
                .append(",\n\"frameFields\":\"time,checks,committed,partitionMask,then per node: state(0 down,"
                        + " 1 follower, 2 candidate, 3 leader),term,lastIndex,commitIndex\"")
                .append(",\n\"messageFields\":\"sentAt,deliveredAt,from,to,kind(0 RequestVote, 1 vote granted,"
                        + " 2 vote denied, 3 heartbeat, 4 AppendEntries, 5 AppendEntries reply)\"");
        appendRows(json, "frames", frames);
        appendRows(json, "messages", messages);
        json.append(",\n\"events\":[\n").append(String.join(",\n", events)).append("\n]}\n");
        return json.toString();
    }

    private static void appendRows(final StringBuilder json, final String name, final List<long[]> rows) {
        json.append(",\n\"").append(name).append("\":[\n");
        for (int r = 0; r < rows.size(); r++) {
            json.append(r == 0 ? "[" : ",\n[");
            final long[] row = rows.get(r);
            for (int c = 0; c < row.length; c++) {
                json.append(c == 0 ? "" : ",").append(row[c]);
            }
            json.append(']');
        }
        json.append("\n]");
    }

    private static String quote(final String text) {
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }
}
