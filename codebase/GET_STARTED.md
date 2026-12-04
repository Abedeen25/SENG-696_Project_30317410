# Get started

This guide takes you from a fresh download to a running Snow Plowing MAS on Linux, macOS or
Windows. You do not need to install Java, Maven or JADE yourself: one script downloads them into
the project folder, checks every download, builds the project and starts it.

For what the system does and how it is designed, see [README.md](README.md).

## 1. What you need

| | |
|---|---|
| **Operating system** | Windows 10 or 11, macOS 12 or newer (Intel or Apple silicon), or a desktop Linux (x64 or ARM64) |
| **Internet** | Only for the first setup: about 250 MB of downloads |
| **Disk space** | About 600 MB, all inside the project folder |
| **Admin rights** | Not needed. Nothing is installed outside the project folder |
| **Linux and macOS** | `bash`, `curl` and `tar`, which come with almost every system |
| **Windows** | Nothing extra. The scripts use the PowerShell that comes with Windows |

If you already have JDK 17 or newer on your `PATH`, setup uses it and skips the JDK download.

## 2. Get the code

Clone the repository with git, or download it as a ZIP and extract it. Then open a terminal in
the `codebase` folder. Every command in this guide runs from there.

```bash
git clone <repository-url>
cd <repository-folder>/codebase
```

> **Windows:** keep the folder somewhere short and local, such as `C:\Projects\snowplow`. Very
> long paths, and folders synced by OneDrive, can make the build fail.

## 3. Start it

There is one command per platform. The first time, it runs the setup automatically, which takes
about five minutes. After that it starts within seconds.

**Linux, macOS, or WSL with a desktop:**

```bash
scripts/run.sh
```

**Windows**, from Command Prompt or PowerShell, or by double-clicking `run.cmd` in the
`scripts` folder:

```bat
scripts\run.cmd
```

If you prefer to run the setup on its own first, use `scripts/setup.sh` (Linux and macOS) or
`scripts\setup.cmd` (Windows). It is safe to run again: each step that is already done is
skipped.

### What happens on the first run

| Step | Time | Where it goes |
|---|---|---|
| Download Eclipse Temurin JDK 17 and check its SHA-256 checksum | 1–3 min | `.tools/jdk` |
| Download Apache Maven 3.9 and check its SHA-512 checksum | seconds | `.tools/maven` |
| Get JADE: the official jar, or a build from the official JADE source | about 1 min | `lib/jade.jar` |
| Build the project (Maven downloads its libraries once) | about 1 min | `.tools/m2`, `target/` |

### What you see

1. **Splash screen.** A plow clears a route across a Calgary street map as the system loads.
2. **Start dialog.** Choose what to simulate:
   - the district: Calgary's Beltline, or a small test grid;
   - the storm: with disruptions, or a calm control;
   - the fleet: 3 or 6 plows;
   - the allocation policy;
   - the pace;
   - the theme (light, dark or high contrast);
   - an optional operator script.

   The defaults are a good first run. Press **Start run**.
3. **Splash again.** It shows each agent starting and registering with the JADE platform.
4. **The monitor window.** On the left is the list of agents; click one to open its property
   panel on the right, where you can direct or modify it while the storm plays out. The centre
   shows the city map and the activity feed. The default pace is one simulated minute per
   second, so a six-hour storm takes about six minutes. The speed slider changes that.

When the run ends, the window stays open so you can look around; close it to exit. Every run
writes its logs and metrics to `output/<runId>/`.

## 4. Everyday commands

| What | Linux / macOS | Windows |
|---|---|---|
| Start the system | `scripts/run.sh` | `scripts\run.cmd` |
| Guided demonstration (A2 §12.5): Beltline, 6 plows, JADE Sniffer | `scripts/demo.sh` | `scripts\demo.cmd` |
| Check the installation (changes nothing) | `scripts/doctor.sh` | `scripts\doctor.cmd` |
| Run the automated tests (a few minutes) | `scripts/test.sh` | `scripts\test.cmd` |
| Run the experiment matrix | `scripts/experiments.sh` | `scripts\experiments.cmd` |
| Replay a run's log and check it | `scripts/replay.sh output/<runId>` | `scripts\replay.cmd output\<runId>` |
| Set up or repair the tools | `scripts/setup.sh` | `scripts\setup.cmd` |

Every run command rebuilds the project first when a source file has changed.

Useful options for `run` and `demo`; add them after the command, e.g.
`scripts/run.sh --tick-ms 300`:

| Option | Effect |
|---|---|
| `--help` | List every option |
| `--no-dialog` | Skip the start dialog and use the configured inputs |
| `--tick-ms 300` | Run faster (milliseconds per simulated minute; `0` = full speed) |
| `--headless` | No window: console output, CSV logs and the SQLite database only |
| `--dark`, `--contrast` | Start in the dark or high-contrast theme |
| `--plows 3` | Use the 3-plow fleet |
| `--inspect plow-2` | Open an agent's property panel at start |
| `--no-splash` | Skip the splash screen |
| `--port 1199` | Use another JADE port, e.g. when 1099 is taken |

Defaults live in `config/run.properties`.

## 5. Working in an IDE (optional)

The project is a standard Maven project (`pom.xml`). Import it, point the IDE at a JDK 17,
and run the main class with the `codebase` folder as the working directory.

- **IntelliJ IDEA:** open `codebase/pom.xml` as a project.
  - In *Project Structure → SDK*, add `codebase/.tools/jdk`, or any JDK 17 or newer.
  - Run `ca.ucalgary.seng696.snowplow.bootstrap.Main`. Program arguments are the same
    options as above.
- **VS Code** (with the *Extension Pack for Java*): open the `codebase` folder. On Linux or
  macOS, `scripts/vscode-setup.sh` points the Java extension at the project's own JDK and
  Maven.
- **Eclipse:** use *File → Import → Existing Maven Projects*.

Run `scripts/setup.sh` or `scripts\setup.cmd` once before importing. Setup creates
`lib/jade.jar`, which the build needs.

## 6. Troubleshooting

Start with `scripts/doctor.sh` (Windows: `scripts\doctor.cmd`). It checks Java, Maven, JADE,
the build, the input files, the output folder, the JADE port and the display, and says how to
fix each problem.

| Problem | Fix |
|---|---|
| `Permission denied` when running `scripts/run.sh` | The execute bit was lost (e.g. the ZIP was extracted on Windows). Run `chmod +x scripts/*.sh`, or start it with `bash scripts/run.sh`. |
| `bad interpreter` or `$'\r': command not found` | The scripts got Windows line endings. With git: `git rm -r --cached -q scripts && git checkout -- scripts`. Without git: `sed -i 's/\r$//' scripts/*.sh` (macOS: `sed -i '' 's/\r$//' scripts/*.sh`). |
| Windows: *"running scripts is disabled on this system"* | Use the `.cmd` files. They start PowerShell with `-ExecutionPolicy Bypass` for this script only and change no settings. |
| Windows SmartScreen or antivirus blocks the download | Allow it, or run `scripts\setup.cmd` again. Every download is checked against its published checksum, and a failed check stops the setup. |
| Setup stops during a download | Check the internet connection, or the proxy (set `HTTPS_PROXY`), and run setup again. Finished steps are skipped. |
| `jade.tilab.com` unreachable | Expected: the official JADE site is often offline. Setup then builds JADE from its official source automatically. To use a jar you already have, copy it to `lib/jade.jar`. |
| The build fails behind a company proxy | Maven needs its own proxy settings in `~/.m2/settings.xml` (see the Maven proxy guide), then run setup again. |
| `JADE main container could not start (is port 1099 in use?)` | Another run is still open: close its window, or add `--port 1199`. |
| No window appears (Linux) | A display is needed. Over SSH or in a container, use `--headless`, or `--snapshot out.png` to render the window to images. In a Flatpak terminal (VS Code from Flathub), `run.sh` relaunches itself on the host desktop. If your system blocks that, run it from a normal terminal. |
| WSL: no window | Use Windows 11, whose WSL shows Linux windows, or run `scripts\run.cmd` from Windows instead. |
| macOS: a warning about the Java process or "keyboard input" | Allow it. The JADE platform listens on a local port, and the window needs normal app permissions. |
| `Input rejected before agent start` | A chosen input file is invalid. The message names the file and the problem; the samples under `data/` always work. |
| Something else | Run `scripts/doctor.sh` and the failing command again, then keep the terminal output; it names the step that stopped. |

## 7. Starting over or removing it

Everything the scripts create is inside the project folder and ignored by git:

| Folder | Contents | Safe to delete? |
|---|---|---|
| `.tools/` | JDK, Maven, the Maven library cache, the JADE source | Yes: the next run sets it up again |
| `lib/jade.jar` | The JADE runtime | Yes: setup gets it again |
| `target/` | The build | Yes: the next run rebuilds |
| `output/` | Logs, metrics and the run database | Only if you no longer need the results |

Deleting the whole project folder removes everything. Nothing was installed anywhere else.
