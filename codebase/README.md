# Multi-Agent Snow Plowing Planner for Calgary — codebase

Java 17 / JADE implementation of the system designed with the Gaia methodology in
`../Assignments/SENG_696_Project_Proposal_Assignment_1.pdf` (A1, proposal) and
`../Assignments/SENG_696_Project_Proposal_Assignment_2.pdf` (A2, detailed design).
Section references such as "A2 §11.2" point into those documents.

**Status:** the platform, all five agent types, the shared environment, input loading and
validation, logging and the live monitor work end to end. The Route Planner builds and
independently validates depot-to-depot packages, the Orchestrator auctions them to the Plows
with the Contract Net, and the Plows drive and plow them tick by tick until the event closes.
Hazard scoring, plan repair after a failure, and new snow generations are still stubs marked
`TODO(A2 §…)`.

## Quick start

```bash
cd codebase
scripts/setup.sh                 # one time: JDK 17, Maven, JADE into .tools/ and lib/, then builds
scripts/run.sh                   # run with the GUI (see "The GUI" below)
scripts/run.sh --headless        # console + CSV + SQLite only
scripts/run.sh --help            # all options
```

Run the tests:

```bash
source scripts/env.sh            # puts the project's JDK and Maven on PATH
mvn test
```

Requirements: Linux or macOS, `bash`, `curl`, `git`, `python3` (only used by setup to read the
JDK download metadata), internet access for the first setup. Nothing is installed outside
`codebase/`: the JDK, Maven and the Maven repository live in `.tools/` (git-ignored).

### About the JADE jar

JADE is not on Maven Central, so `scripts/setup.sh` puts it at `lib/jade.jar`:

1. If `lib/jade.jar` already exists it is used as is.
2. Otherwise it tries the official JADE 4.6.0 jar from `jade.tilab.com`.
3. If that site is unreachable, it builds JADE from the official source at
   `gitlab.com/jade-project/jade` (version 4.5.3, pinned commit).

`lib/JADE_VERSION` records which one was used. The agent, behaviour, protocol and content
APIs used here are the same in 4.5.3 and 4.6.0. To use 4.6.0 exactly, download it from
<https://jade.tilab.com>, copy its `jade.jar` to `lib/jade.jar`, write `4.6.0` into
`lib/JADE_VERSION`, and rebuild.

## What a run does today

1. Loads and validates the three JSON inputs (`data/sample/`); invalid input is rejected
   before any agent starts (A2 T1).
2. Starts one JADE main container (platform `calgary`) and the agents, in order: `weather`;
   `planner`, `hazard-monitor`, `plow-1..n`; `orchestrator`. Each registers its DF service.
3. Waits until the Orchestrator and Hazard Monitor have subscribed to the weather feed.
4. Runs the common clock (1 tick = 60 simulated s). Each tick:
   - **Weather** adds scripted snowfall to the World and publishes one `WeatherAvailable`
     INFORM per subscriber (FIPA Subscribe).
   - **Orchestrator** opens `event-01` when the forecast reaches 2 cm, creates one service
     demand per required pass, freezes a planning snapshot and sends `RequestPlan`
     (FIPA Request with a `ComputePlan` action).
   - **Planner** agrees, builds greedy depot-to-depot packages per priority class (directed
     Dijkstra, salt capacity, blocked edges deferred), checks them with an independent
     validator, and returns `PlanReady` with every package and step, or an explicit FAILURE.
     On the sample: 5 packages covering all 72 passes, built and validated in about 20 ms.
   - **Orchestrator** discards stale results and publishes the validated plan on the route
     board, then **auctions** the packages one at a time (FIPA Contract Net), class 1 first.
     A lower class is announced only after every higher-class package is awarded (the award
     gate, FR6).
   - **Plows** answer each CFP with an honest bid (deadhead distance to the first pass, plus
     a refill penalty when their salt is short) or refuse (busy, failed, stale plan). The
     lowest bid wins; equal bids go to the lower Plow ID. The award is committed on the route
     board, the winner gets accept-proposal, the others reject-proposal. A package nobody
     can take waits until a Plow finishes (or the retry tick).
   - **Plows** then drive their package with 60 s of budget per tick (a step that does not
     fit carries over), check the route board and blocked edges before entering each street,
     commit one receipt per completed pass in the World, use salt, refill at the depot when a
     package needs more than is left, and stream a `ProgressRecorded` per pass to the
     Orchestrator. Back at the depot they send the Contract Net's final `(done …)` result.
   - **Orchestrator** reconciles the receipts, records when each priority class is complete
     (T1, T2), and closes the event when every pass is done and every Plow is back.
     On the sample with 3 plows: class 1 done at about tick 44, class 2 at about tick 78,
     event closed at about tick 83.
   - **Hazard Monitor** receives the official incidents and clearances in the weather feed.
   - A scripted breakdown moves a Plow to Failed; if it held a package, it reports FAILURE
     with the unfinished passes (re-planning them is the next step).
