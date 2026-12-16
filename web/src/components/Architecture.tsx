import { SectionHeader } from "@/components/SectionHeader";

const parts = [
  {
    name: "raft-core",
    tag: "Algorithm",
    description:
      "Leader election and log replication in DefaultRaftNode. Clock, random source, scheduler and storage are injected, so the same node runs on threads or on simulated time.",
  },
  {
    name: "raft-transport",
    tag: "Netty",
    description:
      "TCP transport with protobuf frames. A three-node cluster elects a leader over localhost in its test.",
  },
  {
    name: "Simulation",
    tag: "Tests",
    description:
      "Deterministic cluster simulator. 10,000 seeded runs per build check Election Safety, Log Matching, Leader Completeness, State Machine Safety and that no acknowledged command is lost.",
  },
];

const findings = [
  ["Duplicated vote counted twice", "seed 1, 5 nodes"],
  ["Term, vote and log not persisted", "seed 1, 3 nodes"],
  ["Overwritten proposal acknowledged", "seed 5, 3 nodes"],
  ["Replication state reused across terms", "seed 477, 5 nodes"],
];

export function Architecture() {
  return (
    <section id="architecture" className="section-anchor section-pad border-t border-border bg-bg">
      <div className="section-shell">
        <SectionHeader
          label="Architecture"
          title="Two modules and a simulator"
          description="Storage is an interface with an in-memory implementation. There is no disk store yet."
          aside={
            <a
              href="https://github.com/pdj555/raft-consensus"
              target="_blank"
              rel="noopener noreferrer"
              className="label-caps btn-ghost shrink-0 px-4 py-2"
            >
              Source
            </a>
          }
        />

        <div className="grid gap-3 md:grid-cols-3">
          {parts.map((part) => (
            <article key={part.name} className="panel p-4">
              <div className="flex items-start justify-between gap-3">
                <h3 className="text-[15px] font-medium text-text">{part.name}</h3>
                <span className="label-caps rounded-full border border-border px-2.5 py-0.5 text-[9px]">
                  {part.tag}
                </span>
              </div>
              <p className="mt-3 text-[14px] leading-relaxed text-text-muted">{part.description}</p>
            </article>
          ))}
        </div>

        <div className="mt-8 grid gap-3 lg:grid-cols-2">
          <div className="panel-inset p-5">
            <p className="label-caps mb-3">Bugs the simulator found</p>
            <ul className="text-[13px] leading-[1.9]">
              {findings.map(([bug, seed]) => (
                <li key={bug} className="flex justify-between gap-4 border-b border-border/60 last:border-0">
                  <span className="text-text-muted">{bug}</span>
                  <span className="metric-value shrink-0 text-text-faint">{seed}</span>
                </li>
              ))}
            </ul>
          </div>
          <div className="panel-inset p-5 font-mono">
            <p className="label-caps mb-3">Run it</p>
            <pre className="overflow-x-auto text-[11px] leading-[1.8] text-text-muted">
              <code>
                <span className="text-text-faint">$</span> mvn verify
                {"\n"}
                <span className="text-text-faint"># replay one seed with a full event trace</span>
                {"\n"}
                <span className="text-text-faint">$</span> mvn -pl raft-core test \{"\n"}
                {"    "}-Dtest=SimulationTest#replay -Dsim.seed=305
              </code>
            </pre>
          </div>
        </div>
      </div>
    </section>
  );
}
