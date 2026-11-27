# Multi-Agent Snow Plowing Planner for Calgary — codebase

Java 17 / JADE implementation of the system designed with the Gaia methodology in
`../Assignments/SENG_696_Project_Proposal_Assignment_1.pdf` (A1, proposal) and
`../Assignments/SENG_696_Project_Proposal_Assignment_2.pdf` (A2, detailed design).
Section references such as "A2 §11.2" point into those documents.

**Status: complete.** Every use case, protocol and acceptance check of A2 is implemented:

- five agent types playing the six Gaia roles;
- a phased common clock;
- validated directed routing with local-search improvement;
- Contract Net allocation behind the priority award gate;
- tick-driven execution with salt and refills;
- snow generations;
- typed hazard evidence with noisy-OR scoring and authorized review;
- the repair transaction (revoke → residual re-plan → re-auction);
- guarded event closure;
- plows joining and leaving;
- a fixed-assignment baseline;
- metrics, a route-board history and an independent log replay;
- an experiment runner, a ~300-edge representative district, and a live Swing monitor.

The 94 tests cover A2 Table 10 (T1–T12) and the codec checks.

## Quick start

```bash
cd codebase
scripts/setup.sh                 # one time: JDK 17, Maven, JADE into .tools/ and lib/, then builds
scripts/run.sh                   # run with the GUI (see "The GUI" below)
scripts/run.sh --headless        # console + CSV + SQLite only
scripts/run.sh --help            # all options
scripts/experiments.sh           # A2 §12.2 experiment matrix → output/experiments/summary.md
scripts/replay.sh output/<runId> # independent log replay of one run (T9)
```

Run the tests (about one minute; nine of them start the real JADE platform):

```bash
source scripts/env.sh            # puts the project's JDK and Maven on PATH
mvn test
```

Requirements: Linux or macOS, `bash`, `curl`, `git`, `python3` (used by setup to read the
JDK download metadata, and by the two data generators), internet access for the first setup.
Nothing is installed outside `codebase/`: the JDK, Maven and the Maven repository live in
`.tools/` (git-ignored).

### About the JADE jar

JADE is not on Maven Central, so `scripts/setup.sh` puts it at `lib/jade.jar`:

1. If `lib/jade.jar` already exists it is used as is.
2. Otherwise it tries the official JADE 4.6.0 jar from `jade.tilab.com`.
3. If that site is unreachable, it builds JADE from the official source at
   `gitlab.com/jade-project/jade` (version 4.5.3, pinned commit).

`lib/JADE_VERSION` records which one was used. The agent, behaviour, protocol and content
APIs used here are the same in 4.5.3 and 4.6.0. To use 4.6.0 exactly, download it from
<https://jade.tilab.com>, copy its `jade.jar` to `lib/jade.jar` and write `4.6.0` into
`lib/JADE_VERSION`.

## What a run does

The bootstrap (A2 §12.4):

1. Validates the three inputs; invalid input is rejected before any agent starts (T1).
2. Starts one JADE main container (platform `calgary`) with Weather, Planner, Hazard Monitor,
   Plows and Orchestrator.
3. Waits for every DF registration, both weather subscriptions, and the Orchestrator's plow
   directory.
4. Runs the clock.

**Six phases per tick.** One tick is 60 simulated seconds. Each tick runs six ordered phases
(A2 §3.4), and after each phase the clock waits until every agent has finished (see
*Phase barrier* below):

