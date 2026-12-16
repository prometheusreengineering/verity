# Contributing

Want help contributing? Join the [Discord](https://discord.gg/BFDWmPfmXg)!

Please use [Conventional Commits](https://www.conventionalcommits.org/en/v1.0.0/) in your pull request titles.

## Code Contributions

### Building and testing

Gradle builds everything with a Java 21 toolchain; run it on JDK 21 (Gradle 8 doesn't start on newer ones):

```bash
./gradlew build                         # all modules + unit tests, with coverage in <module>/build/reports/jacoco
./gradlew :verity-core:test --tests '*RunOrchestratorTest*'
./gradlew :verity-cli:shadowJar         # verity-cli/build/libs/verity-cli-<v>-all.jar
./gradlew :samples:testmod:shadowJar :samples:testagent:shadowJar   # the sample mod and agent the e2e runs use
```

| Module | Contents |
|---|---|
| `verity-api` | The hook mods report through. **Java 8, no dependencies**: mods shade and relocate it |
| `verity-core` | Metadata, installers, Java runtimes, launching, displays, mod assignment, orchestration, CI planning, reports |
| `verity-cli` | The picocli command line, released as `verity-cli.jar` |
| `samples/testmod`, `samples/testagent` | A sample mod and agent for every loader, and Verity's own e2e profiles |

Tests tagged `e2e` need the network and real games, and only run with `-Pe2e`. Anything touching install, launch or
session logic is tested against fake game JVMs (`FakeGame`, as `RunOrchestratorTest` does) from a pre-seeded home, so
it needs no network.

Real Minecraft only runs in CI, through this checkout's `action.yml` in plan mode, on Linux and Windows:
- `verity.yml`, on every pull request, push to `main` and daily: the unit tests on both OSes, then the sample mod on
  the newest patch of every minor version, vanilla and each loader (`samples/testmod/verity.json`).
- `all-targets.yml`, nightly: every version Verity supports (`samples/testmod/verity-all.json`), with nothing cached,
  since older patches and first installs are where launcher bugs hide.

The pull request shows the results as the Tests, Games and Coverage checks, with no comments. The Coverage check
merges the unit tests with the CLI as the e2e jobs ran it, and marks the lines your change added that nothing ran.
Locally, keep `-p` at about 3: each client plus Mesa takes several GB.

### Rules

- **Never touch the user's `.minecraft`.** Everything lives under the Verity home.
- **The game never gets Verity's credentials.** It runs the code under test, a pull request's on CI, so
  `GameEnvironment` strips them; launch games only through `JdkGameProcess` and `Win32HiddenDesktop`.
- **Compare Minecraft versions with `McVersion`**, never as strings, and ranges with `VersionPredicate`.
- **Downloads go through `Downloader`**, which verifies hashes and sizes and moves files into place atomically.
- [CLAUDE.md](CLAUDE.md) has the rest: Forge's installer processors, the action's caches, plan mode, and what each
  version and loader needs.

### Releasing

Write the release notes in `.github/release-notes/v<version>.md` (in [the pattern every release follows](https://github.com/prometheusreengineering/.github/blob/main/RELEASE_NOTES.md)), commit, then push a tag like `v1.3.0` from `main`.
The release workflow builds and tests that version, deploys `verity-api` to our Maven repository and GitHub Packages,
creates the GitHub release the action downloads the CLI from, and moves the major tag (`v1`). How to pick the version,
and what counts as breaking: [docs/releasing.md](docs/releasing.md).

### AI

The use of AI-generated code is allowed so long as
 - It is used alongside human-generated code (fully vibe-coded PRs are not allowed)
 - You are the one creating and discussing the PR. We do not want to talk to your agent.
 - You are able to explain the code your agent has written as if you wrote it.
