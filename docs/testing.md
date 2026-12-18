# Testing

There are three layers. All of them run through Gradle; the wrapper script below sets the JDK and the Gradle home.

## Running
- Wrapper: `/var/lib/mclab/agent/tools/stasis-build.sh [gradle task...]` (default `build`).
  - It sets `JAVA_HOME` (JDK 25 from the nix store) and `GRADLE_USER_HOME=/var/lib/mclab/agent/mods/gradle-home`.
  - It writes the whole log to `/var/lib/mclab/agent/stasis-build.log` and prints only `exit N; log: ...`.
    Read the log for failures.
- `stasis-build.sh build`: compiles, runs the unit tests (`test`) and `:towergen:test`, and builds the jar in
  `build/libs/`.
- `stasis-build.sh test`: unit and property tests of the mod only.
- `stasis-build.sh :towergen:test`, and `./gradlew :towergen:slowTest [-Dtowergen.random=N -Dtowergen.seed=S]`.
- `stasis-build.sh runGameTestServer`: every GameTest, headless. It exits non-zero if a required test fails.
  The results are at the end of `run/logs/latest.log` ("All N required tests passed"; 240 once tower-core-2, tower-lightning-2 and grip-gloves-2 have landed).
- One GameTest by hand: `./gradlew runServer` (or `runClient`), then `/test run stasisdelvers:<name>`.
  `neoforge.enabledGameTestNamespaces` is set for every run config.

## 1. Unit and property tests (`src/test/java/org/erisia/stasis/`)
- JUnit 5 + jqwik 1.9.3. `build.gradle` `neoForge { unitTest { enable(); testedMod = ... } }` runs them with
  the game on the classpath and the mod loaded, so codecs and `BlockPos` work. The EA jar is on the test
  classpath because the mod requires `eln`.
- `src/test/resources/junit-platform.properties`: `jqwik.reporting.onlyfailures = true`. The jqwik failure
  database is `build/jqwik-database` (absolute path; the unit-test game runs in its own directory).
- `FieldTest.java`: containment over random stretched fields (`containsBlockIsAllEightCorners`,
  `containsBlockStraddlingTheCentre`, `bugA_westCornerOfACentreBlock`), `containsPointMatchesNorm`,
  `towardLandsOnTheScaledSurface`, `normSpanBoundsTheBlocksOfABox`, codec round trips, old-save defaults.
- `TickGateTest.java`: the `runs` count matches the rate; `dueTick` lands on the delay-th running tick;
  storm `tau` is monotone and continuous (also with overrides); `integral` is the integral of intensity; a
  storm stays in its block; the time-of-day wrap; the bed span.
