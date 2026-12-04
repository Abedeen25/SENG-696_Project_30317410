# Multi-Agent Snow Plowing Planner for Calgary — codebase

Java 17 / JADE implementation of the system designed with the Gaia methodology in
`../Assignments/SENG_696_Project_Proposal_Assignment_1.pdf` (A1, proposal) and
`../Assignments/SENG_696_Project_Proposal_Assignment_2.pdf` (A2, detailed design).
Section references such as "A2 §11.2" point into those documents.

**Status: complete.** Every use case, protocol and acceptance check of A2 is implemented:

- five agent types playing the six Gaia roles;
- a phased common clock;
- validated directed routing with local-search improvement (within and between packages);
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

Beyond A2, the system is **interactive**:

- Select any agent in the list on the left and its **property panel** opens on the right.
  The panel shows what the agent currently believes and lets you direct or modify it while it
  runs, with buttons or typed commands.
- An **Operator agent** turns each input into a FIPA-REQUEST to the agent that owns the
  decision, which applies it or refuses it.
- The **map is a city map of Calgary**: the Beltline street grid with real names and one-way
  pairs, highways, rivers, the railway, parks and landmarks.

The 114 tests cover A2 Table 10 (T1–T12), the codec checks, operator input and its replay, and
the map rendering.

## Quick start

New to the project? **[GET_STARTED.md](GET_STARTED.md)** walks through setup and a first run on
Linux, macOS and Windows, with troubleshooting. In short: `scripts/run.sh` on Linux and macOS,
or `scripts\run.cmd` on Windows. The first run installs everything it needs into the project
folder.

```bash
cd codebase
scripts/setup.sh                 # one time (run.sh does it too): JDK 17, Maven, JADE into .tools/ and lib/, then builds
scripts/run.sh                   # GUI: splash, a start dialog, then the run (see "The GUI" below)
scripts/doctor.sh                # check the installation; says how to fix anything missing
scripts/test.sh                  # the automated tests
scripts/demo.sh                  # the A2 §12.5 demonstration: Beltline, 6 plows, JADE Sniffer
scripts/run.sh --headless --tick-ms 0   # console + CSV + SQLite only, at full speed
scripts/run.sh --help            # all options
scripts/experiments.sh           # A2 §12.2 experiment matrix → output/experiments/summary.md
scripts/replay.sh output/<runId> # independent log replay of one run (T9)
scripts/vscode-setup.sh          # optional: point VS Code's Java extension at .tools/ (JDK, Maven)
```

**Start dialog.** `scripts/run.sh` with no input options opens a dialog where you choose:

- the district (Calgary Beltline or the 5 × 5 test grid) and the storm (with or without
  disruptions, or any scenario file);
- the fleet (3 or 6 plows), the allocation policy, the pace (seconds per tick) and the theme;
- an optional operator script.

`--no-dialog`, any input option (`--network`, `--scenario`, `--plows`, …), `--headless` and
`--snapshot` skip it.

**Windows.** Each script has a `.cmd` twin that works from Command Prompt, PowerShell or a
double-click: `scripts\setup.cmd`, `run.cmd`, `demo.cmd`, `doctor.cmd`, `test.cmd`,
`replay.cmd` and `experiments.cmd`. They all run `scripts/snowplow.ps1` through the Windows
PowerShell that comes with Windows, with no change to the execution policy. From Git Bash, the
`.sh` scripts hand over to it automatically.

**Splash screen.** At launch, a splash screen shows start-up progress:

- a plow clears a route across a street map;
- a labelled bar names each step, from loading the interface and validating the inputs to
  starting the JADE platform and then each agent.

It hides while the start dialog is open and fades out once every agent has registered.
`--no-splash` or `ui.splash=false` turns it off; there is none with `--headless` or
`--snapshot`. Start-up errors, such as a rejected input file, appear in a dialog as well as on
the console.

Run the tests (a few minutes; ten of them start the real JADE platform) with
`scripts/test.sh` (`scripts\test.cmd`). If you prefer plain Maven, run
`source scripts/env.sh`, which puts the project's JDK and Maven on PATH, then `mvn test`.

Requirements: only internet access for the first setup, and about 600 MB of disk.

- **Linux and macOS:** `bash`, `curl` and `tar`.
- **Windows 10 or 11:** nothing extra.

Nothing is installed outside `codebase/`: the JDK, Maven and the Maven repository live in
`.tools/` (git-ignored). Python 3 is only needed to regenerate the data files
(`scripts/make_*.py`).

### About the JADE jar

JADE is not on Maven Central, so `scripts/setup.sh` (Windows: `scripts\setup.cmd`) puts it at
`lib/jade.jar`:

1. If `lib/jade.jar` already exists it is used as is.
2. Otherwise it tries the official JADE 4.6.0 jar from `jade.tilab.com`.
3. If that site is unreachable, it builds JADE from the official source at
   `gitlab.com/jade-project/jade` (version 4.5.3, pinned commit), downloaded as a source
   archive, so git is not needed.

`lib/JADE_VERSION` records which one was used. The agent, behaviour, protocol and content
APIs used here are the same in 4.5.3 and 4.6.0. To use 4.6.0 exactly, download it from
<https://jade.tilab.com>, copy its `jade.jar` to `lib/jade.jar` and write `4.6.0` into
`lib/JADE_VERSION`.

## What a run does

