"use client";

import { useEffect, useMemo, useRef, useState } from "react";
import { frameAt, side, type Frame, type NodeState, type Trace } from "@/lib/trace";

const SPEEDS = [0.1, 0.25, 1] as const;
const SIZE = 400;
const RADIUS = 140;

function position(i: number, n: number) {
  const angle = -Math.PI / 2 + (2 * Math.PI * i) / n;
  return { x: SIZE / 2 + RADIUS * Math.cos(angle), y: SIZE / 2 + RADIUS * Math.sin(angle) };
}

function connected(frame: Frame, a: number, b: number) {
  return (
    frame.nodes[a].state !== "down" &&
    frame.nodes[b].state !== "down" &&
    side(frame, a) === side(frame, b)
  );
}

const fill: Record<NodeState, string> = {
  leader: "var(--leader)",
  candidate: "var(--candidate)",
  follower: "var(--follower)",
  down: "transparent",
};

function Topology({ trace, frame, time }: { trace: Trace; frame: Frame; time: number }) {
  const n = trace.nodes;
  const inFlight = trace.messages.filter(([sent, delivered]) => sent <= time && time < delivered);

  return (
    <svg viewBox={`0 0 ${SIZE} ${SIZE}`} className="mx-auto block h-auto w-full max-w-[420px]" role="img"
      aria-label={`Cluster at ${(time / 1000).toFixed(2)} seconds`}>
      {frame.nodes.map((a) =>
        frame.nodes.slice(a.id + 1).map((b) => {
          const p = position(a.id, n);
          const q = position(b.id, n);
          const up = connected(frame, a.id, b.id);
          return (
            <line key={`${a.id}-${b.id}`} x1={p.x} y1={p.y} x2={q.x} y2={q.y}
              stroke={up ? "rgba(255,255,255,0.09)" : "rgba(255,255,255,0.03)"}
              strokeDasharray={up ? undefined : "2 6"} strokeWidth="1" />
          );
        }),
      )}

      {inFlight.map(([sent, delivered, from, to, kind], k) => {
        const p = position(from, n);
        const q = position(to, n);
        const f = (time - sent) / Math.max(1, delivered - sent);
        const heartbeat = kind === 3 || kind === 5;
        return (
          <circle key={k} cx={p.x + (q.x - p.x) * f} cy={p.y + (q.y - p.y) * f}
            r={heartbeat ? 2 : 3.2}
            fill={kind === 2 ? "var(--text-faint)" : "var(--text)"}
            opacity={heartbeat ? 0.45 : 0.95} />
        );
      })}

      {frame.nodes.map((node) => {
        const { x, y } = position(node.id, n);
        const down = node.state === "down";
        return (
          <g key={node.id}>
            {node.state === "leader" && (
              <circle cx={x} cy={y} r="22" fill="none" stroke="var(--leader)" strokeOpacity="0.25" />
            )}
            <circle cx={x} cy={y} r={node.state === "leader" ? 12 : 9} fill={fill[node.state]}
              stroke={down ? "var(--text-faint)" : "none"} strokeDasharray={down ? "2 3" : undefined} />
            <text x={x} y={y + (y > SIZE / 2 ? 40 : -30)} textAnchor="middle" fontSize="11"
              fontFamily="var(--font-ibm-plex-mono), monospace"
              fill={down ? "var(--text-faint)" : "var(--text-muted)"}>
              n{node.id} {down ? "down" : `t${node.term}`}
            </text>
          </g>
        );
      })}
    </svg>
  );
}

function NodeTable({ frame }: { frame: Frame }) {
  return (
    <table className="w-full text-left text-[11px]">
      <thead className="text-text-faint">
        <tr>
          {["node", "state", "term", "log", "commit"].map((h) => (
            <th key={h} className="pb-2 font-normal">{h}</th>
          ))}
        </tr>
      </thead>
      <tbody className="metric-value">
        {frame.nodes.map((node) => (
          <tr key={node.id} className={node.state === "down" ? "text-text-faint" : "text-text-muted"}>
            <td className="py-1 text-text">n{node.id}</td>
            <td className={node.state === "leader" ? "text-text" : undefined}>{node.state}</td>
            <td>{node.state === "down" ? "" : node.term}</td>
            <td>{node.state === "down" ? "" : node.lastIndex}</td>
            <td>{node.state === "down" ? "" : node.commitIndex}</td>
          </tr>
        ))}
      </tbody>
    </table>
  );
}

