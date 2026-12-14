<!-- Title: Conventional Commits, e.g. `fix: install Forge 1.12.2's legacy libraries`. -->

## What and why

<!-- What this changes, and the problem it solves. Link the issue: "Fixes #123". -->

## How it was tested

<!-- `./gradlew build` runs the unit tests, including RunOrchestratorTest's fake games. Say what you ran against real
Minecraft, on which OS and targets. CI runs the sample mod's matrix on Linux and Windows through this checkout's action. -->

## Checklist

- [ ] `./gradlew build` passes.
- [ ] New code has unit tests (the Coverage check marks the lines no test or e2e run reached); install, launch and session
      changes are covered with the `FakeGame` pattern.
- [ ] `verity-api` stays Java 8 with no dependencies.
- [ ] New profile fields, CLI flags and action inputs are documented in the README (a minor release; see
      `docs/releasing.md` for what's breaking).
- [ ] I followed the [AI policy](https://github.com/prometheusreengineering/verity/blob/main/CONTRIBUTING.md#ai): I wrote or understand every line, and I'm the one discussing
      this PR.
