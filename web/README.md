# web

The demo page for raft-consensus, deployed on Vercel. It replays `public/trace.json`, one run of the
Java simulator recorded by `TraceTest` in `raft-core`. The build there fails if the file drifts from
what the simulator produces, so regenerate it after changing node or simulator code:

```bash
mvn -pl raft-core test -Dtest=TraceTest -Dsim.writeTrace=true
```

```bash
npm ci
npm run dev     # http://localhost:3000
npm run build
npm run lint
```