5. At the horizon, writes the outcome (`CLOSED`, or `INCOMPLETE` with the outstanding count)
   and the metrics: coverage, T1/T2/T3, distance driven, deadhead ratio, award and completion
   order.

## The GUI (monitor window)

### Running it

```bash
cd codebase
scripts/run.sh                    # opens the window; the run starts as soon as the agents are up
scripts/run.sh --plows 6          # same with the 6-plow fleet
scripts/run.sh --tick-ms 50       # faster clock (default 200 ms per tick; also adjustable in the window)
scripts/run.sh --dark             # start in dark mode (toggle in the window)
```

The window stays open after the run finishes; close it to exit. Closing it during a run
stops the clock early, and the logs and metrics are still written.

**Where to run it.** The window needs a desktop display:

- **System terminal** (e.g. GNOME Terminal): works directly.
- **VS Code installed as a Flatpak** (your setup): its built-in terminal is sandboxed and
  has no display. `run.sh` detects this and relaunches itself on the host desktop through
  `flatpak-spawn --host`, so the window still opens. If that is not allowed on your system,
  run the same command from a system terminal instead. To turn the relaunch off, set
  `SNOWPLOW_NO_HOST_RELAUNCH=1`.
- **No display at all** (SSH, CI): the run continues headless. `--snapshot file.png` still
  renders the GUI to images (see below).

### What it shows