| Phase | What happens |
|---|---|
| 1 WEATHER | Weather adds the tick's snowfall once and publishes the same `WeatherAvailable` to both subscribers. Where accumulated snow crosses 2 cm on a street that was cleared, a new snow generation adds its passes. Scripted breakdowns, and plows joining or leaving the fleet, take effect. |
| 2 REVIEW | The Hazard Monitor scores the evidence collected since its last review: Plow observations, and official incidents from the weather feed. It offers new or changed hazards to the Orchestrator as `PublishAssessment` (FIPA Propose). The Orchestrator verifies (confidence ≥ 0.5 or CRITICAL) or dismisses each one and applies the effect once: ice adds one class-1 pass and promotes the street's unfinished work to class 1; other categories block the street. A scripted clearance resolves a block. |
| 3 REPAIR | The repair transaction (A2 §4.2). Receipts are already in World; assignments affected by a new block or an ice promotion are revoked, so their Plows stop at the next edge boundary and drive a validated path back to the depot. Only unfinished work is released, and a new plan revision is due. |
| 4 ALLOCATE | The Orchestrator opens the event at the 2 cm forecast trigger, requests (re-)plans over the residual demand (eq. 6), and auctions the packages one at a time (FIPA Contract Net), class 1 first, behind the award gate (FR6). |
| 5 MOVE | Plows drive with 60 s of budget. Before entering each edge they check that the assignment is still active and the edge is not blocked. They commit one receipt per completed pass, use salt, refill at the depot when needed, and stream `ProgressRecorded`. They sense scripted conditions on the edges they enter and report each occurrence once. A Plow back at the depot sends the Contract Net's final `(done …)`. |
| 6 RECONCILE | Treated ice is resolved, class completion (T_k) and recovery (R_j) are recorded, and the event is closed when every pass is done, every package has ended at the depot, nothing is pending and the storm is over. At the horizon the outcome is INCOMPLETE, with the outstanding work and its causes. |

**The sample storm** (3 plows, `data/sample/storm-6h.json`):

- The event opens at tick 20 with 72 passes, and five snow generations follow.
- Black ice is sensed by plow-1 on edge 15 at tick 143 and verified one tick later. Its extra
  pass is done three ticks after that, and the hazard is resolved.
- A stalled bus (official feed) blocks edge 4 at tick 150; plow-3's affected package is
  revoked and it returns to the depot. The bus is towed at tick 220 and the block is lifted.
- plow-2 breaks down mid-package at tick 200, and its two remaining passes are re-planned and
  re-awarded.
- The event closes at tick 319 with all 302 passes done.

The same run with `--set allocation.policy=fixed` (the baseline) ends INCOMPLETE with 9 passes
never reassigned.

## The GUI (monitor window)

### Running it

```bash
cd codebase
scripts/run.sh                    # opens the window; the run starts as soon as the agents are up
scripts/run.sh --plows 6          # same with the 6-plow fleet
scripts/run.sh --tick-ms 50       # faster clock (default 200 ms per tick; also adjustable in the window)
scripts/run.sh --dark             # start in dark mode (toggle in the window)
scripts/run.sh --network data/calgary/beltline-district.json --scenario data/calgary/storm-6h.json --plows 6
```

The window stays open after the run finishes; close it to exit. Closing it during a run stops
the clock early, and the logs and metrics are still written. Pausing or changing the speed
never changes the results: the run's logic does not depend on wall-clock pacing (T11).

**Where to run it.** The window needs a desktop display:

- **System terminal** (e.g. GNOME Terminal): works directly.
- **VS Code installed as a Flatpak**: its built-in terminal is sandboxed and has no display.
  `run.sh` detects this and relaunches itself on the host desktop through
  `flatpak-spawn --host`. If that is not allowed on your system, run the same command from a
  system terminal instead. To turn the relaunch off, set `SNOWPLOW_NO_HOST_RELAUNCH=1`.
- **No display at all** (SSH, CI): the run continues headless. `--snapshot file.png` still
  renders the GUI to images.

### What it shows

