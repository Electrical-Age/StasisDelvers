# Towers (mod side)

Paths are relative to `src/main/java/org/erisia/stasis/`. For the generator behind the tower mesh, see towergen.md.

## Classes
- `TowerBlock.java`: the core, 1x1x2 (`HEIGHT` = 2).
  - Blockstate `CELL`: `MASTER` 0 (bottom), `TOP` 1, `LOOSE` 2; and `GLOW` (below).
  - Placing the second block calls `form`. Breaking either block calls `unform`, which turns the rest loose
    and removes the field.
  - Every cell has a `TowerBlockEntity`; the energy capability resolves to the master's.
  - `getTicker` exists only on the server master.
  - Rungs (#180, Baughn 2026-11-01: "a modelled cube with handholds and a lot of fiddly bits"): `TowerBlock.handhold(entity)`
    finds a formed core cell beside the entity's feet cell whose face is within `REACH` (0.05) of the entity's box;
    `LivingEntityMixin` makes that count as `onClimbable` for players. So walking into any side of a formed core climbs
    it (onto the top, where the mast's first pole stands), sneaking holds still, letting go slides down at a ladder's
    pace, and the solid body stops you walking through. The collision shape is still the full cube. `REACH` is under
    the 1/16 the server's floating check looks around a player, so holding still on the rungs is never "flying".
    A loose core block has no hold. Test: `tower_core_handholds`.
  - Blockstate `GLOW` (#180): what the slit behind the rungs shows. `DARK` 0 (the tower is off; loose blocks), `LIVE` 1
    (running), `STRAINED` 2 (amber: `failing` over 0.5, down to 0.35 once amber; retreating; collapsing). The strain rises with the drain and as the store falls (0.25 + 0.75·(1 - share) at a full drain, smoothed over
    2 s), so a tower cut off from power at a full store stays cyan and turns amber only once its store is down to about
    two thirds: amber means the store is running low, not "no supply" (AdventurAgent's client look 2026-11-22, as designed). The master sets
    both cells once a second (`TowerBlockEntity.showState`, `UPDATE_CLIENTS` only). A core saved before it loads dark
    and is put right on the master's next tick. Test: `tower_core_slit_shows_state`.
  - Model: `script/gen_tower_core.py` writes the models (`stasis_tower` loose; `stasis_tower_lower` and `_upper`, each
    also `_dark` and `_amber`, picked by `cell` and `glow` in the blockstate), the side pictures and material textures;
    `--preview DIR` renders PNGs of the variants without a client. The block is `noOcclusion` (the body is 2 px in
    from the cube's faces behind the rungs); `getLightDampening` returns 15, so light still stops at it as before.
- `TowerBlockEntity.java` (≈1150 lines): the tower. It holds:
  - the power store, field lifecycle and state machine
  - safety and retreat, the console, feeding, EA signals, bolts, the remnant
  - test hooks: `testCharge`, `testWeather`, `testStorm`, `testSafety`, `testBolt`, `testDrawFactor`
- `TowerStructure.java`: survey poles to layout to generated tower (server side). Status
  `NONE / WAITING / BUILDING / OK / INVALID / REFUSED / FAILED`.
- `TowerPoleBlock.java` + `PoleItem.java`: scaffolding-like survey poles. Blockstate `PART`:
  - `SURVEY`: a plain pole
  - `LADDER`: the mast up to the ladder top (the drawn pole's socket, `TowerStructure.ladderTop`); outline = the box
    ladder model. It is a ladder, not scaffolding (#477): sneaking holds your height, without input you slide down (no deck between
    its poles; the top pole keeps one), and a player wholly inside it is kept in by a cage (`TowerPoleBlock.cage`: thin
    walls for that player only) until the mast's top deck (feet above its top pole), a floor beside the ladder (solid
    top, pole or core beside and below the feet) or the foot on the core's top. The hidden mast poles above the ladder
    top (whose decks you jump up) are caged too, and the walls stand in every mast cell the player's box reaches:
    with walls in the ladder poles only, W or a strafe at the ladder top walked you off its deck and down the outside
    of the mast (AdventurAgent, 2026-11-22). Walking into the cage climbs. GameTests `mast_ladder_holds_and_keeps_in`,
    `mast_ladder_top_keeps_in`
  - `HIDDEN`: the generated tower is drawn in its place; its outline is what the mesh draws in its cell
    (`TowerPoleBlock.DRAWN`, filled on the client by `TowerRenderer` from `towergen/CellCover`, 1/8-block sub-cells;
    empty where nothing is drawn; the plain pole shape on the server or before the mesh lands)
- `Tickets.java`: forced chunks for the field's reach (NeoForge `TicketController` `stasisdelvers:tower`).
- `TowerSignalNode.java`: EA signal in/out (see ea-integration.md).
- `TowerCellBlockEntity.java`: a deprecated stub, kept only so old saves load.
- `TowerClientHooks.java`: hands block-entity updates and removals to `client/TowerRenderer.java`.
- Client: `client/ConsoleScreen.java` (polls `ConsoleQuery` every 10 ticks; OVERRIDE needs confirming within
  8 s), `client/BoltRenderer.java`, `client/Remnants.java` (frozen collapse remnants), `client/TowerRenderer.java`.

## State machine (`TowerBlockEntity.serverTick`, master only, runs even in stopped land)
- `OFF` → `RUNNING`: once `storedJ() >= 0.5 * storeMaxJ()`, `start` runs:
  - `FieldData.add` at `towerFieldRate` (default 0.6), then the stretch and `formedAt`
  - `Tickets.update`
  - the lock-on bolt and sound 60 ticks later
- `RUNNING` → `OFF`: the field was removed by a command (`FieldData.get(id)` is empty), so `stop` runs.
- `RUNNING` → `COLLAPSING`: the store reaches 0. A random `freezeAt` (0.5 - dropout), speed (10-25 s),
  side (the storm's side, else random) and a 24-bit `collapseSeed` are chosen. The field gets
  `withSeed(collapseSeed)`.
- `COLLAPSING` → `OFF`: progress reaches `freezeAt` (at most 25 s). `freeze` leaves a `Remnant` (radius,
  seed, collapse, dropout, side, 3 bolts, stretch), drawn frozen by the client, then calls `stop`.
- Unform or `setRemoved` → `stop`, except on a chunk unload (`removedByUnload` via `onChunkUnloaded`).
- Once a second (`% 20 == 10`) the radius steps toward `goalRadius()`: down by at least `STEP` = 2, up by
  1 or 1/8 of the gap.
- Safety (`safety`, once a second):
  - A retreat starts when `failing > 0.5`. The retreat radius is `carryRadius()` (the largest radius whose
    draw times weather is at most 0.9·input), or `minRadius()` as a last ditch when the store is under 15%.
  - The retreat ends when the store is at least 80% full.
  - `override` (the console's OVERRIDE) turns the safety off.
- Lightning while running (each tick, random; all are visual `Bolt`s):
  - Starvation (`starveBoltChance(drain, share)`): 0.002·drain² by the averaged drain (0..1; none at 0.1 or under), scaled
    by how far the store is down: none above 98%, the full chance from 90% (Baughn 2026-11-15: no lightning at ~99.9%; a
    full store fed in packets reads as a drain between them). About every 25 s at a full drain. These cut the sound (`hush`).
  - Weather: 0.003·weather (a deep crossing the field), hushed.
  - Overcharge (`overBoltChance(over)`, over = radius/design - 1): 0.025·over/0.25, none within 1%; about every 2 s at
    +25%, 8 s at +6%. Outward from the mast top (`boltOut`), and not hushed (Baughn 2026-11-15: only a failing shield
    cuts the sound). A collapse's outward last bolt is hushed.

## Formulas
- `radiusFor(segments)` = 16·√(segments + 1) (Baughn 2026-10-30; 16, 23, 32, 39, 48, 64 at 0, 1, 3, 5, 8, 15 poles; it was 8·(segments + 2)). `designRadius` uses it.
  - `minRadius` = min(design, max(6, segments + 4)).
  - `maxRadius` = 1.25·design (`MAX_EXPAND`).
- `drawFor(r)` = `towerDrawK`·r^1.5 W.
  `drawAt(r)` = drawFor(r·`volumeScale()`)·`drawPenalty(r)`, where the penalty is (r/design)^6 above design.
- `storeJ()` = `towerStoreBatteries` (2, the recipe's) × one EA Cost Oriented Battery's energy (60 kJ by default, read
  from EA's descriptor), whatever the size (Baughn 2026-10-25: it had too much store, and resizing clipped energy). FE = J·`FE_PER_J` (4/3).
- `weatherFactor()` = 1 + w + 2·staticWeather + faunaPressure (up to +2; see fauna.md).
- `drawW(r)` = `drawAt(r)`·`weatherFactor()` (·`testDrawFactor`, 1 outside tests) is what the store is charged and what
  every readout shows (the console's `draw_W`, the status line, the structure line's "draw" at the target radius, put before the booms' text so the console's three lines keep it). The
  store takes whole FE per tick and carries the rest (`feOwed`, memory only), so it pays the draw exactly. Before
  (review of 2026-11-09) the status line showed `drawFor` without the over-extension penalty or acceleration, and the
  store rounded each tick up, up to 15 W more than any readout said.
  - In a storm, w = stormMist + 2·stormRift; otherwise w = 0.5·drifting deep overlap.
  - Overlaps are sampled at 27 points at 0.7 r (`Deeps.overlap`, `staticOverlap`, `Storms.overlap`).
- `stretchFor(layout)`: each side reaches 1 + `towerBoomStretch`·(longest boom / (H - y)). Draw follows the
  volume (`volumeScale`).
- Feeding (`toggleFeed`/`feed`): 2 kW from the player's suit and batteries (`Suits.drain`). Feeding a running
  tower leaves 25% in each piece (`FEED_RESERVE`).
- Config: `towerDrawK`, `towerStoreBatteries`, `towerMaxSegments`, `towerBoomStretch`, `towerFieldRate` (`StasisConfig`).

## Temporal accelerator (`TemporalAcceleratorBlock`; λ-Nero, notes/timestop/ACCEL-DESIGN.md)
- A block against either core cell (any side), set by its lever (`AcceleratorLevers`: a right-click raises `STEP` 0..18,
  round from the top; a sneak-right-click lowers it, with anything in hand; `AcceleratorLeverRenderer` draws the
  lever on the face last clicked, swinging with the setting) or by the console's rate slider (`ConsoleRate`,
  `TowerBlockEntity.setAccelStep`: sets every accelerator against the core; greyed out with a tooltip without one):
  rate = 1 + step / 2 (1x..10x; 1x lifts the field's slowness, Baughn 2026-10-30). `want(level, master)`: the
  highest setting against the core, or `towerFieldRate` without one; `step(level, master)`: -1 without one.
- `TowerBlockEntity.accelerate` (once a second while running, after `safety`): the field runs at `accelRate` (saved;
  `towerFieldRate` without an accelerator). `drawAt(r)` includes `(accelRate / towerFieldRate)²` above the tower's own
  rate (Baughn: priced by the speed-up, 0.6 to 1.5 is 2.5²).
- Short of power (`failing > 0.5`), `safety` sets `accelRetreat` and returns before any radius retreat: the rate falls
  to `carryRate` (the highest half step whose draw the input carries at 90%, at least `towerFieldRate`), at least half
  a step a second while the shield fails, and comes back once the store is 80% full. Override turns this off with the
  rest of the safety.
- Console readout values 20-22: accelerator step (-1: none), the rate it asks for, the rate running.
- Tests: `tower_temporal_accelerator`, `tower_accelerator_1x_and_console`.

## Spawns and the wild resonator (`TowerSpawns`, `WildResonatorBlock`, `FieldDaylight`; Baughn 2026-11-08)
- A running tower's field blocks natural, patrol, event, reinforcement and jockey spawns (`StasisEvents.spawnCheck`,
  `finalizeSpawn`); spawners, eggs, breeding, commands and worldgen still work. Each tower reports its field every tick
  (memory only).
- A wild resonator against the core (either cell, any side, like the accelerator) makes the field spawn again by
  vanilla's rules, by the field's own clock: `LevelMixin` overrides `getMaxLocalRawBrightness(pos)` so monster spawn
  darkness and undead burning use `FieldDaylight.skyDarken` (the field clock's sky darkening plus what the weather adds;
  #300, λ-Nero: day/night as the field shows it). Villager and bee schedules stay on world time.
- Tests: `tower_field_blocks_spawns`, `wild_resonator_spawns_by_field_clock`, `wild_resonator_lower_cell`.

## Chunk tickets (`Tickets.java`)
- `update(level, tower)` forces the rectangle of chunks covering max(radius, target)·stretch per side, while the
  state is not OFF. It releases chunks no longer needed.
- NeoForge saves forced chunks. The controller's validation callback (`loaded`) reads them back into `FORCED`
  at level load, so a tower that shrinks or stops after a restart releases what it forced before.
  Towers force with natural spawning on (the last `forceChunk` flag) and release the same kind. `loaded` adopts
  only that kind and drops any plain ticket under the controller, which `update` could never release.
- `Tickets.clear()` runs on `ServerStoppedEvent`, because singleplayer worlds share the JVM.

## Persistent state
- `TowerBlockEntity.saveAdditional`:
  - state, field, segments, collapse, energy, failing
  - locked, ruined, coreDrop
  - amber, dropout, side, collapseProgress, freezeAt, collapseSpeed
  - target, override, radius, stretchE/S/W/N
  - retreating, retreatRadius, accelRate, accelRetreat, facing
  - remnant* + bolts
- `TowerStructure` NBT: `layout` (JSON), `tstatus`, `tmsg`, `ladder`, `seed`, `partsV`, `parted`. `BUILDING` loads as
  `WAITING`.
- Flags set by templates, `/data` or ruin placement: `locked` (the spawn tower), `ruined` (not read or drawn
  until it first runs), `coreDrop` (0 for ruins: they drop scrap).

## Client / server split
- The update tag is the full NBT, layout JSON included. The client rebuilds the mesh from layout + seed; the
  server keeps no `TowerGen.Result`, only status and `ladderTop`.
- The console reads 27 values (`CONSOLE_NAMES`, the same length as `consoleState`'s list) through `ConsoleState`. `StasisNet.consoleTower` gates access:
  within 8 blocks, the master, inside the world border.

## Invariants and tests
- A tower and its field go away together: `core_breaks_into_loose_blocks`, `tower_runs_a_field`.
- The game never builds a refused or invalid layout: `tower_invalid_keeps_survey_poles`, `boom_from_core_top`.
  `TowerStructure.boomRefusal` mirrors `Layout.violations` on blocks.
- Collapse when empty: `tower_collapses_when_empty`. Booms stretch the field: `tower_booms_stretch_field`.
- Range, console, lock and feed: `tower_range`, `tower_console_access`, `tower_lock_and_feed`,
  `tower_shield_shows_drain`, `tower_weather_raises_draw`.
- The readouts show what the store is charged (`drawW`), and every console value has a name: `tower_readouts_are_its_charge`.
- Other tests: `poles_extend_like_scaffolding`, `tower_reads_poles`, `tower_builds_and_parts_poles`,
  `core_forms_from_2_blocks`, `ruined_core_scrap`.

## Gotchas
- `collapseSeed` is not saved. A restart mid-collapse gives a remnant seeded 0.
- `TowerStructure.build` is `static synchronized`: `TowerGen` has a mutable `seed`, and one generator is
  shared on the "stasis-towergen" thread.
- A build result is applied only if the layout is unchanged since it started. Debounce: 40 quiet ticks
  (`DEBOUNCE`).
- GameTests set `TowerStructure.syncBuild` to build on the server thread.