A modern Swing GUI ([FlatLaf](https://www.formdev.com/flatlaf/) look and feel, Inter font,
light and dark themes) that shows the agents rather than describing them:

- **Top bar:** Pause/Resume, a speed slider, and a ☾ Dark / ☀ Light toggle (`--dark` starts dark).
- **Figure tiles:** simulated time (with run progress), snow-event state, passes done (progress
  bar), route plan (packages driving / done / queued), fleet health (turns red with ✕ when a
  plow fails) and snow fallen.
- **Agents (left):** one card per agent with its **avatar**, a status ring (blue = active,
  grey = idle, red ✕ = failed), a state chip, ↑ sent / ↓ received message counters and its
  latest detail. Cards glow when the agent sends or receives a message.
- **Live network tab:** the agent society laid out like the acquaintance model (A2 Figure 2):
  Orchestrator in the centre, Weather / Planner / Hazard Monitor above, Plows below. Every
  ACL message **flies along its link** as a dot: blue = asking (request, cfp, subscribe,
  propose), aqua = answering (inform, agree, accept), red ✕ = refuse / failure. Important
  messages show a short label (e.g. `cfp ExecutePackage`, `propose BidOffered`); each
  auction is visible as a fan of CFPs out to the plows and bids coming back. A green ring
  around a plow fills as it completes the passes of its package. The number on each link
  counts its messages and the link thickens with traffic.
- **District map tab:** directed streets (one lane per direction, darker and thicker = higher
  priority), the depot, the plows as avatars **moving along the streets** they are driving,
  streets turning green (✓) as their passes are done, blocked (✕) streets, and the route of
  the package selected in the **route board** below it (solid = plowing, dashed = deadhead).
  The route board shows each package's status (Open / Awarded / Completed), its holder and
  passes done. Hover streets and plows for details.
- **Message log tab:** the full ACL message table with filters, and the complete envelope and
  FIPA-SL content of the selected message (the textual detail lives here).
- **Activity (right):** a timeline of decisions, each with the deciding agent's avatar.

Avatars are vector drawings (`ui/AgentAvatar`): a hub for the Orchestrator, a route pin for
the Route Planner, a radar for the Hazard Monitor, a snow cloud for Weather, and a plow truck
with its number for each Plow. They need no image files and scale to any size.

The GUI is one consumer of the same activity stream that writes the CSV log and the SQLite
store, so the window and the logs always agree. Plow positions come from the `PlowState`
each Plow publishes into the World; only that Plow writes its own entry.

`--snapshot out.png` renders the GUI when the run ends, which works without a display
(handy for reports). It writes `out.png` (live network), `out-map.png` (district map) and
`out-messages.png` (message log). The JADE RMA and Sniffer are still available with `--rma`
and `--sniffer`.

## Outputs

| File | Content |
|---|---|
| `output/<runId>/events.csv` | Append-only run log (A2 §10.4 LogRecord): every message, state change, decision |
| `output/<runId>/metrics.txt` | Run identity, input hashes, seed, outcome, messages per protocol, configuration |
| `output/snowplow.db` | SQLite: `simulation_run` and `log_record` tables for all runs |

Runtime state stays in memory as the design requires (A2 §10.1). SQLite is an output index
only, for querying and comparing runs, e.g.
`sqlite3 output/snowplow.db "select run_id, outcome from simulation_run"`.

## Configuration

`config/run.properties` holds every launch parameter (A2 §1.2, NFR9): input files, tick
pacing, forecast trigger, planning budget, protocol deadlines, auction retry ticks, bid refill
penalty, hazard weights/thresholds.
Override any key with `--set key=value`, or use the shortcuts in `--help`
(`--plows 3|6`, `--ticks N`, `--tick-ms N`, `--scenario FILE`, …).

## Input formats (A2 §10.6)

All files are UTF-8 JSON with `"formatVersion": 1`.

**Network** (`data/sample/district-grid.json`): a synthetic 5×5 directed grid (A2 §12.2
fallback) with 72 directed edges, 56 of them required (72 pass demands).

```json
{ "formatVersion": 1, "name": "…",
  "depot": { "depotId": 1, "nodeId": 1 },
  "nodes": [ { "nodeId": 1, "lon": -114.09, "lat": 51.04 } ],
  "edges": [ { "edgeId": 1, "from": 1, "to": 2, "twin": 2, "lengthM": 400.0,
               "priority": 1, "passes": 2, "saltKgPerPass": 24.0,
               "geometry": [[-114.09, 51.04], [-114.0843, 51.04]] } ] }
```

`twin` is optional and must be reciprocal. `priority` is 1–3. `passes: 0` marks a connector
that is never serviced.

**Fleet** (`fleet-3.json`, `fleet-6.json`):
`{ "formatVersion": 1, "plowIds": [1,2,3], "capacityKg": 400, "travelSpeedMps": 11.1, "serviceSpeedMps": 6.9, "refillSeconds": 600 }`

**Scenario** (`storm-6h.json`): `seed`, `tickSeconds`, `horizonTicks`, and sparse `ticks`
entries. A tick without an entry has zero snowfall and keeps the previous forecast.

```json
{ "tick": 150, "snowfallCm": 0.5, "forecastCm": 5.5,
  "incidents":  [ { "occurrenceId": "occ-stall-1", "edgeId": 4, "category": "STALLED_VEHICLE",
                    "severity": "HIGH", "detection": "OFFICIAL_FEED", "note": "…" } ],
  "clearances": [ { "occurrenceId": "occ-stall-1", "edgeId": 4 } ],
  "breakdowns": [ 2 ] }
```

`category` is `ICE | COLLISION | STALLED_VEHICLE | OBSTRUCTION`; `severity` is
`LOW | MODERATE | HIGH | CRITICAL`; `detection` is `OFFICIAL_FEED` (published by Weather) or
`PLOW_SENSOR` (sensed by a Plow on that edge).

## Layout

```
codebase/
  config/run.properties        launch parameters
  data/sample/                 network, 3/6-plow fleets, 6-hour storm
  scripts/setup.sh run.sh env.sh
  src/main/java/ca/ucalgary/seng696/snowplow/
    bootstrap/    Main, RunConfiguration, AgentLauncher, RunContext
    agents/       SnowAgent (common pipeline) + the five agent types
    behaviours/   protocol sessions (Subscribe, Request, Contract Net, Propose, streams), tick dispatch
    ontology/     SnowOntology-v1 (BeanOntology) and vocabulary
    domain/       network, fleet, scenario, demand, packages, assignments, hazards
    environment/  World, WorldSnapshot, CoverageLedger, RouteBoard, EdgeSnowState
    planning/     GreedyPackageBuilder, ShortestPaths, PlanningDeadline, PlanResult
    allocation/   AwardPolicy (auction order + award gate, winner selection)
    execution/    RouteExecution (one package on a tick budget: residual time, entry guard)
    validation/   InputValidator, IndependentPlanValidator, ValidationReport
    simulation/   ClockService, ScenarioReader, TickNotice, ExperimentRunner (stub)
    io/           InputLoader, EventLogWriter (CSV), SqliteRunStore, MetricsWriter
    monitoring/   ActivityBus + sinks, ObservedMessageQueue (captures delivered ACL)
    ui/           MonitorPanel, MonitorFrame, Theme, AgentAvatar, AgentCard, AgentNetworkView,
                  ActivityFeed, KpiTile, DistrictMapView, RouteBoardTableModel
  src/main/resources/db/schema.sql
  src/test/java/…              codec, input validation, scenario replay, shortest paths, package
                               builder (incl. T4), validator mutations, award policy (T5),
                               route execution, route board + receipts (T6), platform smoke
                               test (full event to closure)
```

## Gaia model to code

| Gaia role (A2 Table 4) | Agent class | DF service |
|---|---|---|
| EventCoordinator, HazardReviewer | `agents/OrchestratorAgent` | `snow-coordination` |
| RoutePlanner | `agents/RoutePlannerAgent` | `route-planning` |
| PlowOperator (×3 or ×6) | `agents/PlowAgent` | `plowing` |
| HazardAggregator | `agents/HazardMonitorAgent` | `hazard-monitoring` |
| WeatherProvider | `agents/WeatherAgent` | `weather-feed` |

| Protocol (A2 Table 8) | FIPA / protocol name | Initiator side | Responder side | Status |
|---|---|---|---|---|
| WeatherUpdate | `fipa-subscribe` | `WeatherSubscriber` (O, H) | `WeatherPublisher` (W) | working |
| RequestPlan | `fipa-request` | `PlanRequestBehaviour` (O) | `PlanRequestResponder` (R) | working: validated plans |
| AllocateRoutes | `fipa-contract-net` | `PackageAuctionBehaviour` (O) | `PackageBidResponder` (P) | working: bids, awards, result after depot return |
| ReportProgress | `snow-progress-v1` | `PlowAgent` (P) | `StreamReceiver` (O) | working: one message per completed pass |
| ReportHazard | `snow-observation-v1` | Plow (TODO) | `StreamReceiver` (H) | receiver only |
| ReviewHazard | `fipa-propose` | Monitor (TODO) | `HazardReviewBehaviour` (O) | stub (rejects) |

## Implementation notes

- **Message capture.** JADE makes `Agent.send` final, so each agent installs an
  `ObservedMessageQueue` (via `Agent.createMessageQueue()`) that reports every delivered
  message to the activity stream. Protocol behaviours are unchanged.
- **Clock.** The clock is a runtime service, not an agent. Ticks reach agents through JADE's
  object-to-agent (O2A) queue, so they add no ACL traffic to the Sniffer trace.
- **Ontology encoding.** FIPA-SL encodes predicate arguments by position, so an empty slot
  cannot precede a filled one. Each predicate therefore carries one concept whose slots are
  encoded by name, e.g. `(WeatherAvailable (WeatherReport :runId … :incidentList …))`. A2
  Listing 2 shows named slots directly on the predicate, which JADE's SL codec does not produce.
- **Long Contract Net sessions.** Each CFP gets its own single-session responder
  (`SSResponderDispatcher` + `SSContractNetResponder`), so a Plow can refuse new CFPs while
  its accepted session stays open. The accept state runs a behaviour that only finishes when
  the Plow is back at the depot, and then sends `(done (action … (ExecutePackage …)))` as the
  final result (A2 §6.1). The Orchestrator's `ContractNetInitiator` sets no reply-by on the
  accept, so it waits for that result however long the route takes.
- **Plow execution.** `PlowExecutionFSM` is a JADE `FSMBehaviour` with the states of A2
  Figure 13. Each tick grants a 60 s slice tagged with its tick number; the states spend
  slices, so ticks that arrive in a burst are still spent one at a time and receipts carry
  the right tick. The movement itself is `execution/RouteExecution`, plain Java with unit tests.
- **Agent construction.** Agents are constructed by `AgentLauncher` and handed to JADE with
  `acceptNewAgent`, so each one receives its `RunContext` (World access, configuration,
  activity bus) through the constructor.
