# Releasing 2.0.0: where it stands (2 Dec 2026, updated 5 Dec 2026)

A working note for the release of the free-grid cities. Delete it once 2.0.0 is out (its content then lives in
`CHANGELOG.md`, `docs/HISTORY.md` and `docs/TESTING.md`).

## State

- **5 Dec 2026, e9 (`31e1fb0`):** after the approval of e8, the author asked for a scrap chest in every park fountain
  (`chests/park/chest`, was an empty chest in 50%). The world changes on purpose, so **e8 is no longer the last
  approved jar**: e9 waits for the author's test in the game, and the battery and `tools/verify/reference/` must be
  re-run and updated before the release (step 2 below compares with e8, which no longer holds). The text below
  describes the state at e8.

- Branch `malha-livre`, pushed to `origin/malha-livre`, head `f286cdd`. Stages 0 to 7 of the plan
  (`Projetos Claude/AMC-ideias-quarteiroes/prompt_quarteiroes_v2.md`, item 9) all done, tested in the game and
  approved by the author; the last jar is `2.0.0-malha-livre-e8` (`mod_version` in `gradle.properties`), in the
  test instance `~/.local/share/ElyPrismLauncher/instances/AMC malha-livre/` (opened with
  `~/.local/bin/PineconeMC-Linux-x86_64.AppImage --launch "AMC malha-livre"`, no `--offline`).
- `main` is at `b654636` (1.1.1, not released), the point `malha-livre` started from: `main` has not moved since, so
  `malha-livre` goes onto it as a fast-forward, with no conflict. The branch does not touch `structures/`.
- Last release: `v1.1.0` (annotated tag on `bae95ef`, 27 Nov 2026, asset `abandonedmoderncity-1.1.0.jar`, notes = the
  1.1.0 section of the changelog). 1.1.1 was never released; its change (one zombie spawner per house) is listed in
  the 2.0.0 section.
- Already prepared on the branch: `README.md` (installs `abandonedmoderncity-2.0.0.jar`, the old-worlds limitation),
  `CHANGELOG.md` (section "2.0.0 — not released"), `docs/TESTING.md` section 6 heading.
- References of the battery: `tools/verify/reference/` (from the e7 runs of 20261027); the per-chunk files of those
  runs are in `run/reference-renders/e7-834700a/` (ignored by git), for a block by block comparison.
- The working tree also holds the author's own uncommitted work: changes and deletions under `structures/` (the
  originals reorganized) and the folder `kitty/`. They are not part of the release: never stage them (no `git add -A`,
  `.` or `-a`), never stash, reset or check out over them without the author's say.

## Decisions left to the author

1. Release with the open findings or fix one first (`docs/TESTING.md`, section 3, the table of findings):
   - **89**: a floating vine near the city t01 of seed 3478477863671517581, on ground the mod raised (the third in
     that place); cause not found.
   - **90**: the natural sand in the 3 layers under a lot floor falls into a natural pocket of water beneath it in the
     game, leaving air under a house (seen once); `ChunkBuilder.foundationGap` does not take a falling block over air
     or a liquid for a gap. A fix changes the world (a new jar and test).
   - **91 (b)**: target t06 of 20261027 (the longest ramp, a highway target) had 10 more mod positions in a run of
     e5.1 than in the later runs; not located (possibly finding 65). **91 (a)** is only the audit's
     `fountain_chests` count (the blocks the same); a possible change of the audit, not decided.
2. A proposed line for rule 7 of `CLAUDE.md` (the author's rule): a difference only in `fountain_chests` with
   identical per-chunk files is the audit's count; the per-chunk files of a reference live in
   `run/reference-renders/`.
3. The release date written in the changelog.

## Steps (each one asked for before it is done; the outward ones are pushes)

1. `mod_version=2.0.0` in `gradle.properties`; the changelog heading `## 2.0.0 — <date>`; the TESTING section 6
   heading; `JAVA_HOME=/usr/lib/jvm/java-21-openjdk ./gradlew cleanTest build --no-build-cache` (108 tests,
   `FingerprintTest` unchanged: the version does not change the world).
2. The battery on the 4 seeds and the quick run with `structureOvergrowth = false`
   (`tools/selftest.sh full`, then `quick 20261027`), compared with the references and, block by block, with the
   per-chunk files; the jar the same as e8 file by file but the version line. Commit (docs in the same commit).
3. A tag on the old `main` before moving it (`b654636`), so 1.1.1 stays findable.
4. Move `main` to `malha-livre` without a checkout over the author's files: `git fetch . malha-livre:main`
   (a fast-forward only), then push `main`.
5. Annotated tag `v2.0.0` on that commit; push it.
6. `gh release create v2.0.0 build/libs/abandonedmoderncity-2.0.0.jar` with the 2.0.0 section of the changelog as its
   notes; check the asset's size and SHA-256.
7. Afterwards: a new "not released" section in the changelog for the next version, and this note deleted.