- `NetCodecTest.java`: round trip of every `StasisNet` payload; `sentFieldsAgreeOnBlocks` (networking.md).
- `SpreadMapTest.java`: the spreading mode's map and clock (spreading-mode.md); `coherenceReport` and `buildTimes` only log
  (`coherenceReport` also writes the lab seed's ranks to `build/spread-lab-v2.ranks` for `tools/spread-render.py`).
- `SpreadTilesTest.java`: the client's rank tiles answer like the server's map (through the wire codec), uncovered
  cells run, and `SpreadMap.stilledSplit` (the shader's 32-bit arithmetic) equals the exact sum at every offset.
- `SuitsTest.java`: `drain` takes what `available` promised and respects its limits; `bugB_aCapacitorIsNotPower`.
- `LanceTest.java`: the lance's destinations and return chooser (L1); its costs and times, strength steps, the breach's
  state machine and the dormancy rule (L2; lance.md).
- `client/report/RedactorTest.java`, `PackagerTest.java` (no chat in `log.txt` unless allowed): see bug-reports.md.
- `client/DataSlotsTest.java`: the static deeps' inhale and the possessed eyes don't share data-texture slots, and
  `stasis.fsh` reads them where `StasisPost` writes them (client-rendering.md).
- `client/PostTexChainTest.java`: the generated `stasis_tex.json` is `stasis.json` with the `_tex` shaders, the `Data`
  input and no `StasisData` block (both parse with `PostChainConfig.CODEC`); the six generated `.fsh` carry their
  defines; a slot's texel round-trips through the shader's unpack (client-rendering.md, "Two data paths").
- `client/FieldBoundsTest.java`: each field's screen box (`FieldBounds`) holds every pixel whose ray, cast as
  `stasis.fsh` casts it (in float), meets the field (its fieldSpan ported) or has a scene point inside it (the time-runs
  loop): a pixel grid and probes just outside each edge, over random views (FOV 5-170, pitch to +-90) and fields, and
  the eye inside, the near plane crossed, stretched fields, columns looking up and down, extreme FOVs; its slots are
  free and the shader reads them.
  `client/ShieldMathTest.java`: `FACE_N` against `ICO`/`FACES`, hexCell by cosine against by acos, the round
  fieldSpan against the general one (client-rendering.md, "Field screen bounds").
- GPU profiler (gpu-profile.md): `client/profile/StatsTest` (nearest-rank percentiles, ms rounding),
  `GpuTimerTest` (the timestamp ring against a fake pool: late results, no rewrite of a pending slot, no read of an
  unwritten index, zero and negative timestamps), `ProfileRunTest` (phase order, waiting and settling, failures and
  skips, restore exactly once on done, cancel at any frame or a throwing restore), `ProfileJsonTest` (the file's
  shape, redaction, gzip, the chat summary, Stasis pass names), `client/ProfileMaskTest` (each mask zeroes only its
  slots or sets only its skip flag, and `stasis.fsh` tests them), `client/ProfileSceneTest` (the file's scene counts). The GPU side (timestamps, the mixins, the micro shaders) runs only in a client.

## 2. towergen (`towergen/src/test/java/org/erisia/stasis/towergen/`)
- `GoldenTest` (+ `Goldens`): stage-by-stage comparison with the Python goldens
  (`towergen/src/test/resources/p3a_goldens.json.gz`, `p3a_goldens_p3arule.json.gz`).
- `MeshTest`, `SolverTest`, `StayRuleTest`, `LastResortTest`, `LibraryBinTest`, `RoundTripPropertyTest`,
  `Hull3PropertyTest`. `SlowTest` is tagged `slow` and excluded from `test`. Details are in towergen.md.

## 3. GameTests (`src/main/java/org/erisia/stasis/gametest/StasisGameTests.java`)
- Registration: a static `CASES` map (name → `Spec(ticks, body, field, isolated)`), registered through a
  `TEST_FUNCTION` `DeferredRegister` and `RegisterGameTestsEvent` in `register(modBus)`.
  - 237 `CASES.put` calls, three of them in loops: 240 tests (with tower-core-2 and tower-lightning-2).
  - Each test gets the structure `stasisdelvers:floor_16x6x8` (`src/main/resources/data/stasisdelvers/structure/floor_16x6x8.nbt`,
    made by `script/gen_test_structures.py`) and `maxTicks = ticks + 40`.
  - `isolated` tests (towers, big fields) get their own environment `alone_<name>`, so they run in a batch
    of their own.
  - Every test has `PADDING` (8) empty blocks round its structure (`TestData` padding). The test server keeps every
    batch's structures in one grid, 5 blocks apart, so a neighbour's light and mobs reached in; with the padding they are 21
    blocks apart (past a light's 15). `run()` force-loads the padding's chunks and fills the padding under the
    structure with stone (the server clears all of it to air, which left the floor floating). Padding is on every
    side, so the floor sits 8 blocks higher than without it. Baughn (2026-10-28): test order must not matter.
  - What padding can't cover goes isolated: a player freezing dissolves fauna within 48 blocks, so the fauna tests
    with a player-free check (`fauna_failing_field_lets_in`, `fauna_press_on_the_shield`) run alone.
- Harness: `run()` lays the floor and, unless `field` is false, adds the default field (`R` = 4.2 at local
  3.5, 2.5, 4.5). Local x 0..6 is inside; x ≥ 9 is outside. `Checks` logs PASS/FAIL lines and runs cleanups.
  - Helpers: `survivalPlayer` (a real `ServerPlayer` on an EmbeddedChannel; `send` skips it), `wear`,
    `field`, `halfField`, `tower`, `eaSix`, `settledLight`.
- The `runGameTestServer` config (`build.gradle`):
  - `stasisdelvers.noSpawnArea=true`: no spawn area, and `Deeps.seed` is 0 unless a test sets
    `Deeps.testDeeps`
  - `--tests stasisdelvers:*`, because EA's own GameTests can't run in stopped time; `-PstasisTests=stasisdelvers:tower_core_*`
    runs a part of them (a glob over test ids)
- Test hooks in production code: `Spread.testInstall`/`testReset`/`testClock`/`testClockRestore`/`testServerState`/`testSecondsUntilStill`,
  `HardMode.testReset`/`testFlashed`, `HardRifts.testQueued`/`testReload`/`testChunks`, `PendingGates.testRoom`/`testReload`/`testForget`, `Gates.testForget`/`gateForTest`/`testRegister`, `Lance.testCooldown`/`testForget`/`testPad`/`testSpeed`/`testDormancy`, `LanceBlockEntity.testSupplyW`/`testSpeed`/`testStorm`/`testTick`, `HardMode.evictsOnLogin`, `Freezing.inGrace`, `EndBarrier.check`, `StasisConfig.spreadHoursForTests`, `FrontWarnings.check`/`describe`, `SpawnMove.testArm`, `Spread.Clock.testSpawnMove`, `TowerStructure.syncBuild`, `Pockets.TEST`/`TEST_STRATA`, `Storms.TEST`,
  `Deeps.testDeeps`, `DeepFeature.oreForTest`, `Crystals.FACE_SHARE`, `FieldData.testDeepSeed`, `NewChunkGrace.testsStarted`, and
  `TowerBlockEntity.test*`.
  - `StasisDelvers` registers the GameTests unconditionally, so they and these hooks ship in the
    production jar.
- Which test guards what: see the "Invariants" section of each subsystem page.

## Flaky or soft tests
Fixed 2026-10-28 (#116): `flames_dark_in_the_grey` (an isolated test, but next to the previous batch's torches: the
padding), `phantoms_belong_to_stopped_land` (it asserted where the phantom's AI flew; now that it flew at all),
`section_state_matches_stretched` (its field now centres on a chunk section, so one whole section lies inside wherever
the test lands), and the two fauna tests above (isolated).
Fixed 2026-11-21: `slow_field_slows_mobs` and `accel_furnace_and_items` (about 1 run in 4 since 11-20: "an unbound
enderman ticks at 1x: ticks 0"). A monster over 128 blocks from the nearest player despawns in its first tick, and the
players of other tests in the batch (or left over from earlier ones) are often that far: a test's own monsters must be
`setPersistenceRequired` (`h.spawn` does it). `survivalPlayer`'s players are now removed when their test passes or fails,
so they no longer pile up and pull e.g. `possessed_mob_stutters_and_lets_go`'s pig; a closing `remove(h, p)` is optional.
Fixed 2026-11-27 (#617): `field_clock_skews_and_goes` (a new field's clock starts at the grey's sunset; a test started
within ~40 ticks of a world sunset met the world's time mid-window and moved a 0.5x/1x mix, e.g. 29.5; the test now sets two
fields' clocks 6000 behind and ahead of the world's and expects exactly 80 and 20). `storm_crystals_at_the_shell` (about 16
open edge spots, a keep-half hash at fixed coordinates: 3 placed in ~1.5 % of runs where it needed 4; it now unions three
seeds, each spot kept 7/8 of the time, and still needs 4).
Fixed 2026-11-25: `eddies_stop_mobs` (about 1 run in 100 the random field seed left no eddy pocket in its search box;
it now tries seeds 1, 2, ... until the box has a pocket and running land).
`grip_weather_factor` (once paid x1 for one second: most likely its ridden pig strolled the rider out of the mist box;
the pig has no AI now, and a failure says where the rider was).
`spread_deep_stops_running_land` (a seed-777 lull drifted over the chosen deep, which holds it off by design: deeps
under a lull are skipped).
These have failed intermittently before. Each was hardened, so a single failure is worth a rerun before
debugging:
- `furnace_cart_pushes_frozen_cart` (9164234: client position sync)
- `ruined_cottage_templates` (23d07eb: far test chunk didn't tick)
- Fauna tests made robust 2026-10-20: the wall now acts in the host's / possessed statue's own tick (a test saw one a tick
  inside a field); `possessed_statue_climbs_out` measures closeness (bouncing in a pit isn't progress) and suits the
  owner (the test outlasts the login grace)
- `eddies_stop_mobs`, `flames_*`, `tower_collapses_when_empty` (a15602d)
- `rift_crystals_grow` (5907f24: cross-chunk keys)
- `eddies_in_a_weak_field` (fixed 2026-10-30: over its 60 % pocket share twice, 3568 and 3294 of 5457. The share aimed at
  is 40 %, but the box holds only ~85 noise cells, so where the test lands moves it: 10-74 % over 20000 random places,
  0.9 % at or over 60 %. The bound is 80 % now)
- `remains_*` (2026-10-20: ran beside `remains_not_with_keep_inventory`, whose world-wide keepInventory left them no drops;
  that test is isolated now)
- `spread_hard_mode_entry` (fixed 2026-10-30; failed 2026-10-20, twice on 2026-10-23 and once in five runs on 2026-10-30:
  "the flash removes a dragon still alive": removed false, 1 dragons. The test server ticks as fast as it can, so the
  fresh End chunk could still be loading at the flash; the dragon added to it was hidden from `getEntities` until the
  chunk's full promotion, after the flash. The test now waits, at most 10 s, for the chunk's entities to tick before it
  adds the dragon, and checks the dragon is in the level's lookups)
- `lance_multiblock_binds` (once, 2026-10-20: "a boom away from the rift: unbound"; like `lance_breach_hold_relax`, a
  lance test whose geometry meets the test's random world position; passed on rerun)
- `spread_rates` (fixed 2026-10-20: the spawn column is a bilinear blend of its cell, ranked only >= split - 1, and lower
  neighbours; near a cell edge it stilled before a third. The test now picks P below the column's own value. Live, the spawn
  area holds spawn whatever the map says)
- `time_resumes` (new_chunk_grace's chunk grace reached its sand when the grid put both in one chunk;
  new_chunk_grace is isolated now)
- `spread_hard_mode_gate_rooms` (2026-10-20: about 1 run in 3; waits up to 1200 ticks now, 1 in 20; was: 29 of 30 chunks shattered, the last "loaded, no entities ticking";
  passed on rerun; not looked into. Once on 2026-10-30, another way: "the rift's core is carved hollow: 52 of 56").
  Fixed 2026-11-25: the leftovers were pointed dripstone that `DeepFeature.speleothem` grew from just outside the
  hollow into it (7 of 30 local runs had 1-2 such blocks); a column now stops at the hollow's edge. A failure lists the
  blocks left in the hollow.
- Lance tests, fixed 2026-10-20 (they had flaked since the remains work; the bisect pointed at chance, not remains):
  `lance_breach_hold_relax` picked a probe whose shape could lie past the breached quarter (now 0.095..0.24, six
  directions; one failure in ~30 runs since, with diagnostics in the message); `lance_multiblock_binds`' west boom could
  land over a natural rift of the test world (now: not bound to *this* rift); `lance_spreading_rules` found a real bug:
  an End arrival pad could sit under another island's blocks placed later (Lance.spot now clears every planned island)
- `rate_random_ticks` (once 2026-10-23: "stopped: none: ticks 21"; passed on two reruns; maybe a fresh chunk's grace at
  the random test position) and `fauna_press_on_the_shield` (once 2026-10-23: "+1.0: 0.5", a Static walked off in 3 ticks).
- `rate_perf` only logs a timing.
- `rate_random_ticks` accepts a wide band.
- `flames_*` accept a random gutter.
- `tower_weather_raises_draw` has an escape for equal draws.
- `ruined_cottage_templates` falls back when no template is found.
- `eddies_stop_mobs` passes if the mob never ran.

## Gaps (no automated test)
- Block entities under Lithium (not in the test environment): checked in the lab (a furnace in stopped land stays
  frozen, one in a field smelts; 2026-10-23).
- Acceleration fields: extra random ticks (the `randomTick` wraps) have no in-world test (random); `accel_in_running_land`
  skips when every level stops (the test config). `accel_*` cover the rule, scheduled delays, furnaces, item ages and the budget.
- The serverbound handlers (`ConsoleSet`/`ConsoleFeed`/`ConsoleQuery`/`DigStilled` paths, `ReportResponder`).
- Most `StasisCommands` (only `field add` and `field rate`, through `rate_command`).
- `Tickets` across a restart, `TowerSignalNode`, `FieldSleep`, `MapDeskBlock`, `RiftBarometerBlock`,
  `RiftCompassItem`.
- Client rendering and the cosmetic mixins (checked by eye), the End wall's particles (`EndBarrierFx`), the End
  event's fog (`EndEventFog`), and the client's half of `EndBarrierMixin` (the feel at the wall: the server's `move` is
  tested).
- `EnderDragonFightMixin` (no exit portal, gateway or egg after a real dragon kill; no respawn): needs a dragon fight
  with its own dragon, so it is checked in the lab.
- There is no CI. Run `build` and `runGameTestServer` before pushing.