export function ReplayCluster() {
  const [trace, setTrace] = useState<Trace | null>(null);
  const [time, setTime] = useState(0);
  const [playing, setPlaying] = useState(false);
  const [speed, setSpeed] = useState<number>(0.25);
  const last = useRef<number | null>(null);

  useEffect(() => {
    fetch("/trace.json")
      .then((r) => r.json())
      .then((t: Trace) => {
        setTrace(t);
        setPlaying(!window.matchMedia("(prefers-reduced-motion: reduce)").matches);
      })
      .catch(() => setTrace(null));
  }, []);

  useEffect(() => {
    if (!playing || !trace) {
      last.current = null;
      return;
    }
    let frame = 0;
    const step = (now: number) => {
      if (last.current !== null) {
        const dt = (now - last.current) * speed;
        setTime((t) => (t + dt > trace.durationMs ? 0 : t + dt));
      }
      last.current = now;
      frame = requestAnimationFrame(step);
    };
    frame = requestAnimationFrame(step);
    return () => cancelAnimationFrame(frame);
  }, [playing, speed, trace]);

  const frame = useMemo(() => (trace ? frameAt(trace, time) : null), [trace, time]);
  const events = useMemo(
    () => (trace ? trace.events.filter(([t]) => t <= time).reverse() : []),
    [trace, time],
  );
  const elected = events.filter(([, text]) => text.includes("elected")).length;

  return (
    <section id="cluster" className="section-anchor bg-bg">
      <div className="section-shell border-b border-border pb-10 pt-[calc(3.5rem+2.5rem)]">
        <p className="label-caps animate-fade-up">Raft consensus in Java</p>
        <h1 className="hero-title mt-4 animate-fade-up text-text">Raft under fault injection.</h1>
        <p className="hero-lede mt-5 animate-fade-up">
          A recorded run of the cluster simulator: five real nodes, ten seconds of crashes, partitions,
          and dropped, duplicated and reordered messages, then recovery. The safety invariants are checked
          after every event. Every build reruns this seed and fails if the recording drifts.
        </p>
      </div>

      <div className="section-shell py-6">
        {!trace || !frame ? (
          <div className="dashboard-shell p-6 text-text-faint">Loading recording</div>
        ) : (
          <div className="dashboard-shell">
            <div className="flex flex-wrap items-center gap-x-5 gap-y-3 border-b border-border px-4 py-3">
              <button type="button" onClick={() => setPlaying((p) => !p)}
                className="btn-ghost px-3 py-1 text-[11px]" aria-label={playing ? "Pause" : "Play"}>
                {playing ? "pause" : "play"}
              </button>
              <div className="flex items-center gap-1" role="group" aria-label="Playback speed">
                {SPEEDS.map((s) => (
                  <button key={s} type="button" onClick={() => setSpeed(s)} aria-pressed={speed === s}
                    className={`px-2 py-1 text-[11px] transition-colors ${speed === s ? "text-text" : "text-text-faint hover:text-text-muted"}`}>
                    {s}×
                  </button>
                ))}
              </div>
              <span className="metric-value text-text-muted">
                {(time / 1000).toFixed(2)} s <span className="text-text-faint">/ {(trace.durationMs / 1000).toFixed(2)} s</span>
              </span>
              <span className="ml-auto text-text-faint">seed {trace.seed} · {trace.nodes} nodes</span>
            </div>

            <div className="relative border-b border-border px-4 py-3">
              <input type="range" min={0} max={trace.durationMs} step={trace.sampleMs} value={time}
                onChange={(e) => setTime(Number(e.target.value))} aria-label="Simulated time"
                className="w-full accent-white" />
              <div className="pointer-events-none relative mt-1 h-2" aria-hidden="true">
                {trace.events.map(([t, text], k) => (
                  <span key={k} className="absolute top-0 h-2 w-px"
                    style={{
                      left: `${(t / trace.durationMs) * 100}%`,
                      background: text.includes("elected") ? "var(--text-muted)" : "var(--text-faint)",
                    }} />
                ))}
              </div>
            </div>

            <div className="grid divide-y divide-border lg:grid-cols-12 lg:divide-x lg:divide-y-0">
              <div className="p-4 lg:col-span-7">
                <Topology trace={trace} frame={frame} time={time} />
              </div>
              <div className="flex flex-col gap-5 p-4 lg:col-span-5">
                <NodeTable frame={frame} />
                <div className="min-h-[180px] flex-1">
                  <p className="label-caps mb-2">Events</p>
                  <ol className="max-h-[220px] overflow-y-auto text-[11px] leading-relaxed scrollbar-hide">
                    {events.slice(0, 40).map(([t, text], k) => (
                      <li key={`${t}-${k}`} className="flex gap-3 border-b border-border/60 py-1 last:border-0">
                        <span className="metric-value w-12 shrink-0 text-right text-text-faint">
                          {(t / 1000).toFixed(2)}
                        </span>
                        <span className="text-text-muted">{text}</span>
                      </li>
                    ))}
                  </ol>
                </div>
              </div>
            </div>

            <dl className="grid grid-cols-2 gap-px border-t border-border bg-border sm:grid-cols-4">
              {[
                ["invariant checks", frame.checks.toLocaleString("en-US")],
                ["commands committed", frame.committed.toLocaleString("en-US")],
                ["leaders elected", String(elected)],
                ["violations", trace.violation ? "1" : "0"],
              ].map(([label, value]) => (
                <div key={label} className="bg-bg px-4 py-3">
                  <dt className="text-text-faint">{label}</dt>
                  <dd className="metric-value mt-1 text-[15px] text-text">{value}</dd>
                </div>
              ))}
            </dl>
          </div>
        )}
      </div>
    </section>
  );
}
