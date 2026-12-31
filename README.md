# Verity

Verity launches many Minecraft clients **in parallel** (vanilla, Fabric, Forge, NeoForge and Ornithe, from 1.7.10/1.8.9
to the newest releases, year-numbered versions included), with or without a visible window. Use it to test mods and tweakers
that are meant to work across versions and loaders, such as
[essential](https://github.com/prometheusreengineering/essential), on every change. It replaces
testing each version and loader by hand.

[![Download Count](https://img.shields.io/github/downloads/prometheusreengineering/verity/total?style=for-the-badge)](https://github.com/prometheusreengineering/verity/releases/)
[![Discord](https://img.shields.io/discord/1197794960985043034?style=for-the-badge&label=Discord&color=rgb(88%2C%20101%2C%20242)%20)](https://discord.gg/BFDWmPfmXg)
[![Unit tests](https://img.shields.io/endpoint?url=https%3A%2F%2Fraw.githubusercontent.com%2Fprometheusreengineering%2Fverity%2Fbadges%2Funit-tests.json&style=for-the-badge)](https://github.com/prometheusreengineering/verity/actions/workflows/verity.yml)
[![Verity](https://img.shields.io/endpoint?url=https%3A%2F%2Fraw.githubusercontent.com%2Fprometheusreengineering%2Fverity%2Fbadges%2Fgames.json&style=for-the-badge)](https://github.com/prometheusreengineering/verity/actions/workflows/verity.yml)
[![Coverage](https://img.shields.io/endpoint?url=https%3A%2F%2Fraw.githubusercontent.com%2Fprometheusreengineering%2Fverity%2Fbadges%2Fcoverage.json&style=for-the-badge)](https://github.com/prometheusreengineering/verity/actions/workflows/verity.yml)

- **One profile, many clients.** A profile holds the targets (versions × loaders), the mods, and every setting. Edit it
  once and every target uses the change.
- **Handles everything itself.** Verity downloads Minecraft, assets, libraries, Fabric/Ornithe/Forge/NeoForge (it runs
  the installers' processors itself) and the right Java runtime for each version into its own data folder. It never
  reads or writes your `.minecraft`, and by default game processes also get a sandboxed home/`APPDATA`.
- **Headless or headful.** Headless clients render for real but invisibly: one private Xvfb per client on Linux, or a
  hidden Win32 desktop per client on Windows, with Mesa software OpenGL for machines without a GPU (CI).
- **Real results.** Your mod reports checks through the tiny `verity-api` (Java 8, no dependencies, safe to shade).
  Crashes, early exits and timeouts fail the target, and crash reports are collected.
- **Built for CI.** A CLI and a GitHub Action that plans the run across runners itself, with JUnit XML, JSON and
  self-contained HTML reports.

## Contents

- [Quick start](#quick-start)
- [Profiles](#profiles)
- [Reporting results from your mod (verity-api)](#reporting-results-from-your-mod-verity-api)
- [Prepared clients](#prepared-clients)
- [Mods from Modrinth](#mods-from-modrinth)
- [How mods are assigned to targets](#how-mods-are-assigned-to-targets)
- [Headless mode](#headless-mode)
- [Accounts](#accounts)
- [CLI reference](#cli-reference)
- [CI / GitHub Actions](#ci--github-actions)
- [Where things are stored](#where-things-are-stored)
- [Building from source](#building-from-source)
- [Limitations](#limitations)

## Quick start

Verity needs Java 25 to run. Each game client gets its own Java runtime, downloaded automatically: Java 8 for old
versions, 17/21/25 for new ones. On Fabric and Ornithe, a mod that requires a newer Java in `fabric.mod.json`
(`"depends": { "java": ">=25" }`) gets the oldest Mojang runtime that satisfies it, as Fabric Loader would otherwise
refuse to start.

```bash
# verity-cli.jar from a release, or build it: ./gradlew :verity-cli:shadowJar
java -jar verity-cli.jar profile new essential \
  -t 1.8.9:forge -t 1.12.2:forge -t 1.20.1:fabric -t 1.20.1:forge -t 1.21.1:neoforge \
  -m "/path/to/essential/target/prometheus-*.jar" -m /path/to/essential-jars/
java -jar verity-cli.jar plan essential -v     # which jar goes where (dry run)
java -jar verity-cli.jar run essential         # run everything in parallel
```

On Linux, headless mode needs Xvfb and Mesa: `sudo apt install xvfb x11-xserver-utils libgl1-mesa-dri`.

The first run of each version downloads a few hundred MB, and Forge/NeoForge install steps take a minute or two.
Later runs reuse the cache.

## Profiles

Profiles are JSON files. `verity profile new` and `import` store them in `<home>/profiles/`. A profile can also live in your mod's repository
(`verity.json`), where relative paths resolve against the file.

```jsonc
{
  "name": "essential",
  "targets": [
    { "minecraft": "1.8.9",  "loader": "forge" },                              // loaderVersion: recommended (default)
    { "minecraft": "1.20.1", "loader": "fabric", "loaderVersion": "0.16.14" }, // pinned
    { "minecraft": "latest" },                                                 // newest vanilla release
    { "select": { "minecraft": ">=1.20", "loaders": ["fabric", "neoforge"], "latestPatchOnly": true } }
  ],
  "mods": [
    { "path": "target/prometheus-*.jar" },               // glob: re-evaluated each run, so rebuilt jars are picked up
    { "path": "deps/essential/" },                       // folder: every jar inside, matched per target
    { "path": "deps/old-lib.jar", "loaders": ["forge"], "minecraft": "<=1.12.2" },  // manual rule
    { "modrinth": "essential" }                          // Modrinth: right file per target, plus required deps
  ],
  "files": [
    { "from": "test-configs/essential.json", "to": "essential/config.json" },
    { "from": "deps/fabric-cache/", "to": ".", "loaders": ["fabric"] }   // only into Fabric games
  ],
  "jvm":     { "memoryMb": 2048, "args": ["-Dmymod.debug=true"] },
  "game":    { "args": [], "env": {} },
  "display": { "mode": "headless", "width": 854, "height": 480, "softwareGl": "auto", "maxFps": 30 },
  "account": { "type": "offline", "username": "Verity" },
  "test":    { "startupTimeoutSec": 600, "timeoutSec": 900, "shutdownGraceSec": 10, "vanillaSmokeSec": 60, "smokeSec": 0 },
  "run":     { "maxParallel": 0, "keepInstances": false, "isolateHome": true, "onlyTargetsWithAllMods": false, "assets": "full" }
}
```

| Setting | Meaning |
|---|---|
| `targets[].loaderVersion` | `recommended` (Forge promotion, newest stable Fabric/NeoForge), `latest`, or an exact version |
| `targets[].client` | A client with its own launcher that you downloaded already: see [Prepared clients](#prepared-clients) |
| `targets[].select.minecraft` | Version range: `>=1.20`, `1.20.x`, `>=1.16 <1.21`, `~1.20.1`, `[1.8.9,1.12.2]`, `1.8.9 \|\| >=1.21`, `latest`, `*` |
| `select.latestPatchOnly` / `limit` | Keep only the newest patch of each minor line, and/or the N newest versions |
| `targets[].os` | Only on these OSes: `linux`, `windows`, `macos`. Empty (default) runs everywhere; a target several entries list runs on every OS any of them allows. Plan mode gives each OS only its own targets, e.g. every version on Linux and only the newest ones on Windows |
| `select.modrinth` | Modrinth projects: keep only the (version, loader) pairs all of them publish files for |
| `mods[].path` / `mods[].modrinth` | A local file/folder/glob, or a Modrinth project slug/id (exactly one per entry) |
| `mods[].match` | `auto` (use jar metadata), `always`, `never` |
| `mods[].agent` | Attach the jar with `-javaagent` instead of putting it in the mods folder: it goes to every target its `loaders`/`minecraft` rules allow, vanilla included. Local jars only |
| `files[].from` / `to` | A file or folder, copied to `to` in the game folder (`.` is the folder itself; default: its name) before every launch |
| `files[].loaders` / `minecraft` | Only into games of these loaders and Minecraft versions (a range, as for `mods[]`). Without them, a file goes to every game |
| `mods[].version` / `channel` / `dependencies` | Modrinth only: pin a version, allow `beta`/`alpha` builds, install required dependencies (default on) |
| `display.mode` | `headless` (invisible, real rendering) or `window` |
| `display.softwareGl` | `auto`, `on`, `off`: Mesa llvmpipe instead of the GPU driver |
| `display.maxFps` | Frame rate limit, 10 to 260 (unlimited), unless the profile's own `options.txt` sets one. Software OpenGL draws on the CPU, so a lower limit leaves more of it to the other clients |
| `test.startupTimeoutSec` | The mod must connect through verity-api within this time |
| `test.timeoutSec` | `Verity.finish()` must be called within this time |
| `test.vanillaSmokeSec` | A vanilla client that never connects (no agent reports through verity-api) passes after running this long without crashing (0 = require the hook) |
| `test.retryNativeCrashes` | Run a client once more if it dies of a native fault (access violation, fatal signal or JVM error log) without a Minecraft crash report, or if Forge's or NeoForge's early loading window crashed it by reading a missing setting (default on). CI runners rarely have such crashes; a real bug crashes again. The result's `retriedAfter` says how the first attempt ended, and its logs stay in `targets/<id>/attempt-1/` |
| `test.launches` | Start each client this many times in the same instance (default 1), so a mod can check what outlasts a restart. `-Dverity.launch` says which launch it is, from 1. Every launch has to pass, and their checks add up; the earlier ones' logs stay in `targets/<id>/launch-<n>/` |
| `test.smokeSec` | Modded targets pass after running this long without crashing, unless the mod reports through verity-api (0 = the mod must report) |
| `run.onlyTargetsWithAllMods` | Skip targets where some mod entry has no file. An entry whose own `loaders`/`minecraft` rules exclude the target doesn't count. Skipped targets don't fail the run |
| `run.maxParallel` | Clients at once. `0` = automatic: half the CPU cores, limited by memory |
| `run.keepInstances` | Keep worlds/configs between runs instead of starting each client fresh |
| `run.isolateHome` | Point `user.home` and the per-user folders (`HOME` and `XDG_DATA_HOME`/`XDG_CONFIG_HOME`/`XDG_CACHE_HOME`/`XDG_STATE_HOME`, or `APPDATA`/`LOCALAPPDATA`) into the instance |
| `run.assets` | `full` (default) downloads Minecraft's assets; `none` starts the game with an empty asset index: no sounds and no languages but English, and thousands fewer files to download per version |

Every target is one client: `1.20.1-fabric` → `<home>/instances/<profile>/1.20.1-fabric/game` is its game directory.

## Reporting results from your mod (verity-api)

Verity can't tell whether *your* mod worked unless the mod reports it, so the main pass/fail signal comes from inside
the game. `verity-api` is a single class with no dependencies that compiles for Java 8. It doesn't touch Minecraft or
loader classes, so it behaves the same everywhere. When the game wasn't started by Verity, every call does nothing,
so you can leave the calls in release builds.

```java
import ing.prometheusreengineer.verity.api.Verity;

// e.g. at the end of your initialization, or once your universal adapter has resolved the game classes
Verity.test("adapter resolves Minecraft classes", () -> {
    if (Adapter.minecraftClass() == null) throw new AssertionError("not resolved");
});
Verity.pass("mixins applied");
Verity.fail("cosmetics unlocked", "expected 120, got 0");
Verity.log("detected Minecraft " + Adapter.version());
Verity.attach("dump.json", bytes);   // shows up in the report
Verity.finish();                     // done: Verity records the result and closes the game
```

A target passes when `finish()` is called and none of its checks failed. It fails if the game crashes, exits before
`finish()`, never connects (`startupTimeoutSec`), or doesn't finish in time (`timeoutSec`).

**Getting the API.** Copy the single source file into your mod under your own package, or take `verity-api-<v>.jar`
from a release (or run `./gradlew :verity-api:publishToMavenLocal`) and shade it. **If you shade it, relocate it** (for example to
`your.mod.shadow.verity`): on Forge 1.17+ and NeoForge, two jars containing the same package won't load.

`samples/testmod` is a complete universal example: one jar that loads on Fabric, legacy Forge (1.7.10–1.12.2), modern
Forge and NeoForge without depending on any Minecraft class.

**Java agents.** A mod entry with `"agent": true` is attached with `-javaagent`, so it also runs on vanilla, where no
mod can. An agent reports through verity-api like a mod. On vanilla 1.14.4+, Verity also passes
`-Dverity.mappings=<file>`: Mojang's client mappings (official name → obfuscated name, ProGuard format), so an agent
can find game classes by their real names. `samples/testagent` is the example: it passes a target only once the game
reaches its main menu, on vanilla and every loader, by sampling the render thread (the thread running
`net.minecraft.client.main.Main.main`) until a title-screen frame shows up. Verity's own matrices run it next to the
sample mod, and it checks that the mod loaded.

## Prepared clients

Verity installs Minecraft and its loaders itself. A client with its own launcher (Lunar Client, LabyMod) it can still
run, once something else has downloaded it: give the target a `client` file.

```json
{ "targets": [ { "minecraft": "1.21.11", "loader": "fabric", "client": "clients/1.21.11-fabric/client.json" } ] }
```

The file is in Mojang's version format, plus the Java and the class path:

```json
{
  "java": "jre/bin/java",
  "classpath": ["client.jar", "libraries/a.jar"],
  "mainClass": "com.example.Main",
  "mods": "mods",
  "arguments": {
    "jvm": ["-Dexample.dir=${client_directory}", "-cp", "${classpath}"],
    "game": ["--username", "${auth_player_name}", "--accessToken", "${auth_access_token}", "--gameDir", "${game_directory}"]
  }
}
```

Paths are relative to the file's folder, except `mods`, where the profile's mods go in the game directory. The
arguments take Mojang's placeholders, and `${client_directory}` for that folder. `minecraft` and `loader` only say which
mods fit. Everything else works as for any target: the account, the display, the checks and the reports.

## Mods from Modrinth

A mod entry can name a Modrinth project instead of a file. For every target, Verity picks the newest file that
project published for that Minecraft version and loader (release builds unless `"channel": "beta"`/`"alpha"`, or a
pinned `"version"`). It also adds the file's required dependencies, such as Fabric API, and downloads everything into
`<home>/mods-cache`. NeoForge 1.20.1 falls back to the project's Forge files.

To run on exactly the versions a project supports, give a selector `"modrinth": [...]`. For example, to test a
universal mod you build yourself against every version and loader Essential is published for:

```json
{ "name": "prometheus-x-essential",
  "targets": [ { "select": { "modrinth": ["essential"] } } ],
  "mods": [ { "path": "target/prometheus-*.jar" },
            { "modrinth": "essential" } ],
  "run":  { "onlyTargetsWithAllMods": true },
  "test": { "smokeSec": 180 } }
```

- The selector can be narrowed with `"minecraft"` (a range), `"loaders"`, `"latestPatchOnly"` and `"limit"`. With
  several projects it keeps only the pairs all of them support.
- `onlyTargetsWithAllMods` is the safety net for any target list, not just Modrinth selectors. A target where some
  entry contributes no jar (for example, your own mod's metadata excludes that version) is reported as skipped
  instead of running without it. An entry kept off a target by its own `loaders`/`minecraft` rules isn't missing
  there, so a dependency only one loader needs doesn't skip the others.
- `smokeSec` makes a modded client pass once it has survived that long, for mods that don't call verity-api yet.

CLI equivalents: `verity profile new <name> --select-modrinth essential --modrinth essential -m "target/*.jar"
--only-with-all-mods --smoke 180`. `verity modrinth versions essential` lists what a project supports, and
`verity plan <profile>` shows the file picked for each target. In the app, use **Mods → Add from Modrinth…** and the
**Only on Modrinth for** field in the Targets range dialog.

## How mods are assigned to targets

Projects like Essential ship a different jar per version and loader. Verity reads each jar's metadata and installs it
only where it fits:

| Metadata | Read from | Applies to |
|---|---|---|
| `fabric.mod.json` (`depends.minecraft`) | Fabric | Fabric and Ornithe targets |
| `META-INF/mods.toml` (`minecraft` versionRange) | Forge 1.13+ | Forge 1.13+, NeoForge 1.20.1 |
| `META-INF/neoforge.mods.toml`, or `mods.toml` depending on `neoforge` | NeoForge | NeoForge |
| `mcmod.info` (`mcversion`), `TweakClass`/`FMLCorePlugin` manifest | LaunchWrapper Forge | Forge ≤ 1.12.2 |

- A jar whose metadata for the target's loader excludes the version is skipped.
- A jar with metadata for exactly one *other* loader is skipped. A multi-loader jar is installed everywhere.
- Jars without any metadata (plain libraries) go everywhere except vanilla.
- Java agents (`"agent": true`) go everywhere, vanilla included, unless their rules say otherwise.
- An entry with manual rules (`loaders`, `minecraft`) or `match: always` ignores metadata.

`verity plan <profile> -v` shows the decision and the reason for every jar on every target.

## Headless mode

| OS | How |
|---|---|
| Linux | One `Xvfb` server per client (`-displayfd`, so there are no display-number races) with Mesa llvmpipe. Requires `xvfb`, `libgl1-mesa-dri` and, for ≤1.12.2 (LWJGL 2), `x11-xserver-utils` (provides `xrandr`). |
| Windows | Each client runs on its own hidden Win32 desktop (`CreateDesktop`), so windows never appear or steal focus. GPU drivers often won't accelerate a desktop that isn't displayed, so `softwareGl: auto` uses Mesa ([mesa-dist-win](https://github.com/pal1000/mesa-dist-win), downloaded once) by launching the game from a copy of its Java runtime with Mesa's `opengl32.dll` next to `java.exe`. This works for LWJGL 2 and 3 and on GPU-less CI runners. |
| macOS | Not a target platform. `headless` falls back to normal windows. |

Use `--display window` (or the profile setting) to watch the clients.

## Accounts

Profiles use offline accounts by default, so no login is needed. To test features that need Mojang/Microsoft services:

```bash
verity account login          # device code: open microsoft.com/link and enter the code
verity account list
```

Then set `"account": {"type": "msa"}` (plus `"id"` if several accounts are stored). Tokens are stored in
`<home>/accounts/accounts.json`, readable only by the owner on Linux. For CI, store the output of
`verity account ci-token <name>` in a secret and expose it as `VERITY_MSA_REFRESH_TOKEN`.

## CLI reference

```text
verity run <profile|file> [--only 1.20.1-fabric,1.8.9] [--shard I/N] [--parallel N] [--display headless|window]
                          [--report-dir DIR] [--[no-]keep-instances] [--logs]
verity prepare <profile>        install everything, don't launch (CI cache warm-up)
verity plan <profile> [-v] [--resolve] [--shard I/N]
verity matrix <profile> [--os linux,windows] [--max-runners 20] [--knee-seconds 15] [--history DIR] [--caches FILE]
                        plan a CI run across runners, as GitHub Actions matrix JSON
verity profile list | show <p> | new <name> -t MC[:LOADER[:VERSION]] -m PATH [--modrinth PROJECT[@VERSION]]
               [--select RANGE --loaders a,b --latest-patch] [--select-modrinth PROJECT,...] [--only-with-all-mods]
               [--smoke SECONDS] | rm <p> | import <file> | export <p> <file>
verity modrinth search <query> | versions <project> [--mc 1.20.1 --loader fabric] [--channel beta]
verity versions [vanilla|fabric|forge|neoforge|ornithe] [--mc 1.20.1]
verity account login | list | rm <name> | ci-token <name>
verity cache info | clean [--all] [--meta]
Global: --home DIR (or VERITY_HOME)
Exit codes: 0 all passed (skipped targets don't count) · 1 some target failed · 2 configuration error · 3 internal error
```

## CI / GitHub Actions

Add a `verity.json` to your mod repository and use the action:

```yaml
jobs:
  verity:
    strategy:
      matrix:
        os: [ubuntu-latest, windows-latest]
    runs-on: ${{ matrix.os }}
    steps:
      - uses: actions/checkout@v4
      - run: mvn -B package            # build your mod
      - uses: prometheusreengineering/verity@v2
        with:
          profile: verity.json
          # only: "1.8.9,1.20.1-fabric"
          # parallel: "3"
```

The action installs Xvfb/Mesa on Linux, caches the Minecraft/loader/Java downloads between workflow runs, writes a
results table to the job summary, uploads the reports as an artifact, and fails the job if any target fails.
It runs the Verity release it was used at: `@v2` takes the newest 2.x.y, `@v2.0.0` exactly that one (override with
`version`, or point `jar` at your own build). On Windows it also turns off Defender's real-time scanning for the job, which otherwise scans every file the cache
restores; set `defender: keep` on self-hosted runners. `.github/workflows/verity.yml` runs Verity's own end-to-end matrix
with the sample agent and mod (`samples/testmod/verity.json`), and `all-targets.yml` runs every version nightly.

**Real accounts.** The games' logs name the account they sign in with, and anyone can download a public repository's
artifacts. Set `upload-report: "false"` for such a run to keep its report on the runner.

**Untrusted code.** The game runs your mod, so on a pull request it runs the pull request's code. Verity never passes
its own credentials to the game (`VERITY_MSA_REFRESH_TOKEN`, `GITHUB_TOKEN`, `GH_TOKEN`, `ACTIONS_*`); the game only
gets the Minecraft session it plays with. Keep a Microsoft account's token in a GitHub environment with required
reviewers, not in a repository secret, so every run that uses it waits for approval. To test pull requests from forks
(which never get secrets through `pull_request`), run them with `pull_request_target`, check out the pull request's
head, and set `cache: read`: such runs count as the base branch, so `read` restores the caches without letting the
pull request's code save into the ones the base branch uses (`cache: false` skips restoring too).

Each profile gets two caches per job, renewed weekly: one shared by every OS (assets, versions, installers, mods,
metadata, libraries) and one for the OS (Java runtimes, native libraries, Mesa and 7-Zip on Windows, Xvfb packages on
Linux). Verity's home lives in `.verity-home` in the workspace, because a cache only restores across OSes from a
relative path. To split a profile across jobs with `only` or `shard`, add a prepare job per OS first, because those jobs
restore the caches but don't save them. A prepare job does nothing when the caches are already complete, and
`continue-on-error` lets the tests run (and download what they need) if it fails:

```yaml
jobs:
  prepare:
    continue-on-error: true
    strategy:
      matrix:
        os: [ubuntu-latest, windows-latest]
    runs-on: ${{ matrix.os }}
    steps:
      - uses: actions/checkout@v4
      - run: mvn -B package            # the profile's mods must exist
      - uses: prometheusreengineering/verity@v2
        with:
          mode: prepare
          profile: verity.json
  verity:
    needs: prepare
    strategy:
      matrix:
        os: [ubuntu-latest, windows-latest]
        loader: [fabric, forge, neoforge]
    runs-on: ${{ matrix.os }}
    steps:
      - uses: actions/checkout@v4
      - run: mvn -B package
      - uses: prometheusreengineering/verity@v2
        with:
          profile: verity.json
          only: ${{ matrix.loader }}
```

A client is CPU-bound, so a runner finishes about the same number of targets a minute however many clients it runs, and
more runners are what make a run faster. `shard` splits the targets evenly, with each loader spread across the shards,
and works from the current target list, so it keeps up with profiles that select versions automatically:

```yaml
    strategy:
      matrix:
        shard: [1, 2, 3, 4, 5, 6]
    steps:
      - uses: prometheusreengineering/verity@v2
        with:
          profile: verity.json
          shard: ${{ matrix.shard }}/6
```

### Fastest CI: let Verity plan the run

In `plan` mode the action decides everything for you: how many runners (up to `max-runners`, adding one only while it
saves at least `knee-seconds`), how to split the runners between the OSes so they finish together, which targets each
runner gets, and how to group the caches. Targets are cached in groups of neighbouring Minecraft versions, and each
runner restores only its group's caches instead of the whole profile's. Missing caches are filled by one prepare job
per group and OS, all at once. The plan learns from the last finished run of the same workflow, so a slow mod gets more
runners; the plan job needs `actions: read` for that and to see which caches exist. No other job needs it.

```yaml
permissions:
  contents: read

jobs:
  plan:
    runs-on: ubuntu-latest
    permissions:          # replaces the workflow's permissions for this job
      contents: read
      actions: read
    outputs:
      prepare: ${{ steps.plan.outputs.prepare }}
      shards: ${{ steps.plan.outputs.shards }}
      has-prepare: ${{ steps.plan.outputs.has-prepare }}
    steps:
      - uses: actions/checkout@v4
      - id: plan
        uses: prometheusreengineering/verity@v2
        with:
          mode: plan
          profile: verity.json
          os: linux,windows
          # max-runners: "20"

  prepare:
    needs: plan
    if: needs.plan.outputs.has-prepare == 'true'
    continue-on-error: true
    strategy:
      matrix: ${{ fromJSON(needs.plan.outputs.prepare) }}
    runs-on: ${{ matrix.runner }}
    steps:
      - uses: actions/checkout@v4
      - run: mvn -B package            # the profile's mods must exist
      - uses: prometheusreengineering/verity@v2
        with:
          profile: verity.json
          job: ${{ toJSON(matrix) }}

  verity:
    needs: [plan, prepare]
    # Also when prepare was skipped because every cache exists.
    if: ${{ !cancelled() && needs.plan.result == 'success' }}
    strategy:
      fail-fast: false
      matrix: ${{ fromJSON(needs.plan.outputs.shards) }}
    runs-on: ${{ matrix.runner }}
    steps:
      - uses: actions/checkout@v4
      - run: mvn -B package
      - uses: prometheusreengineering/verity@v2
        with:
          profile: verity.json
          job: ${{ toJSON(matrix) }}
```

The plan job writes its decisions and predicted times to the job summary. The same `verity matrix` command is on the
CLI. Group caches still count against GitHub's 10 GB per repository; the plan keeps them under `--cache-budget-gb`
when it can, and says so when even one group is too big.

## Where things are stored

`%LOCALAPPDATA%\Verity` on Windows, `$XDG_DATA_HOME/verity` (`~/.local/share/verity`) on Linux, or `--home` /
`VERITY_HOME`:

```text
libraries/ assets/ versions/ runtimes/ installers/ tools/   shared caches (safe to delete)
mods-cache/                                                 mods downloaded from Modrinth
meta-cache/                                                 version lists (cached, work offline once fetched)
profiles/  accounts/  settings.json                         your configuration
instances/<profile>/<target>/{game,natives,home}            one isolated directory per client
runs/<timestamp>-<profile>/                                 report.html, report.json, junit.xml, targets/<id>/…
```

Each target's report folder contains `output.log` (raw stdout/stderr), `console.log` (readable), `latest.log`,
`command.txt` (the exact java command, token redacted), `crash-reports/` and `attachments/`.

## Building from source

[CONTRIBUTING.md](CONTRIBUTING.md) has the details: tests, CI, the rules and releasing.

```bash
./gradlew build                         # all modules + unit tests (incl. an end-to-end run with fake game JVMs)
./gradlew :verity-cli:shadowJar         # verity-cli/build/libs/verity-cli-<v>-all.jar
./gradlew :samples:testmod:shadowJar    # the universal sample mod
./gradlew :samples:testagent:shadowJar  # the sample Java agent (main-menu check)
```

| Module | Contents |
|---|---|
| `verity-api` | The Java 8 test-hook API mods use |
| `verity-core` | Metadata, installers (vanilla/Fabric/Forge/NeoForge), Java runtimes, launching, displays, mod assignment, orchestration, reports |
| `verity-cli` | picocli command line |
| `samples/testmod` | Universal sample mod and Verity's own e2e profiles |
| `samples/testagent` | Sample Java agent: passes once the game reaches its main menu, on vanilla and every loader |

## Limitations

- Forge/NeoForge versions are installed by Verity running the official installer's steps. Releases whose installers
  don't follow the standard formats (some very old 1.7.10 builds) may fail; pin a different `loaderVersion` in that
  case.
- Fabric targets need versions Fabric supports (1.14+). Legacy Fabric and Quilt are not supported yet.
- macOS can run clients only in windowed mode.

## Disclaimer

This project is intended for educational purposes only. We are not responsible for any damage caused by this project.

Verity is not affiliated with or endorsed by Mojang Studios, Microsoft, or the Fabric, Forge or NeoForge projects.
Minecraft and its assets belong to their owners. Verity downloads them from their official sources at run time and
never redistributes them.

## License

AGPL-3.0-or-later © Prometheus Reengineering