A modern Swing GUI ([FlatLaf](https://www.formdev.com/flatlaf/) look and feel, Inter font, light
and dark themes):

- **Top bar:** Pause/Resume, a speed slider, and a ☾ Dark / ☀ Light toggle.
- **Figure tiles:**
  - simulated time, with run progress;
  - event state;
  - passes done, out of all passes created so far;
  - route plan: packages driving, done and queued;
  - fleet health: failed and returning plows;
  - hazards: active, under review, resolved, and blocked streets;
  - snow fallen, with the passes created by new snow.
- **Agents (left):** one card per agent, showing:
  - its avatar and status ring;
  - a state chip;
  - ↑ sent / ↓ received counters;
  - its latest detail.
- **Live network tab:** the acquaintance model (A2 Figure 2).
  - Every ACL message flies along its link in one of three tones: ask, answer, or ✕ refuse.
  - Labels name the content: `cfp ExecutePackage`, `propose BidOffered`, `propose PublishAssessment`,
    `accept-proposal HazardDecisionRecorded`, `inform ObservationRecorded`, and so on.
  - A green ring around each working plow fills as it completes its package's passes.
- **District map tab:**
  - **Streets:** directed streets by class; streets turn green as their passes are done, and
    blocked streets are drawn red and dashed with ✕.
  - **Plows:** they move along their lanes, show "↩ returning" on a recovery path, and failed
    plows are marked ✕.
  - **Hazards:** a marker on the street with icon and label: ? under review,
    ❄ / ✕ verified, ✓ resolved.
  - **Route board** (below the map): the newest revision plus every still-running package, with
    status, holder and passes done. Tick "Show superseded and ended packages" for the full
    history.
  - **Zoom and pan:** wheel to zoom, drag to pan, double-click to reset. This matters for the
    300-edge district.
- **Message log tab:** the full ACL message table with filters, and the selected message's
  envelope and FIPA-SL content.
- **Activity (right):** a timeline of decisions, each with the deciding agent's avatar.

`--snapshot out.png` renders the GUI when the run ends and works without a display. It writes
`out.png` (live network), `out-map.png` (district map) and `out-messages.png` (message log). The
JADE RMA and Sniffer are available with `--rma` and `--sniffer`.

## Experiments and results (A2 §12.2–12.3)

`scripts/experiments.sh` runs the matrix of A2 Table 11. Each run is a separate headless JVM;
its log is replayed independently, and a table is written to `summary.md` / `summary.csv`. The
matrix is:

- policies: adaptive repair vs the fixed-assignment baseline;
- fleets: 3 vs 6 plows;
- scenarios: the disrupted storm vs the no-disruption control.

Runs are deterministic (T11), so these numbers reproduce exactly.

**Sample grid** (`scripts/experiments.sh`, about 1 minute):

| Scenario | Policy | Plows | Outcome | Coverage | Passes | T1 | T2 | Deadhead | R_j (ticks) |
|---|---|---|---|---|---|---|---|---|---|
| storm | adaptive | 3 | CLOSED | 1.000 | 302/302 | 259 | 313 | 0.544 | ice 1, stall 3, breakdown 53, unblock 33 |
| calm | adaptive | 3 | CLOSED | 1.000 | 310/310 | 295 | 292 | 0.580 | – |
| storm | adaptive | 6 | CLOSED | 1.000 | 330/330 | 300 | 304 | 0.641 | ice 0, stall 5, unblock 1 |
| calm | adaptive | 6 | CLOSED | 1.000 | 329/329 | 293 | 294 | 0.609 | – |
| storm | fixed | 3 | INCOMPLETE | 0.968 | 276/285 | incomplete | incomplete | 0.655 | all censored |
| calm | fixed | 3 | CLOSED | 1.000 | 298/298 | 310 | 310 | 0.652 | – |
| storm | fixed | 6 | INCOMPLETE | 0.997 | 325/326 | incomplete | 313 | 0.636 | ice censored, unblock 13 |
| calm | fixed | 6 | CLOSED | 1.000 | 329/329 | 293 | 294 | 0.613 | – |

**Representative 304-edge district:**

```bash
scripts/experiments.sh --network data/calgary/beltline-district.json \
  --storm data/calgary/storm-6h.json --calm data/calgary/calm-6h.json --out output/experiments-district
```

| Scenario | Policy | Plows | Outcome | Coverage | Passes | Deadhead | R_j (ticks) |
|---|---|---|---|---|---|---|---|
| storm | adaptive | 3 | INCOMPLETE¹ | 1.000 | 983/983 | 0.465 | ice 4, breakdown 55, unblock 35 |
| calm | adaptive | 3 | CLOSED | 1.000 | 1034/1034 | 0.486 | – |
| storm | adaptive | 6 | CLOSED | 1.000 | 1307/1307 | 0.632 | ice 0, unblock 3 |
| storm | fixed | 3 | INCOMPLETE | 0.925 | 862/932 | 0.606 | ice and breakdown censored |
| storm | fixed | 6 | INCOMPLETE | 0.993 | 1292/1301 | 0.636 | ice and breakdown censored |

¹ every pass done, but one package was still driving back to the depot at the horizon, so
equation (1) does not hold.

How to read these:

- **Adaptive vs fixed.** The adaptive policy re-awards the work a disruption releases, so its
  coverage stays at 1.0. The baseline leaves that work undone.
- **Recovery time R_j** depends on the award gate. Released class-2 work waits until all
  class-1 work is awarded.
- **Pass totals differ between runs,** because coverage counts every pass created during the
  event (eq. 7). A faster fleet clears streets sooner, so they re-arm and accumulate more snow
  generations.
- **Deadhead** is the measured share of driving without plowing, from the plows' odometers
  (eq. 8).

## Acceptance checks (A2 Table 10)

| ID | Where | What is checked |
|---|---|---|
| T1 | `InputValidatorTest`, `ScenarioValidationTest` | unknown endpoint, negative length, zero speed, non-reciprocal twin, unreachable required edge, scenario references (edges, plows, occurrences, joins/leaves, tick order, enums) |
| T2 | `WeatherReplayTest` | the same tick twice: one publication, snow applied once; generations only after re-arming |
| T3 | `ScenarioAcceptanceTest` | 1.9 cm then 2.0 cm opens exactly one event at 2.0; no closure while a pass is outstanding |
| T4 | `GreedyPackageBuilderTest` | directed cycle with a two-pass edge; missing return connector; forced timeout |
| T5 | `AwardPolicyTest`, `PlatformSmokeTest` | equal bids → lowest Plow ID; busy bidder refuses; unbid class-1 package keeps the gate closed |
| T6 | `PlowMachineTest`, `RouteBoardTest` | package at capacity Q, no negative salt; duplicate receipt credits nothing; refill only at the depot, for its full duration |
| T7 | `HazardRegisterTest`, `HazardAuthorityTest` | duplicate report leaves confidence unchanged; an independent official report raises it by noisy-OR (0.72 → 0.9216); an accepted revision delivered twice adds one ice pass |
| T8 | `PlowMachineTest`, `PlatformSmokeTest` | a blocked next edge is never entered; a breakdown halfway along an edge earns no credit; completed receipts are kept; residual demand is reassigned once |
| T9 | `PlatformSmokeTest`, `ScenarioAcceptanceTest`, `RepeatabilityTest` | the log replays (`LogReplay`) to the final World's coverage, outcome and holder history |
| T10 | `ScenarioAcceptanceTest` | plow-4 joins at tick 10 and wins work; plow-3 leaves at tick 15 and its unfinished passes are re-planned and done |
| T11 | `RepeatabilityTest` | 3 and 6 plows: identical semantic logs with a different wall pacing |
| T12 | `ScenarioAcceptanceTest` | permanent block → INCOMPLETE with its cause; fresh ice after class 2 has finished; award order checked separately |
| codec | `SnowOntologyCodecTest`, `ContentChecksTest` | every action and predicate round-trips through SLCodec; invalid enums, missing slots and unknown references are rejected |

## Outputs

| File | Content |
|---|---|
| `output/<runId>/events.csv` | Append-only run log (A2 §10.4 LogRecord): every message, state change and decision, plus structured `RECORD` rows (DEMAND, AWARD, RECEIPT, REVOKE, PACKAGE_END, PLAN, REPLAN, HAZARD_DECISION, OVERRIDE, DISRUPTION, RECOVERY, MEMBERSHIP, EVENT) with `key=value` payloads |
| `output/<runId>/metrics.txt` | Identity, input hashes, seed, policy, outcome; coverage (eq. 7); deadhead ratio from odometers (eq. 8); T_k (eq. 9); R_j and time to first replacement award per disruption (eq. 10); award vs completion order; planner computation and response time; ACL messages per protocol; configuration |
| `output/<runId>/route-board.csv` | Route-board history: every package of every plan revision with its final status and full holder history |
| `output/snowplow.db` | SQLite: `simulation_run` and `log_record` tables for all runs |
| `output/experiments*/summary.md` | Experiment tables (see above) |

Runtime state stays in memory as the design requires (A2 §10.1). SQLite is only an output index,
e.g. `sqlite3 output/snowplow.db "select run_id, outcome from simulation_run"`.

## Configuration

`config/run.properties` holds every launch parameter (A2 §1.2, NFR9). Override any key with
`--set key=value`, or use the shortcuts in `--help` (`--plows 3|6`, `--ticks N`, `--tick-ms N`,
`--network FILE`, `--scenario FILE`, …). Main keys:

| Key | Default | Meaning |
|---|---|---|
| `allocation.policy` | `adaptive` | `adaptive` (repair) or `fixed` (A2 §12.2 baseline) |
| `allocation.retryTicks` | 10 | re-announce an unbid package after this many ticks (also on any availability change) |
| `planning.timeLimitSeconds` | 5 | planner budget (construction + improvement + validation) |
| `planning.localSearch` | true | 2-opt / relocate improvement of each package |
| `planning.replanIntervalTicks` | 5 | routine re-plans for new snow at most this often; disruptions re-plan at once |
| `event.forecastTriggerCm` | 2.0 | forecast that opens the event |
| `event.closeAfterQuietTicks` | 20 | closure also needs this many ticks without snowfall |
| `snow.serviceThresholdCm` | 2.0 | accumulation that creates a new generation of passes |
| `hazard.verifyConfidence` | 0.5 | review threshold (or CRITICAL severity) |
| `hazard.aggregationWindowTicks` | 10 | clustering window |
| `hazard.weightOfficial` / `hazard.weightPlow` | 0.9 / 0.8 | noisy-OR source weights |
| `plow.refillPenaltyM` | 2000 | bid penalty when the Plow must refill first |
| `protocol.*Millis` | | wall-clock watchdogs for plan, CFP and review replies |
| `clock.tickWallMillis` | 200 | wall pacing per tick (0 = as fast as possible) |
| `clock.phaseTimeoutMillis` | 30000 | phase watchdog |

## Input formats (A2 §10.6)

All files are UTF-8 JSON with `"formatVersion": 1`.

**Network**:

```json
{ "formatVersion": 1, "name": "…",
  "depot": { "depotId": 1, "nodeId": 1 },
  "nodes": [ { "nodeId": 1, "lon": -114.09, "lat": 51.04 } ],
  "edges": [ { "edgeId": 1, "from": 1, "to": 2, "twin": 2, "lengthM": 400.0,
               "priority": 1, "passes": 2, "saltKgPerPass": 24.0,
               "geometry": [[-114.09, 51.04], [-114.0843, 51.04]] } ] }
```

`twin` is optional and must be reciprocal. `priority` is 1–3. `passes: 0` marks a street that is
never serviced.

**Fleet** (`fleet-3.json`, `fleet-6.json`):
`{ "formatVersion": 1, "plowIds": [1,2,3], "capacityKg": 400, "travelSpeedMps": 11.1, "serviceSpeedMps": 6.9, "refillSeconds": 600 }`

**Scenario**: `seed`, `tickSeconds`, `horizonTicks`, and `ticks` entries. A tick without an entry
has zero snowfall and keeps the previous forecast.

```json
{ "tick": 150, "snowfallCm": 0.05, "forecastCm": 6.0,
  "incidents":  [ { "occurrenceId": "occ-stall-1", "edgeId": 4, "category": "STALLED_VEHICLE",
                    "severity": "HIGH", "detection": "OFFICIAL_FEED", "note": "…" } ],
  "clearances": [ { "occurrenceId": "occ-stall-1", "edgeId": 4 } ],
  "breakdowns": [ 2 ], "joins": [ 4 ], "leaves": [ 3 ] }
```

- `category` is `ICE | COLLISION | STALLED_VEHICLE | OBSTRUCTION`.
- `severity` is `LOW | MODERATE | HIGH | CRITICAL`.
- `detection` is `OFFICIAL_FEED` (published by Weather) or `PLOW_SENSOR`. A `PLOW_SENSOR`
  condition stays on its edge until it is treated (ice) or cleared, and every Plow entering
  that edge senses it once.

## Data

| File | Content |
|---|---|
| `data/sample/district-grid.json` | synthetic 5×5 directed grid near downtown Calgary: 72 edges, 56 required |
| `data/sample/fleet-3.json`, `fleet-6.json` | 3 and 6 identical plows |
| `data/sample/storm-6h.json`, `calm-6h.json` | six-hour storm (≈ 11.6 cm of continuous snowfall) with the three A2 §12.2 disruptions; the same storm without them (control) |
| `data/calgary/beltline-district.json` | representative district: 90 nodes, **304 directed edges**, 260 required, three classes, one-way couplet, unserviced lanes, one depot |
| `data/calgary/storm-6h.json`, `calm-6h.json` | the same storms on the district's own edges |
| `data/test/*.json` | scenarios for T3/T12 and T10 |

Scenarios are generated by `scripts/make_scenarios.py` and the district by
`scripts/make_district.py`. Both are deterministic, and the disruption ticks, edges and plows are
fixed in the scripts.

**About the district's data source.** The district is synthetic: real street data could not be
obtained for this project, so it follows the A2 §12.2 fallback. It is a directed grid laid out at
the scale and position of Calgary's Beltline (≈ 181 m × 111 m blocks) and contains no
third-party data. The run records its SHA-256 (`networkHash` in `metrics.txt`).

## Layout

```
codebase/
  config/run.properties        launch parameters
  data/sample/ data/calgary/ data/test/
  scripts/setup.sh run.sh env.sh experiments.sh replay.sh make_scenarios.py make_district.py
  src/main/java/ca/ucalgary/seng696/snowplow/
    bootstrap/    Main, RunConfiguration, AgentLauncher, RunContext
    agents/       SnowAgent (common pipeline) + the five agent types
    behaviours/   protocol sessions (Subscribe, Request, Contract Net, Propose, streams),
                  PlowExecutionFSM, tick dispatch
    ontology/     SnowOntology-v1 (BeanOntology), vocabulary, ContentChecks
    domain/       network, fleet, scenario, demand, packages, assignments, hazards, overrides
    environment/  World, WorldSnapshot, CoverageLedger, RouteBoard, HazardBoard, EdgeSnowState
    planning/     GreedyPackageBuilder, LocalSearchImprover, ShortestPaths, PlanningDeadline
    validation/   InputValidator, IndependentPlanValidator, ValidationReport
    allocation/   AwardPolicy (auction order + award gate, winner selection)
    execution/    RouteExecution (one package on a tick budget), PlowMachine (Plow behaviour)
    hazard/       ClassificationRules, HazardRegister (Monitor), HazardAuthority (reviewer)
    simulation/   ClockService, Phase, Quiescence, ScenarioReader, WeatherReplay, ExperimentRunner
    io/           InputLoader, EventLogWriter, SqliteRunStore, MetricsWriter,
                  RouteBoardHistoryWriter, LogReplay
    monitoring/   ActivityBus + sinks, ObservedMessageQueue, RunStats
    ui/           MonitorPanel, MonitorFrame, Theme, AgentAvatar, AgentCard, AgentNetworkView,
                  ActivityFeed, KpiTile, DistrictMapView, RouteBoardTableModel
  src/test/java/…              unit tests and platform integration tests (94)
```

## Gaia model to code

| Gaia role (A2 Table 4) | Agent class | DF service |
|---|---|---|
| EventCoordinator, HazardReviewer | `agents/OrchestratorAgent` | `snow-coordination` |
| RoutePlanner | `agents/RoutePlannerAgent` | `route-planning` |
| PlowOperator (×3 or ×6) | `agents/PlowAgent` | `plowing` |
| HazardAggregator | `agents/HazardMonitorAgent` | `hazard-monitoring` |
| WeatherProvider | `agents/WeatherAgent` | `weather-feed` |

| Protocol (A2 Table 8) | FIPA / protocol name | Initiator | Responder |
|---|---|---|---|
| WeatherUpdate | `fipa-subscribe` | `WeatherSubscriber` (O, H) | `WeatherPublisher` (W) |
| RequestPlan | `fipa-request` | `PlanRequestBehaviour` (O) | `PlanRequestResponder` (R): AGREE, worker polled, PlanReady with ValidationReport, or FAILURE `((action …) (FailureReported …))` |
| AllocateRoutes | `fipa-contract-net` | `PackageAuctionBehaviour` (O) | `PackageBidResponder` (P): one session per CFP; the accepted session ends with `(done …)` after the depot return, or a FAILURE with `FailureDetail` |
| ReportProgress | `snow-progress-v1` | `PlowAgent` (P) | `StreamReceiver` (O): idempotent by receipt, checked against World |
| ReportHazard | `snow-observation-v1` | `PlowAgent` (P) | `StreamReceiver` (H); malformed content gets NOT-UNDERSTOOD |
| ReviewHazard | `fipa-propose` | `HazardMonitorAgent.Review` (H) | `HazardReviewBehaviour` (O): accept/reject carrying `HazardDecisionRecorded` |

## Implementation notes

- **Phase barrier (A2 §3.4).** After announcing a phase, `ClockService` waits on
  `Quiescence` until all of these hold:
  - every agent has acknowledged the notice;
  - no agent has pending work;
  - no freshly delivered message is waiting in a mailbox;
  - deliveries have stopped.

  Pending work is anything that continues after a behaviour returns: a plan being computed, an
  auction collecting bids, a review awaiting its reply, a Plow with movement left, or a final
  Contract Net result not yet sent. Inside a phase, responses are handled in a stable order:
  bids and refusals sorted by plow ID, evidence by reporter and observation ID. Runs are
  therefore repeatable whatever the pacing (T11), and a full six-hour storm runs in about 7 s
  at `--tick-ms 0`.
- **Message capture.** JADE makes `Agent.send` final, so each agent installs an
  `ObservedMessageQueue` (via `createMessageQueue()`) that reports every delivered message to
  the activity stream and the barrier.
- **Ontology encoding.** FIPA-SL encodes predicate arguments by position, so each predicate
  carries one concept whose slots are encoded by name, e.g.
  `(ProgressRecorded (ServiceProgress … :position (AtNode :nodeId 5)))`. A2 Listing 2 shows
  named slots directly on the predicate, which JADE's SL codec does not produce.
- **Long Contract Net sessions.** Each CFP gets its own single-session responder
  (`SSResponderDispatcher` + `SSContractNetResponder`), so a Plow can refuse new CFPs while
  its accepted session stays open until the depot return (A2 §6.1).
- **Plow execution.** `PlowExecutionFSM` is a JADE `FSMBehaviour` with the states of A2
  Figure 13 (plus a final Left state). It drives `PlowMachine`, which is plain Java and unit
  tested. Each MOVE phase grants a 60 s slice tagged with its tick; time not used on an edge
  carries over to the next tick.
- **Snow model (A2 §10.5).** Generation 1 is created when the event opens. A street's detector
  re-arms when its last outstanding pass is done (the street is bare), and a new generation
  starts when 2 cm accumulate again. Closure therefore also waits for the storm to end
  (`event.closeAfterQuietTicks`); otherwise the event would close between snow showers.
- **Fixed-assignment baseline.** Awards are never revoked or reassigned. Work released by a
  disruption is never re-planned: a failed or stopped package's remaining passes, and the ice
  pass. Routine snow generations are still planned, so the comparison isolates disruption
  recovery. Both policies keep the blocked-edge entry check and the return to the depot.
- **Agent construction.** Agents are constructed by `AgentLauncher` and handed to JADE with
  `acceptNewAgent`, so each receives its `RunContext` (World permissions, configuration,
  activity bus, barrier) through the constructor. A Plow joining mid-run is started the same
  way at a tick boundary.

## Deviations from A2 (for the report)

- **JADE version.** JADE 4.5.3, built from the official GitLab source, is used when
  jade.tilab.com (4.6.0) is unreachable. The APIs used are identical.
- **Predicate encoding.** Predicates wrap one concept, as described under *Ontology encoding*
  above.
- **SQLite** is only an output index of runs and logs; runtime state stays in memory.
- **Swing monitor.** A Swing monitor was added on top of the console, CSV and JADE tools. A1
  lists "a map dashboard" as out of scope; it is a visualization of agent state, not a
  production dashboard.
- **District.** The ~300-edge district is synthetic (the A2 §12.2 fallback), not prepared
  street data.
- **Phase barrier.** A2 describes phase-completion acknowledgements; they are implemented as
  per-agent O2A acknowledgements plus a quiescence check (pending work, mailboxes, deliveries).
- **Plow states.** The Plow state shown as Returning is Driving on a recovery path, and Left is
  an extra final state for FR14.
- **Closure.** It requires a quiet period without snowfall (see *Snow model*).
- **Hazard clustering.** A report about a verified, unresolved hazard joins it whatever the
  window, because the condition is ongoing. Otherwise every later report would become a new
  hazard and add a second ice pass.
- **Completion ordinal.** `completionOrdinal` in a receipt is the holder's own completion
  sequence (deterministic), not a platform-wide ordinal.
