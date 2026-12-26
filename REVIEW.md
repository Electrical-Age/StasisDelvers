# REVIEW.md: what a pre-push review checks in Stasis Delvers

Read by the reviewer before a change is enqueued (merge queue). The first question: does the change add a second way
to do something that already exists? Use the canonical pieces below; extend one, or say in the commit why not.
Kept current by the weekly consolidation (first: 2026-11-21).

## Canonical helpers

| Need | Use | Not |
|---|---|---|
| "How fast does time run here?" | `Stasis.rateAt` (with eddies: things that live in the moment, mobs, players), `rateAtSteady` (EA nodes, towers), `rateAtLand` (caches nobody refreshes: meshing, light, maps, off-thread); `isRunning` / `isRunningSteady` / `isRunningLand` for the yes/no (each with BlockPos and x, y, z forms). docs/time-stop.md says which caller wants which | an inline `rateAt(...) > 0` / `>= 1` comparison, or a local wrapper like `landRuns()` that re-spells one of these |
| Hashing / value noise | `Noise.hashInt`, or `Noise.hash32` for a float in [0, 1) (free of the XOR form's mirror symmetry; public, so client look-only jitter uses it too) | an XOR hash `x * A ^ z * B` (odd (x, z) and (-x, -z) collide: mirrored through the origin), or a renderer's private hash helper |
| Is this stack a suit piece? | `Suits.isSuitPiece` (a `TimeSuit` that is an EA item battery; `Suits.empty` for the charge rule) | spelling `instanceof TimeSuit && instanceof IItemEnergyBattery` again |
| "Is time gated in this level at all?" (guard before per-block tick, freeze or stilling code) | `Stasis.gated` (stops, or a chronal damper's room); `Stasis.stops` only for level-wide stopped-world features (deeps, storms, phantoms, spread) | `!stops(level)` as the guard of code that then asks the per-block rule: it skips dampers in running levels |
| "Is this deep weather?" (mist, a deep, a rift or its outer zone, a storm) | `Freezing.hazard(...).deep()`, or `Freezing.inDeepWeather` where only the yes/no matters (it takes the land as stopped: check that first) | the zone, pocket, storm and deep tests spelled out again |
| FE per J (EA's ratio, 4/3) | `TowerBlockEntity.FE_PER_J` | a block entity's own `4.0 / 3.0` literal |
| A block entity's FE store | extend `BlockEntityStore` (insert-only, marks the block entity changed) | another `SimpleEnergyHandler` inner class |
| Energy and power text on consoles | EA's `mods.eln.api.Meters` (`watts`, `joules`) | hand-formatted kW/kJ strings |
| Is this chunk loaded (before reading a block or height)? | `Stasis.loaded` (never loads or waits); `Crystals.sidesLoaded` before a `setBlock` that updates its neighbours | `hasChunk`, `hasChunkAt` or `isLoaded` on the server thread: true as soon as a chunk is wanted, and the read then waits for its generation (on purpose: HardRifts, to tell unloaded from still on its way; the room machines, whose rooms must not switch off because a wall's chunk is late) |
| Clamp | `Math.clamp` (throws if min > max or a bound is NaN; a NaN value stays NaN), or `Mth.clamp` (never throws: needed where the bounds can cross). towergen has no Minecraft: `Math.clamp` | a private `clamp`, or `Math.max(lo, Math.min(hi, v))` in new code |
| Chunk column keys | `ChunkPos.pack` / `getX` / `getZ` for a set or map of chunks. `SpreadTiles.key` is the near-copy (x in the high half, where `ChunkPos` has z: don't mix the two; `StasisPost.surface` packs its columns inline the same way). `Strata.key` (3D cells) and `EndRift.key` (part and chunk) pack other things and are not copies | another hand-packed (x, z) long |
| Lerp | `Mth.lerp` | a private `lerp` |

## Invariants

- **Pick the rate variant on purpose.** Eddies change from tick to tick: anything cached, meshed or used off the main
  thread uses `rateAtLand`. A new caller says in a comment why it uses its variant.
- **The tower is solved on both the server and the client**, by the same code (docs/towers.md). Keep it one solver.
  Don't fork a client-side approximation.
- **towergen is compiled into the mod.** Generation logic lives there once. towerview and towerweb use it, they
  don't copy it.
- **Time-stop rules are tested once.** `FieldTest` / `TickGateTest` own the rate rules. GameTests check behaviour in
  the world, not the arithmetic again.

## Findings that keep coming back

- "Does time run here?" re-done inline (consolidation 2026-11-21: about 10 sites). They now call the isRunning helpers.
  The audit found every Stasis site's variant right. Watershed's lake and stream checks now use the land rule
  (/var/lib/mclab/agent/consolidation/2026-11-21/rate-audit.md).
- Suit-drain arithmetic rebuilt inline in GameTests: compute it with the production method.
