// Shape of public/trace.json, written by TraceTest in raft-core from one seeded simulator run.

export type Trace = {
  seed: number;
  nodes: number;
  sampleMs: number;
  durationMs: number;
  checks: number;
  committed: number;
  leaderTerms: number;
  violation: string | null;
  frames: number[][];
  messages: [number, number, number, number, number][];
  events: [number, string][];
};

export type NodeState = "down" | "follower" | "candidate" | "leader";

export type NodeView = {
  id: number;
  state: NodeState;
  term: number;
  lastIndex: number;
  commitIndex: number;
};

export type Frame = {
  time: number;
  checks: number;
  committed: number;
  partitionMask: number;
  nodes: NodeView[];
};

const STATES: NodeState[] = ["down", "follower", "candidate", "leader"];

export const MESSAGE_KINDS = [
  "RequestVote",
  "vote granted",
  "vote denied",
  "heartbeat",
  "AppendEntries",
  "AppendEntries reply",
] as const;

export function frameAt(trace: Trace, time: number): Frame {
  const index = Math.min(trace.frames.length - 1, Math.max(0, Math.floor(time / trace.sampleMs)));
  const row = trace.frames[index];
  const nodes: NodeView[] = [];
  for (let i = 0; i < trace.nodes; i++) {
    const base = 4 + 4 * i;
    nodes.push({
      id: i,
      state: STATES[row[base]],
      term: row[base + 1],
      lastIndex: row[base + 2],
      commitIndex: row[base + 3],
    });
  }
  return { time: row[0], checks: row[1], committed: row[2], partitionMask: row[3], nodes };
}

export function side(frame: Frame, node: number): number {
  return (frame.partitionMask >> node) & 1;
}