The bootstrap (A2 §12.4):

1. Validates the three inputs; invalid input is rejected before any agent starts (T1).
2. Starts one JADE main container (platform `calgary`) with Weather, Planner, Hazard Monitor,
   Plows, Orchestrator and the Operator (the human's agent, see *Giving input to the agents*).
3. Waits for every DF registration, both weather subscriptions, and the Orchestrator's plow
   directory.
4. Runs the clock.

**Six phases per tick.** One tick is 60 simulated seconds. Each tick runs six ordered phases
(A2 §3.4), and after each phase the clock waits until every agent has finished (see
*Phase barrier* below). A tick in which an operator directive is due starts with an extra
phase 0, OPERATOR, in which the directives are delivered and answered.

| Phase | What happens |
|---|---|
| 1 WEATHER | Weather adds the tick's snowfall once and publishes the same `WeatherAvailable` to both subscribers. Where accumulated snow crosses 2 cm on a street that was cleared, a new snow generation adds its passes. Scripted breakdowns, and plows joining or leaving the fleet, take effect. |
| 2 REVIEW | The Hazard Monitor scores the evidence collected since its last review: Plow observations, and official incidents from the weather feed. It offers new or changed hazards to the Orchestrator as `PublishAssessment` (FIPA Propose). The Orchestrator verifies (confidence ≥ 0.5 or CRITICAL) or dismisses each one and applies the effect once: ice adds one class-1 pass and promotes the street's unfinished work to class 1; other categories block the street. A scripted clearance resolves a block. |
| 3 REPAIR | The repair transaction (A2 §4.2). Receipts are already in World; assignments affected by a new block or an ice promotion are revoked, so their Plows stop at the next edge boundary and drive a validated path back to the depot. Only unfinished work is released, and a new plan revision is due. |
| 4 ALLOCATE | The Orchestrator opens the event at the 2 cm forecast trigger, requests (re-)plans over the residual demand (eq. 6), and auctions the packages one at a time (FIPA Contract Net), class 1 first, behind the award gate (FR6). |
| 5 MOVE | Plows drive with 60 s of budget. Before entering each edge they check that the assignment is still active and the edge is not blocked. They commit one receipt per completed pass, use salt, refill at the depot when needed, and stream `ProgressRecorded`. They sense scripted conditions on the edges they enter and report each occurrence once. A Plow back at the depot sends the Contract Net's final `(done …)`. |
| 6 RECONCILE | Treated ice is resolved, class completion (T_k) and recovery (R_j) are recorded, and the event is closed when every pass is done, every package has ended at the depot, nothing is pending and the storm is over. At the horizon the outcome is INCOMPLETE, with the outstanding work and its causes. |

**The sample storm** (the 5 × 5 test grid with 3 plows: `--network data/sample/district-grid.json
--plows 3 --scenario data/sample/storm-6h.json`):

- The event opens at tick 20 with 72 passes, and five snow generations follow.
- Black ice is sensed by plow-2 on edge 15 at tick 142 and verified in the same tick. Its extra
  pass is awarded two ticks later and done by tick 146, when the hazard is resolved.
- A stalled bus (official feed) blocks edge 4 at tick 150. No package still had to enter it,
  so nothing is revoked; its passes wait. The bus is towed at tick 220, the block is lifted,
  and the deferred work is re-planned.
- plow-2 breaks down mid-package at tick 200. Its four remaining passes are re-planned and
  re-awarded six ticks later.
- The event closes at tick 319 with all 302 passes done.

The same run with `--set allocation.policy=fixed` (the baseline) ends INCOMPLETE with 2 passes
never reassigned.

## The GUI (monitor window)

### Running it

```bash
cd codebase
scripts/run.sh                    # Calgary Beltline, 6 plows; the run starts as soon as the agents are up
scripts/run.sh --tick-ms 300      # faster clock (default 1 s per tick; slider in the window: 3 s … full speed)
scripts/run.sh --inspect plow-2   # open plow-2's property panel at start
scripts/run.sh --dark             # start in dark mode (toggle in the window)
scripts/run.sh --network data/sample/district-grid.json --scenario data/sample/storm-6h.json --plows 3
                                  # the 5 x 5 test grid used by the tests and the main experiments
scripts/run.sh --operator output/<runId>/operator-script.json   # replay a run's operator input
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

- **Top bar:** the app mark and run identity on the left; one rounded toolbar on the right with
  Pause/Resume, a speed slider and a theme button that cycles **light → dark → high contrast**.
  High contrast (also `--contrast`) uses black text, strong borders and darker status colours;
  on the map, plowed and snow-covered lanes also carry textures (dots, dashes), so print and
  colour-vision deficiency do not lose the status.
  - The run plays at **1 s per tick** by default, so the six-hour storm takes about six minutes.
  - The slider goes from 3 s per tick (left) to full speed (right), and its label shows the
    current pace.
- **Figure tiles:**
  - simulated time, with run progress;
  - event state;
  - passes done, out of all passes created so far;
  - route plan: packages driving, done and queued;
  - fleet health: failed and returning plows;
  - hazards: active, under review, resolved, and blocked streets;
  - snow fallen, with the passes created by new snow.
- **Agents (left):** one card per agent, showing:
  - its avatar (a rounded app-style icon in the agent type's colour, with a green / grey / red ✕
    activity dot);
  - a state chip;
  - ↑ sent / ↓ received counters;
  - its latest detail.

  **Click a card** to select that agent: the card is highlighted and its property panel opens on
  the right. Right-click a card for quick actions.
- **Live network tab:** the acquaintance model (A2 Figure 2).
  - Every ACL message flies along its link in one of three tones: ask, answer, or ✕ refuse.
  - Labels name the content: `cfp ExecutePackage`, `propose BidOffered`, `propose PublishAssessment`,
    `accept-proposal HazardDecisionRecorded`, `inform ObservationRecorded`, and so on.
  - A slim green bar under each working plow fills as it completes its package's passes.
- **City map tab:** a street map of Calgary with the agents' state on top.
  - **Base map:**
    - land, parks (Central Memorial, Prince's Island, Fort Calgary, the Zoo) and Stampede Park;
    - the Bow and Elbow rivers and the CPR line;
    - roads cased and coloured by class: highway/trail orange (Macleod, Crowchild and Deerfoot
      Trail, with shields), arterial yellow, collector and local white;
    - street names along the roads, neighbourhood names (Downtown, Eau Claire, Mission, Sunalta,
      Victoria Park, …), landmarks (Calgary Tower, Saddledome, City Hall);
    - a scale bar and north arrow.
  - **Plowing district:** outlined in blue.
  - **Lanes:** each direction of a street is a lane on its right-hand side:
    - snow-covered while a pass is outstanding, shaded by the lane's **snow depth** (pale for
      a thin layer, deep blue from 8 cm);
    - ✓ plowed (green) when every pass is done;
    - ✕ blocked (red, dashed).

    One-way streets carry chevrons.
  - **Plows:** they move along their lanes, show "↩ returning" on a recovery path, and failed
    plows are marked ✕.
  - **Hazards:** a marker on the street with icon and label: ? under review,
    ❄ / ✕ verified, ✓ resolved.
  - **Route board** (below the map): the newest revision plus every still-running package, with
    status, holder and passes done. Tick "Show superseded and ended packages" for the full
    history; select a package to draw its route.
  - **Mouse:**
    - click a plow to open its property panel, or a street to open the street's panel;
    - right-click for its operator actions;
    - wheel to zoom (from the whole city centre down to single blocks), drag to pan,
      double-click to reset.
- **Message log tab:** the full ACL message table with filters, and the selected message's
  envelope and FIPA-SL content.
- **Right column:**
  - the **Agent properties** panel of the selected agent (see the next section);
  - the **Activity** timeline of decisions, each with the deciding agent's avatar.

  Clicking an agent node in the *Live network* tab selects that agent too.

`--snapshot out.png` renders the GUI when the run ends and works without a display. It writes
`out-map.png` (city map), `out.png` (live network) and `out-messages.png` (message log). The
JADE RMA and Sniffer are available with `--rma` and `--sniffer`.

## Giving input to the agents (agent property panels)

You take part in the run as the **Operator**, an agent with a human-interface role.

**Selecting an agent.** Select an agent in the list on the left (or click it on the map or in
the live network). The right-hand panel then shows:

1. **Header:** avatar, name, Gaia role and current state.
2. **Properties:** what the agent publishes about itself, updated live:
   - orchestrator: allocation policy, re-plan interval, verification threshold, event, plan
     revision, plows, operator closures and priorities;
   - planner: local search, time budget, plans computed, last plan;
   - hazard monitor: trust weights, clustering window, hazards;
   - weather: snowfall rate, extra snow scheduled, snow fallen, forecast, open incidents;
   - a plow: status, position (street and metres in), salt, package, odometers, speed, standby;
   - operator: directives by outcome.
3. **Direct *agent*:** buttons, sliders and spinners for exactly what that agent can be asked to
   do. They start from its current values.
4. **Command:** type the same input instead, e.g.:
   - plow: `speed 150%`, `standby on`, `breakdown`, `repair`;
   - orchestrator: `close 19`, `close 17 Ave at 8 St`, `policy fixed`, `replan`;
   - weather: `burst 3 10`, `incident 8 St between 13 Ave and 12 Ave collision high`;
   - monitor and planner: `trust plow 0.7`, `localsearch off`.

   A street is one of:
   - an edge id;
   - street names: `STREET at CROSS` (the block that starts at the cross street) or
     `STREET between CROSS and CROSS`, ignoring case, quadrant and abbreviations;
   - nothing, to use the street selected on the map.

   Prefix `@150` (or `at tick 150`) to schedule a command for a later tick. The line under the
   box lists the commands. Unknown input is explained, not sent.
5. **Deliver:** *Next tick* (default) or *At tick N*, for every button in the panel.
6. **Directives:** what was asked of this agent and its answers (✓ applied, ✕ refused,
   – cancelled).
   - **Cancel** withdraws a selected directive that has not been delivered.
   - **Undo** sends the directive that reverses a selected applied one: close ↔ reopen,
     standby on ↔ off, policy and local search back, speed, snowfall rate, trust, threshold
     and interval back to their previous value, breakdown → repair, and a reported or hidden
     incident → clear.

     Fallen snow, promotions, re-plans and fleet changes cannot be undone; the panel says why.

Clicking a **street** on the map opens a street panel instead: its name, class, passes, blocks
and hazards, plus the orchestrator's and the weather agent's street actions.
`--inspect plow-2` opens an agent's panel at start.

**How a directive travels:**

1. Every action in a property panel, on the map or on an agent card becomes a **directive**.
2. The directive is queued for the start of the next tick.
3. In that tick's OPERATOR phase, the Operator agent sends it as a **FIPA-REQUEST**
   (`OperatorDirective`) to the agent that owns the decision.
4. That agent applies it to its own state and answers INFORM (`DirectiveResult`), or refuses it
   with REFUSE and a reason.
5. The answer appears under *Directives and answers*, in the activity timeline and in the
   message log. You can also watch the request fly in the *Live network* tab.

Because directives are delivered at tick boundaries and answered before the WEATHER phase,
pausing or changing speed still changes nothing.

| You ask | Agent | Effect (and when it is refused) |
|---|---|---|
| Snow burst *x* cm over *n* ticks | weather | extra snowfall on top of the storm; new snow generations follow where streets cross 2 cm |
| Snowfall rate ×*r* / Stop the snow | weather | scales the scripted snowfall from this tick (0 stops it, so the event can close) |
| Report incident (ice, collision, stalled vehicle, obstruction) | weather | published in the official feed → Monitor scores it → Orchestrator reviews it → block or extra ice pass, with repair |
| Hidden hazard | weather | a condition only a Plow driving the street can sense; it is reported, scored and reviewed like the scripted ice |
| Clear incidents | weather | clearance of every open incident on the street → the block is lifted (refused if there is none) |
| Close street / Reopen | orchestrator | BLOCK override on both directions → affected routes revoked and re-planned; reopening re-plans the deferred passes (refused if not closed by you) |
| Make priority 1 | orchestrator | PRIORITY_ONE override: the street's unfinished passes become class 1 → packages holding them are repaired |
| Allocation policy | orchestrator | switch between adaptive repair and the fixed baseline mid-run; back to adaptive re-plans what the baseline left |
| Re-plan now | orchestrator | new plan revision over all unawarded work (refused before the event opens or after it ends) |
| Re-plan interval, verification threshold | orchestrator | routine re-plan spacing; confidence needed to verify a hazard |
| Local search on/off | planner | 2-opt / relocate improvement, within and between packages, for the next plans |
| Reporter trust | hazard-monitor | weights of the official feed and Plow sensors in noisy-OR (eq. 5) |
| Break down / Repair | plow-*n* | breakdown with the usual FAILURE and residual re-plan; repair tows a failed truck to the depot, refills it, and it bids again (refused if it has not failed) |
| Standby / Resume | plow-*n* | refuses new packages ("on standby (operator)") after finishing the current one |
| Speed | plow-*n* | driving and plowing speed ×0.2–2.0, applied at once (also mid-edge) |
| End shift | plow-*n* | leaves the fleet (FR14): deregisters, its package fails, the work is re-planned |
| Add plow | platform | a new Plow agent starts at the depot, registers with the DF and joins the auctions |

**Where to act:**

- **Agents list, click:** opens the agent's property panel.
- **Agents list, right-click:** opens a menu of what that agent can be asked to do.
- **Map, click:** a plow opens its panel; a street opens the street panel.
- **Map, right-click:** opens that street's or plow's actions.
- **Live network, click:** an agent node opens its panel.

**Saving and replaying.** Every run that received directives writes
`output/<runId>/operator-script.json`: each directive, its tick and its answer. Replaying it
reproduces the run exactly, with or without the window (`OperatorDirectiveTest` checks this
at a different pacing):

```bash
scripts/run.sh --operator output/<runId>/operator-script.json              # with the window
scripts/run.sh --headless --operator data/test/operator-directives.json \
  --network data/sample/district-grid.json --scenario data/sample/storm-6h.json --plows 3
```

A script is a JSON list of directives. Every field except `tick` and `kind` is optional:

```json
{ "formatVersion": 1, "directives": [
  { "tick": 50, "kind": "CLOSE_STREET", "edgeId": 7 },
  { "tick": 40, "kind": "SNOW_BURST", "amount": 2.0, "ticks": 10 },
  { "tick": 95, "kind": "REPORT_INCIDENT", "edgeId": 40, "category": "COLLISION", "severity": "HIGH" },
  { "tick": 85, "kind": "SET_SPEED", "plowId": 2, "amount": 1.5 },
  { "tick": 90, "kind": "ADD_PLOW" } ] }
```

The kinds are:

- `SNOW_BURST`, `SNOW_RATE`, `REPORT_INCIDENT`, `HIDDEN_HAZARD`, `CLEAR_STREET`;
- `CLOSE_STREET`, `REOPEN_STREET`, `PRIORITIZE_STREET`, `SET_POLICY` (`value` adaptive|fixed),
  `REPLAN_NOW`, `SET_REPLAN_INTERVAL` (`ticks`), `SET_VERIFY_THRESHOLD` (`amount`);
- `SET_LOCAL_SEARCH` (`value` on|off), `SET_TRUST` (`value` official|plow, `amount`);
- `BREAKDOWN`, `REPAIR`, `LEAVE_FLEET`, `STANDBY` (`value` on|off), `SET_SPEED` (`amount`);
- `ADD_PLOW`.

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
| storm | adaptive | 3 | CLOSED | 1.000 | 302/302 | 309 | 315 | 0.545 | ice 2, breakdown 6, unblock 28 |
| calm | adaptive | 3 | CLOSED | 1.000 | 310/310 | 300 | 292 | 0.584 | – |
| storm | adaptive | 6 | CLOSED | 1.000 | 325/325 | 299 | 315 | 0.640 | ice 0, stall 3, unblock 3 |
| calm | adaptive | 6 | CLOSED | 1.000 | 328/328 | 296 | 302 | 0.615 | – |
| storm | fixed | 3 | INCOMPLETE | 0.993 | 287/289 | incomplete | incomplete | 0.614 | all censored |
| calm | fixed | 3 | CLOSED | 1.000 | 305/305 | 300 | 303 | 0.622 | – |
| storm | fixed | 6 | INCOMPLETE | 0.991 | 319/322 | incomplete | incomplete | 0.630 | all censored |
| calm | fixed | 6 | CLOSED | 1.000 | 328/328 | 296 | 302 | 0.616 | – |

**Representative district: Calgary's Beltline** (288 directed edges, all plowed):

```bash
scripts/experiments.sh --network data/calgary/beltline-district.json \
  --storm data/calgary/storm-6h.json --calm data/calgary/calm-6h.json --out output/experiments-district
```

| Scenario | Policy | Plows | Outcome | Coverage | Passes | Deadhead | R_j (ticks) |
|---|---|---|---|---|---|---|---|
| storm | adaptive | 3 | INCOMPLETE¹ | 0.966 | 913/945 | 0.486 | ice 12, breakdown 20, unblock 55 |
| calm | adaptive | 3 | CLOSED | 1.000 | 998/998 | 0.476 | – |
| storm | adaptive | 6 | CLOSED | 1.000 | 1359/1359 | 0.618 | ice 3, breakdown 4, unblock 3 |
| calm | adaptive | 6 | CLOSED | 1.000 | 1364/1364 | 0.626 | – |
| storm | fixed | 3 | INCOMPLETE | 0.886 | 780/880 | 0.635 | ice and breakdown censored, unblock 97 |
| calm | fixed | 3 | INCOMPLETE² | 0.996 | 886/890 | 0.633 | – |
| storm | fixed | 6 | INCOMPLETE | 0.997 | 1330/1334 | 0.650 | ice and breakdown censored, unblock 6 |
| calm | fixed | 6 | CLOSED | 1.000 | 1357/1357 | 0.650 | – |

¹ three plows recover every disruption (all released work is re-awarded), but cannot clear the
whole Beltline before the horizon: 32 passes are still in active packages. Six plows close the
event.
² even without disruptions, three plows under fixed assignments leave 4 passes at the horizon.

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
| T4 | `GreedyPackageBuilderTest`, `LocalSearchImproverTest` | directed cycle with a two-pass edge; missing return connector; forced timeout; local search never lengthens a plan, keeps every pass in its class and in one load, and the improved plan passes the independent validator (within packages, and between packages on the grid and the Beltline) |
| T5 | `AwardPolicyTest`, `PlatformSmokeTest` | equal bids → lowest Plow ID; busy bidder refuses; unbid class-1 package keeps the gate closed |
| T6 | `PlowMachineTest`, `RouteBoardTest` | package at capacity Q, no negative salt; duplicate receipt credits nothing; refill only at the depot, for its full duration |
| T7 | `HazardRegisterTest`, `HazardAuthorityTest` | duplicate report leaves confidence unchanged; an independent official report raises it by noisy-OR (0.72 → 0.9216); an accepted revision delivered twice adds one ice pass |
| T8 | `PlowMachineTest`, `PlatformSmokeTest` | a blocked next edge is never entered; a breakdown halfway along an edge earns no credit; completed receipts are kept; residual demand is reassigned once |
| T9 | `PlatformSmokeTest`, `ScenarioAcceptanceTest`, `RepeatabilityTest` | the log replays (`LogReplay`) to the final World's coverage, outcome and holder history |
| T10 | `ScenarioAcceptanceTest` | plow-4 joins at tick 10 and wins work; plow-3 leaves at tick 15 and its unfinished passes are re-planned and done |
| T11 | `RepeatabilityTest` | 3 and 6 plows: identical semantic logs with a different wall pacing |
| T12 | `ScenarioAcceptanceTest` | permanent block → INCOMPLETE with its cause; fresh ice after class 2 has finished; award order checked separately |
| codec | `SnowOntologyCodecTest`, `ContentChecksTest` | every action and predicate round-trips through SLCodec (including `OperatorDirective` and its INFORM / REFUSE answers); invalid enums, missing slots and unknown references are rejected |
| operator | `OperatorDirectiveTest`, `OperatorConsoleTest`, `CommandParserTest`, `WeatherReplayOperatorTest`, `PlowMachineTest` | 23 directives of every kind on the real platform: each reaches its agent, which applies it or refuses it, and the effect shows in the agent's behaviour. Also: the log still replays; the saved operator script reproduces the run at another pacing; next-tick delivery order; weather overlays applied once; repair and mid-edge speed changes; cancel and undo (inverse directives back to previous values); street-name commands and `@tick` scheduling |
| map | `CityMapRenderTest` | both networks render off-screen with basemap, street names and snow-depth shading, in the light, dark and high-contrast themes and at three zoom levels |
| icons | `IconSheetRenderTest` | every line icon and every agent avatar (all activities and sizes) paints in both themes; the sheets are written to `target/map-render/icons-*.png` |
| start dialog | `StartDialogRenderTest` | the start dialog builds and paints off-screen with the configured inputs and changes nothing until Start |

## Outputs

| File | Content |
|---|---|
| `output/<runId>/events.csv` | Append-only run log (A2 §10.4 LogRecord): every message, state change and decision, plus structured `RECORD` rows (DEMAND, AWARD, RECEIPT, REVOKE, PACKAGE_END, PLAN, REPLAN, HAZARD_DECISION, OVERRIDE, DISRUPTION, RECOVERY, MEMBERSHIP, EVENT, DIRECTIVE, DIRECTIVE_RESULT) with `key=value` payloads |
| `output/<runId>/metrics.txt` | Identity, input hashes, seed, policy, outcome; coverage (eq. 7); deadhead ratio from odometers (eq. 8); T_k (eq. 9); R_j and time to first replacement award per disruption (eq. 10); award vs completion order; planner computation and response time; ACL messages per protocol; configuration |
| `output/<runId>/route-board.csv` | Route-board history: every package of every plan revision with its final status and full holder history |
| `output/<runId>/operator-script.json` | Operator input of the run: every directive with its tick and answer; replay with `--operator` (only when directives were given). `metrics.txt` then also lists `operator.directives`, `operator.applied` and `operator.refused` |
| `output/snowplow.db` | SQLite: `simulation_run` and `log_record` tables for all runs |
| `output/experiments*/summary.md` | Experiment tables (see above) |

Runtime state stays in memory as the design requires (A2 §10.1). SQLite is only an output index,
e.g. `sqlite3 output/snowplow.db "select run_id, outcome from simulation_run"`.

## Configuration

`config/run.properties` holds every launch parameter (A2 §1.2, NFR9). Override any key with
`--set key=value`, or use the shortcuts in `--help` (`--plows 3|6`, `--ticks N`, `--tick-ms N`,
`--network FILE`, `--scenario FILE`, `--operator FILE`, …). Main keys:

| Key | Default | Meaning |
|---|---|---|
| `input.network` / `input.fleet` / `input.scenario` | Beltline district, 6 plows, its storm | inputs of a run (the tests and `experiments.sh` use the 5 × 5 grid) |
| `operator.script` | (empty) | operator directives to replay (`--operator FILE`) |
| `allocation.policy` | `adaptive` | `adaptive` (repair) or `fixed` (A2 §12.2 baseline) |
| `allocation.retryTicks` | 10 | re-announce an unbid package after this many ticks (also on any availability change) |
| `planning.timeLimitSeconds` | 5 | planner budget (construction + improvement + validation) |
| `planning.localSearch` | true | 2-opt / relocate improvement of each package, then passes moved between packages of the same class |
| `planning.replanIntervalTicks` | 5 | routine re-plans for new snow at most this often; disruptions re-plan at once |
| `event.forecastTriggerCm` | 2.0 | forecast that opens the event |
| `event.closeAfterQuietTicks` | 20 | closure also needs this many ticks without snowfall |
| `snow.serviceThresholdCm` | 2.0 | accumulation that creates a new generation of passes |
| `hazard.verifyConfidence` | 0.5 | review threshold (or CRITICAL severity) |
| `hazard.aggregationWindowTicks` | 10 | clustering window |
| `hazard.weightOfficial` / `hazard.weightPlow` | 0.9 / 0.8 | noisy-OR source weights |
| `plow.refillPenaltyM` | 2000 | bid penalty when the Plow must refill first |
| `protocol.*Millis` | | wall-clock watchdogs for plan, CFP and review replies |
| `clock.tickWallMillis` | 1000 | wall pacing per tick: a six-hour storm plays in about six minutes (0 = as fast as possible; `--tick-ms N`) |
| `ui.inspect` | (empty) | agent whose property panel is open at start (`--inspect AGENT`) |
| `ui.theme` | light | `light`, `dark` or `contrast` (`--dark`, `--contrast`) |
| `ui.startDialog` | true | start dialog when the window is used without input options (`--no-dialog`) |
| `ui.splash` | true | splash screen with start-up progress at launch (`--no-splash`) |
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

**Map annotations (optional).** Agents never read these; they only draw the city map:

- Each edge may carry `"name"` (e.g. `"17 Avenue SW"`) and `"roadClass"`
  (`highway | arterial | collector | local`, derived from `priority` when absent).
- A top-level `"basemap"` holds:
  - `areas` (`kind` park | water | grounds, `name`, `ring`);
  - `lines` (`kind` river | rail | a road class, `name`, `ref` for a highway shield, `widthM`
    for rivers, `points`);
  - `labels` (`kind` neighbourhood | landmark | water, `text`, `lon`, `lat`).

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
| `data/sample/district-grid.json` | synthetic 5×5 directed test grid (400 m blocks) placed in Calgary between 13 and 29 Avenue SW: 72 edges, 56 required; named after the nearest streets, with the Calgary basemap |
| `data/sample/fleet-3.json`, `fleet-6.json` | 3 and 6 identical plows |
| `data/sample/storm-6h.json`, `calm-6h.json` | six-hour storm (≈ 11.6 cm of continuous snowfall) with the three A2 §12.2 disruptions; the same storm without them (control) |
| `data/calgary/beltline-district.json` | representative district: **Calgary's Beltline**, 10–17 Avenue SW × 14 Street SW–Macleod Trail SE. 91 intersections, **288 directed edges**, all plowed, with real street names. One-way pairs: 11 Ave westbound / 12 Ave eastbound, and Macleod Trail northbound / 1 St SE southbound. Classes: arterials and Macleod Trail are class 1 (17 Ave needs two passes), collectors class 2, local streets class 3. The depot is a works yard at 10 Ave and Macleod Trail. A city basemap covers downtown, Mission, Sunalta, Victoria Park, the rivers, trails, rail and parks |
| `data/calgary/storm-6h.json`, `calm-6h.json` | the same storms on the district: ice on 17 Ave SW at 8 St, a stalled bus on 8 St SW at 13 Ave, plow-2 breaks down at tick 200 |
| `data/calgary/operator-demo.json` | operator demonstration on the Beltline: closure, official collision report, breakdown and repair, priority street, snow burst, policy switch and back (`scripts/demo.sh --operator data/calgary/operator-demo.json`) |
| `data/test/*.json` | scenarios for T3/T12 and T10; `operator-directives.json`, the operator acceptance script |

Generators (all deterministic; disruption ticks, edges and plows are fixed in the scripts):

- `scripts/make_scenarios.py`: the storm scenarios.
- `scripts/make_district.py`: the Beltline district and its scenarios.
- `scripts/calgary_basemap.py`: the shared basemap.
- `scripts/annotate_sample_grid.py`: adds names and the basemap to the test grid. It leaves
  every node, edge, length and service rule untouched.

**About the map data.** No third-party street data or map tiles are used, so there is no
licence to carry. The Beltline district follows Calgary's public numbered street grid:

- avenue and street positions are placed by hand at sketch-map accuracy (tens of metres);
- names and one-way pairs are the real ones;
- edge lengths are computed from those positions.

The rivers, trails, railway, parks and landmarks of the basemap are traced by eye. This is a
representative district in the sense of A2 §12.2, not survey data. The run records the
network's SHA-256 (`networkHash` in `metrics.txt`).

## Layout

```
codebase/
  config/run.properties        launch parameters
  data/sample/ data/calgary/ data/test/
  scripts/setup.sh run.sh demo.sh test.sh doctor.sh experiments.sh replay.sh  (Linux, macOS)
          common.sh env.sh vscode-setup.sh                                     (shared helpers)
          *.cmd + snowplow.ps1                                                 (Windows twins)
          make_scenarios.py make_district.py calgary_basemap.py annotate_sample_grid.py
  src/main/java/ca/ucalgary/seng696/snowplow/
    bootstrap/    Main, RunConfiguration, AgentLauncher, RunContext
    agents/       SnowAgent (common pipeline, directive receiver) + the five agent types + OperatorAgent
    operator/     Directive, DirectiveKind, DirectiveOutcome, OperatorConsole (queue, scripts),
                  CommandParser (typed commands), StreetNames (street phrases), Undo
    behaviours/   protocol sessions (Subscribe, Request, Contract Net, Propose, streams),
                  PlowExecutionFSM, tick dispatch
    ontology/     SnowOntology-v1 (BeanOntology), vocabulary, ContentChecks
    domain/       network (+ StreetInfo, Basemap), fleet, scenario, demand, packages, assignments,
                  hazards, overrides
    environment/  World, WorldSnapshot, CoverageLedger, RouteBoard, HazardBoard, EdgeSnowState
    planning/     GreedyPackageBuilder, LocalSearchImprover, ShortestPaths, PlanningDeadline
    validation/   InputValidator, IndependentPlanValidator, ValidationReport
    allocation/   AwardPolicy (auction order + award gate, winner selection)
    execution/    RouteExecution (one package on a tick budget), PlowMachine (Plow behaviour)
    hazard/       ClassificationRules, HazardRegister (Monitor), HazardAuthority (reviewer)
    simulation/   ClockService, Phase, Quiescence, ScenarioReader, WeatherReplay, ExperimentRunner
    io/           InputLoader, EventLogWriter, SqliteRunStore, MetricsWriter,
                  RouteBoardHistoryWriter, LogReplay
    monitoring/   ActivityBus + sinks, ObservedMessageQueue, RunStats, AgentProperties
    ui/           MonitorPanel, MonitorFrame, Theme, AgentAvatar, AgentCard, AgentNetworkView,
                  AgentInspector (agent property panels), StartDialog,
                  ActivityFeed, KpiTile, DistrictMapView (city map),                   RouteBoardTableModel, WrapLayout
  src/test/java/…              unit tests and platform integration tests (114)
```

## Gaia model to code

| Gaia role (A2 Table 4) | Agent class | DF service |
|---|---|---|
| EventCoordinator, HazardReviewer | `agents/OrchestratorAgent` | `snow-coordination` |
| RoutePlanner | `agents/RoutePlannerAgent` | `route-planning` |
| PlowOperator (×3 or ×6) | `agents/PlowAgent` | `plowing` |
| HazardAggregator | `agents/HazardMonitorAgent` | `hazard-monitoring` |
| WeatherProvider | `agents/WeatherAgent` | `weather-feed` |
| Operator (human interface; added) | `agents/OperatorAgent` | `operator-console` |

| Protocol (A2 Table 8) | FIPA / protocol name | Initiator | Responder |
|---|---|---|---|
| WeatherUpdate | `fipa-subscribe` | `WeatherSubscriber` (O, H) | `WeatherPublisher` (W) |
| RequestPlan | `fipa-request` | `PlanRequestBehaviour` (O) | `PlanRequestResponder` (R): AGREE, worker polled, PlanReady with ValidationReport, or FAILURE `((action …) (FailureReported …))` |
| AllocateRoutes | `fipa-contract-net` | `PackageAuctionBehaviour` (O) | `PackageBidResponder` (P): one session per CFP; the accepted session ends with `(done …)` after the depot return, or a FAILURE with `FailureDetail` |
| ReportProgress | `snow-progress-v1` | `PlowAgent` (P) | `StreamReceiver` (O): idempotent by receipt, checked against World |
| ReportHazard | `snow-observation-v1` | `PlowAgent` (P) | `StreamReceiver` (H); malformed content gets NOT-UNDERSTOOD |
| ReviewHazard | `fipa-propose` | `HazardMonitorAgent.Review` (H) | `HazardReviewBehaviour` (O): accept/reject carrying `HazardDecisionRecorded` |
| Directive (added) | `fipa-request`, conversation `Directive/…` | `OperatorAgent` (Op) | `DirectiveReceiver` in every agent: INFORM `DirectiveResult`, or REFUSE `((action …) (DirectiveResult …))` |

## Implementation notes

- **Phase barrier (A2 §3.4).** After announcing a phase, `ClockService` waits on
  `Quiescence` until all of these hold:
  - every agent has acknowledged the notice;
  - no agent has pending work;
  - no delivered message is waiting that the receiving agent has not looked at yet;
  - every agent thread is parked (all its behaviours blocked), so a message already taken from
    a mailbox has also been handled;
  - deliveries have stopped.

  A message no behaviour wants stops holding the clock shortly after the agent has looked at
  it, and after 10 s at most. The last two conditions keep runs identical even when the
  machine is heavily loaded and an agent thread is starved for a while.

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
- **Operator directives.** `OperatorConsole` queues each directive for the next tick.
  - When one is due, the clock runs the OPERATOR phase before WEATHER. The Operator agent sends
    one FIPA-REQUEST per directive and keeps the barrier closed until every answer is in.
  - Each agent decides in its own `onDirective`. The Weather agent adds bursts, rate, incidents
    and clearances to its replay; the Orchestrator applies overrides and queues repairs for this
    tick's REPAIR phase; the Plow changes its `PlowMachine`.
  - The Plow FSM's Failed state is no longer final, so a repair can return it to Idle; the
    Orchestrator sees the repaired Plow in World and lets it bid again.
  - `ADD_PLOW` is a platform action, run by the runtime at the tick boundary like a scripted
    join.
  - The planner's `fipa-request` responder ignores directive conversations.
- **City map.** `DistrictMapView` projects longitude/latitude to the screen and draws, in this
  order:
  1. the basemap (areas, rivers, roads cased by class, railway);
  2. the network roads, then one lane per direction coloured by the ledger;
  3. labels placed along straight runs with collision avoidance, highway shields and landmarks;
  4. the agents' state.

  Road widths follow real widths in metres down to a minimum in pixels, so zooming in shows
  single blocks and zooming out shows the whole city centre.
- **Agent construction.** Agents are constructed by `AgentLauncher` and handed to JADE with
  `acceptNewAgent`, so each receives its `RunContext` (World permissions, configuration,
  activity bus, barrier) through the constructor. A Plow joining mid-run is started the same
  way at a tick boundary.

- **Route improvement (stretch goal, A2 §1.2).** `LocalSearchImprover` first reorders the
  passes inside each greedy package (2-opt and relocate). It then moves single passes between
  packages of the same priority class when:
  - the receiving package stays within one salt load;
  - the two packages together get strictly shorter.

  Every package keeps at least one pass and its class, so the award gate (FR6) is unaffected;
  salt is recomputed in route order and the plan still goes through the independent validator
  (NFR4). Moves are tried in a fixed order and only strict improvements are taken, so plans
  stay deterministic. On the first plan this saves about 10 % on the test grid and 4.5 % on the
  Beltline.
- **Undo is a new directive.** An applied directive is never rolled back inside an agent:
  *Undo* sends its inverse as a new directive, which the agent may refuse like any other. The
  run's history therefore stays append-only, and the saved operator script replays undo too.

## Deviations from A2 (for the report)

- **JADE version.** JADE 4.5.3, built from the official GitLab source, is used when
  jade.tilab.com (4.6.0) is unreachable. The APIs used are identical.
- **Predicate encoding.** Predicates wrap one concept, as described under *Ontology encoding*
  above.
- **SQLite** is only an output index of runs and logs; runtime state stays in memory.
- **Swing monitor.** A Swing monitor was added on top of the console, CSV and JADE tools. A1
  lists "a map dashboard" as out of scope; it is a visualization of agent state, not a
  production dashboard.
- **District.** The ~300-edge district is Calgary's Beltline grid placed by hand from the public
  street grid at sketch-map accuracy, with real names and one-way pairs. It is not prepared
  street data (see *About the map data*).
- **Operator role (addition).** A2 has no human-in-the-loop role. The Operator agent, its
  Directive protocol and phase 0 (OPERATOR) were added so a person can give input to the
  agents during a run. Phase 0 only runs in ticks with a directive, so runs without operator
  input have exactly the six phases of A2.
- **Plow repair (addition).** A repaired Plow returns to Idle; in A2 Figure 13, Failed is final.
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
