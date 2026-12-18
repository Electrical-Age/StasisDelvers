# Client rendering: post chain, data slots, frozen visuals, tower meshes

Java paths are relative to `src/main/java/org/erisia/stasis/client/`. Asset paths are relative to
`src/main/resources/assets/stasisdelvers/`. Everything here is client-only; common code reaches it only
through hooks set in `StasisClient`.

## Classes
- `StasisClient.java` (`@Mod(dist = CLIENT)`): registers everything below and sets the common-code hooks.
- `StasisPost.java`: the main post effect `stasisdelvers:stasis`.
  - `tick` adds or removes the effect from the player's active post effects (`Stasis.stops(level)`, or `returnsOnly`:
    a running level with a lance's return rifts, spreading mode's Nether and End before they still; AdventurAgent).
    There slot 22 is on, the spawn rectangle (slots 25-28) covers the world so all the land runs, and only the return
    rifts go into the static-deep slots.
  - `frame` (`FrameGraphSetupEvent`) fills the data slots every frame, and `upload` writes them into each pass's
    `StasisData` uniform block (see "Data slot layout").
- `StrataMask.java`: a 64³-cell strata mask (4-block cells, 256 blocks) built on a background thread when the
  camera enters another 32-block cell. It is a 512x512 texture (`stasisdelvers:stratamask`) with its corner in
  data slots 184-187.
- EA's lamp beams are EA's own post chain now (`mods.eln.client.LampBeam`, `eln:lamp_beam`; Baughn 2026-11-06,
  moved from here). EA inserts it at index 0, *before* stasis, so the Grey stays grey in the beam.
  - Off when an Iris shaderpack is active.
- `BoltRenderer.java`: tower lightning. The server sends from, to and seed (`StasisNet.Bolt`); every client
  builds the same branched bolt, and the post shader draws it (slots 256-259 + 260 + 5i, at most 150 points).
- `Remnants.java`: frozen collapse remnants (`TowerBlockEntity.Remnant`), drawn as frozen shields with bolts.
- `TowerRenderer.java`: generated tower meshes (see towergen.md).
  - Pipeline `stasisdelvers:pipeline/tower`, shaders `shaders/core/tower.vsh` and `shaders/core/tower.fsh`.
  - Uploaded in `PrepareRenderBuffersEvent`, drawn in `RenderLevelStageEvent.AfterOpaqueBlocks`.
  - LOD beyond 48 blocks.
- `FrozenSprites.java` (+ common `FrozenTextures.java`): a sprite source (`assets/minecraft/atlases/blocks.json`)
  adds the first frame of every animated block texture as `stasisdelvers:frozen/<ns>/<path>`.
  - Chunk meshing swaps in those sprites in stopped land (`SectionCompilerMixin`, `FluidRendererMixin`).
  - `fieldsChanged` re-meshes the sections whose state changed. In spreading mode `spreadMoved` re-meshes (and relights
    flames in) only the loaded chunks whose [`chunkMin1024`, `chunkMax1024`] the new P crossed, or that a newly
    arrived rank tile covers and aren't wholly running; at most once a second (`FLUSH_TICKS`).
  - Meshing and flame light read `Stasis.rateAtLand` (no eddies, no drifting deeps): nothing re-meshes or relights as
    weather drifts by, and it never reads a heightmap off the main thread. Meshing also leaves out fields bound to an
    entity (quern vehicles: `FrozenSprites.stoppedBlock`), which move every tick; flames still follow them.
- `WaterLines.java`: streaks on frozen pre-crash water pointing at the nearest rift core (meshing only).
- `FrozenEntities.java`: holds entities still on the client in stopped land (players excepted).
- `AntiSound.java`: lightning silences other sounds, and failing fields low-pass them (via the AT on
  `SoundManager.soundEngine`, `Channel.source`, `SoundEngine.instanceToChannel`). `SoundEngineMixin` adds pitch sag.
- `RiftHum.java`, `LocalClock.java` (+ `LocalClockMark.java`, `ClientClock*Mixin`: the sky shows local time),
  `SuitGauge.java`, `SuitArm.java`, `StatueRenderer.java`, `ConsoleScreen.java`.
- `WornCurios.java` (Curios loaded only): `ICurioRenderer`s draw the worn accessories on players (Baughn, todo
  #166): the rift pendants as their sprite on the chest (cord ends at the neck), the chronal anchor as a small charm on
  the wearer's left breast. Both 3.3 px off the body, over a chestplate. Curios' per-slot render toggle hides them.
- `compat/xaero/` (`StoppedLand`, `MinimapHighlighter`, `WorldMapHighlighter`): the stopped-land overlay on
  Xaero's maps (mixins in `mixin/xaero/`). It reads `rateAtLand`; the world map's region hash changes with the
  fields, with P every 1/2000 of the map, and with the rank tiles.

## Post chain (`post_effect/stasis.json`), in order
1. `stasisdelvers:post/stasis_mist` → target `mist` (800x450): deep mist, low resolution.
2. `stasisdelvers:post/stasis_strata` → target `strata` (800x450): the strata pass, reading `stratamask`.
3. `stasisdelvers:post/stasis` → `swap`: bilateral upsample of mist and strata, desaturation of stopped land,
   freeze warning, shield hexes, eye, storm glow, bolts.
4. `minecraft:post/blit` → `minecraft:main`.
- `compat/bluemap/` (server side, not a client renderer; listed here beside Xaero's): BlueMap's web map gets a
  toggleable "Stasis" marker set per stopped dimension (λ-Nero, Baughn OK 2026-11-04). Stopped land is Xaero's rule
  (`rateAtLand` at each chunk centre, sea level) sampled over the world border off the main thread every 120 s, traced
  into polygons with holes (`GridOutline`), and swapped in only when the grid changed; fields are ellipses (with their
  stretch) every 15 s, coloured running / failing / collapsing. Current state only (Nero: no spread predictions).
  Hex shells (Baughn 2026-11-04): `assets/stasisdelvers/bluemap/stasis-shells.js` is written into BlueMap's web root
  (name hashed by content, the web root is cached) and registered with `WebApp.registerScript`. In the browser it draws
  each field marker's spheroid (data in a hidden `data-shell` span of the marker's detail) with `hexCell` / `hexColumn` /
  `shieldAt` ported from `stasis.fsh` (keep them in step). BlueMap uses a logarithmic depth buffer, so the shaders need
  three's `logdepthbuf` chunks (and `<common>` in the vertex shader), else the shells hide behind the terrain.
  Stopped land on the terrain (λ-Nero: the flat polygons floated at sea level in chunk steps): the server also writes
  a mask PNG (one pixel per 8 blocks, `stasisdelvers-land.png` in each map's assets; an invisible HtmlMarker
  `mask-land` gives its URL with the grid hash, corner and size). The script patches BlueMap's terrain shaders (the
  hires materials, and the lowres tile loaders plus their loaded tiles, which each make their own material): the
  terrain is desaturated where the smoothed mask is set, with a pale border band, except inside a field's ellipsoid
  (3D). The flat polygons are hidden while that works. The map's scene is shifted by multiples of 10000 blocks for
  precision, so the script passes the shift as a uniform.
- Inputs: `minecraft:main` colour and depth, the `StasisData` uniform block (the data slots; the `Data` texture in
  `stasis_tex.json`, see "Two data paths"), `stasisdelvers:mistnoise` (`textures/effect/mistnoise.png`), and for the full
  pass only `stasisdelvers:spreadranks` (64x64, `SpreadSampler`, see "Spreading mode" below).
- `stasis_mist.fsh` and `stasis_strata.fsh` **don't exist in the source tree**: `processResources` in
  `build.gradle` generates them from `shaders/post/stasis.fsh` by adding `#define MIST_PASS` or `STRATA_PASS`
  after `#version`. One file, three passes (`FULL_PASS` otherwise).

## Two data paths (`StasisPost.DataPath`)
The slots reach the shader one of two ways, each its own post chain with the same passes:
- `UBO` (`StasisPost.EFFECT`, `post_effect/stasis.json`, the default): the `StasisData` uniform block (below).
- `TEXTURE` (`StasisPost.EFFECT_TEX`, `post_effect/stasis_tex.json`): the 1024x5 RGBA8 texture of packed floats the
  effect used before f14e823 (`StasisPost.dataTexture`, registered as `textures/effect/fielddata.png` in `init()`;
  slot i at `(i % 1024, i / 1024)`, its texel the float's raw bits with r the low byte). The shader is `stasis.fsh`
  with `#define DATA_TEXTURE`, which swaps the block for `DataSampler` and the old `data(i)`; nothing else differs.
- Neither `stasis_tex.json` nor `stasis_tex*.fsh` is in the source tree. `build.gradle` makes the three shaders as it
  makes the mist and strata ones, and `generatePostTexChain` makes the chain from `stasis.json` (the Stasis passes'
  shaders swapped for the `_tex` ones, the `StasisData` uniforms dropped, a `Data` input added), so the two can't
  diverge. Edit `stasis.json` only; `PostTexChainTest` checks the result.
- Why both: Isaarlk's old GPU got slower with the block (2026-12-14). Fast GPUs keep the block (5x on the bench); the
  texture is the fallback and the GPU profiler's A/B.
- `StasisPost.dataPath()` is the profiler's `overridePath(...)` if set, else the client config `view.postDataPath`
  (`"ubo"` or `"texture"` in `stasisdelvers-client.toml`). `tick()` requests that chain and removes the other;
  `frame()` writes the slots for whichever chain is active (the block or the texture), so a switch is seamless. Code
  asking "is the Stasis effect on" uses `StasisPost.isEffect(chainId)` / `effectOn()`, never `EFFECT` alone.
- A chain that fails to compile when vanilla loads it (`ShaderManager.getPostChain`) triggers resource-pack recovery,
  which can drop the player's resource packs. So the texture chain is never requested untested: `ChainProbe` builds
  each pass's pipeline from the chain's JSON as `PostChain.createPass` does and compiles it with
  `RenderSystem.getCompiledPipelineNullable` (a failure only logs), keeping the verdict until the next resource
  reload. `tick()` probes it before the config's `texture` is first requested; if it doesn't compile, `dataPath()` is
  `UBO` (and a log line says so). The profiler probes the other path before its `live_<path>` phase; failing, that
  phase gets the error and the run goes on.

## Data slot layout
- 5120 float slots in the uniform block `StasisData { vec4 D[1280]; }` (20 KB; slot i is `D[i / 4][i % 4]`), written
  once a frame by `StasisPost.upload`. `post_effect/stasis.json` declares the group on each Stasis pass with one
  placeholder vec4, so the pipeline binds it; `PostPass` makes a 16-byte buffer from that, which `upload` swaps for a
  full-size writable one (access transformer on `PostChain.passes`, `PostPass.customUniforms`; the pass closes it with
  the chain). Until StasisDelvers#1 (rbb30, 2026-12-13) the slots were a 1024x5 texture of packed floats: the
  per-pixel `texelFetch` and unpack were most of the full pass's GPU cost (5x on the bench, `tools/postbench` in
  LabAssistant's tools).
- **The authoritative layout is the comment at the top of `shaders/post/stasis.fsh`.** In brief:
  - 0-31: camera (inverse projection·view, floor and fract of the camera), stops-here, freeze warning, field
    count, spawn area, clocks, drifting-deep count
  - 168-219: static deeps' ground range, mist clocks, strata mask, pocket clocks, eyes (`ns` ≤ 4), render distance
  - 196-199: spreading mode: on (1 while `Spread.active`), P, the rank window's first cell x, z
  - 220 + 5i: static deep i; 240 + i: its strength (a lance's breach: 0.25..1, `StaticDeeps.strength`; the shape, mist
    envelope, eye width and strain follow)
  - 244-250: the nearest lance beam (`LanceBlockEntity`): boom tip, eye (each - floor(camera)), on
  - 256-259 + 260 + 5i: bolts
  - 1024 + 12i: drifting deep i (`DEEP_BASE`, `DEEP_STRIDE`, `MAX_DEEPS` = 24)
  - 1312-1319: storm; 1320 + 16j + i: a 16x16 ground grid
  - 1580-1596: eye NDCs, strain; 1812 + i: static deep i's inhale before a puff (it was 1597 + i, and the fourth
    rift's shared slot 1600 with the possessed eyes: `StasisPost.INHALE`/`POSSESSED`, checked by `DataSlotsTest`)
  - 1600: possessed eye count (≤ 16); 1601 + 3i: eye i - floor(camera) (`PossessedLook.eyes`, up to 8 hosts within 48
    blocks; drawn purple after the desaturation, so they stay purple in the grey: Baughn)
  - 2048 + 64i: drifting-deep ground grids (`GROUND_BASE`); 3584 + 64i: static-deep ground grids
    (`STATIC_GROUND_BASE`)
  - 4096 + 19i (the 5th row): field i (`FIELD_BASE`, `FIELD_STRIDE`, `MAX_FIELDS` = 32): +0..9 centre, radius,
    collapse, failing, column, seed, age, remnant time; +10..13 the shield (amber, dropout, side, remnant eddy clock);
    +14..17 the stretch (e, s, w, n); +18 an acceleration field's rate (0 otherwise: its shield shimmers that much faster
    and turns gold). Slots 32-129: riftstone rooms (`ROOM_BASE`: count, then 6 a room, up to 16): an accelerator's box with its walls (in
    colour), a stopped chronal damper's box with its walls and max x half a block short (the marker: grey whatever
    runs round it; through riftstone glass the glass is the surface seen). In a level that doesn't stop, a damper turns the chain on (`returnsOnly`).
    Slots 132-161 and 1722-1807 (the old 13-field blocks, after Distant Horizons' 1700-1721) are free.
  - 130, 131: the GPU profiler's skip flags (`StasisPost.SKIP_SHIELDS`, `SKIP_RIFT_VOL`; 0 draws): the shield loop, the
    static deeps' volume march (docs/gpu-profile.md).
  - 4960 + 4i (`FieldBounds.BASE`, up to 5087, after the bolt groups' 4800-4959): field i's box on screen (below).
- Fields get slots nearest the camera first (`StasisPost.gap`: blocks to the shell), live before frozen remnants;
  fields whose centre chunk the client hasn't loaded are left out (Baughn: their shields drew through terrain that
  wasn't there). Rift querns made 13 too few (2026-10-21).
- Field screen bounds (`FieldBounds`, GPU plan step 0, Baughn's yes 1583614306237284444; Neon's review): each frame,
  after the field slots are written, `frame` works out each field's NDC box from those slots (eased radius and stretch,
  remnants, lulls) and the same matrix and eye as the shader's rays. Both field loops in `stasis.fsh` (time runs, and
  the shields with their eddy mist) skip a pixel outside its field's box (`offField`) before the field's other reads;
  `insideOther`, `inRunningField` and the mist and strata passes don't use it (they test points, not pixels).
  - Round and stretched fields, and remnants: the cone of view directions meeting the bounding sphere (radius x the
    largest stretch), cut by four planes through the eye against the screen; where all eight corners of the stretched
    box are in front of the eye, also the box of their projections (the overlap of the two).
  - Columns and lulls (infinite in y): the wedge between the two vertical planes through the eye that touch the
    footprint's bounding circle, cut against the screen. Under pitch or roll that is not a band of x, so it is clipped,
    not assumed.
  - The eye within the bounding sphere or footprint: the whole screen (`FULL`; sky pixels take the eye's place in the
    time-runs loop). A field wholly off screen: `NONE` (3, 3, 4, 4). A box whose max isn't above its min (all zero,
    never written) culls nothing.
  - Slack: radius x 1.002 + 0.05 blocks, and 0.004 NDC each side. `FieldBoundsTest` casts rays as the shader does, in
    float (fieldSpan ported with its fast path), over 400 random views (FOV 5-170 degrees, aspect 0.3-4, pitch to
    exactly +-90, roll), fields, stretches, columns, lulls and remnants, plus the named cases. It checks both loops'
    uses (a ray meeting the field; a scene point along it, or the eye for the sky, inside it) on a pixel grid and with
    probes 1e-4 NDC outside each box edge. It passes with no slack at all and fails at 0.995 x the radius. Bug reports
    show each field's `screen_box`.
  - Matrix: one `viewProjection` a frame (`frame`'s `fwdVP`) for the slots' inverse, the boxes, the rift cores and the
    bolts. `FieldBounds` keeps its work arrays (render thread only).
- Overlapping fields draw only the union's surface: a shell fragment inside another live, uncollapsing field is
  skipped (`insideOther` in `stasis.fsh`).
- `FIELD_BASE`/`FIELD_STRIDE`/`MAX_FIELDS` are duplicated in `stasis.fsh` (`const int`). Change both sides together.
- `DEEP_BASE`/`DEEP_STRIDE`/`MAX_DEEPS`/`GROUND_BASE` are duplicated in `stasis.fsh` (`const int ...`, and
  `STATIC_GROUND = 2048 + 64 * MAX_DEEPS`). Change both sides together.
- `StasisReport` dumps the last frame's slots for bug reports (`raw_format`; slots 196-199 as `spread_on_p_window`, and the
  client's spread state under `basics.spread`). Keep it in step too.

## Spreading mode in the shader (docs/spreading-mode.md)
- `StasisPost.spreadFrame` uploads a 256x256-cell rank window (`SPREAD_WINDOW`, 8192 blocks square: Distant Horizons' far terrain) from the client's
  `SpreadTiles`, one rank per texel as int bits (`setPixelABGR`, decoded in the shader; MISSING =
  `Integer.MAX_VALUE` where no tile came). Re-centred when the camera is 12 cells off centre, refilled when the
  tiles change (`SpreadTiles.generation`). Slot 196 is 0 outside spreading mode, off the overworld and once complete.
- `stasis.fsh spreadStilled` is `SpreadMap.stilledSplit`: the same bilinear in exact 32-bit integers (rank × 1024
  overflows an int for maps over ~2M cells). `SpreadTilesTest` checks the Java twin against the exact sum at every
  offset and boundary; the GLSL is the same arithmetic line by line, so per block column the shader's answer is the
  server's. The sky (depth 0) takes the camera's column.
- `run` (colour kept) = max(the fields and spawn area, spread-running land unless a drifting deep stops it).
  `deepStops` mirrors `Deeps.intensity` at the block centre (same ragged-edge noise, `> Deeps.THRESHOLD`); its height
  band uses the deep's ground grid instead of the column's heightmap, so the band's ends can differ by a block or two.
  The deep, static-zone and strain greys multiply by `1 - run` as before, so they show over running land only where it
  is stopped (a drifting deep), matching `rateAt`. The edge is per block, as the server's rule (no soft border).
- The End rift (step 5): no shader change. It is one more static deep (`StaticDeeps.endRift`, radius 40), which the
  client registers itself while in the End with the spread's `hard` flag (`StasisClient`'s tick: `addEndRift` for the
  End's deep seed, cleared on logout); `near` lists it first so the four-deep limit keeps it. It is drawn (mist, eye,
  strain) only once the End stills at the flash, by the usual `Stasis.stops` gate. Its ground grid is the islands' and
  the wall's surface heights, as any static deep's. The island's shards are vanilla block displays (interpolated
  transformations), nothing of ours. Not seen by eye yet (lab).
- Known gaps: a collapsing field on running land holds a deep off in `rateAt` (any field containing the block) but
  only its uncollapsed part does in the shader; a scene point whose deep is past `MAX_HITS` along the ray misses it.

## The rift lance (docs/lance.md)
- A breach's step changes a rift's strength (`GateRifts`): `FrozenSprites.riftStrengths` bumps `Stasis.version` and
  re-meshes the rift's sections (r x 1.4 + 28 round its centre) once per step, at most once a second (`FLUSH_TICKS`).
- The beam: `stasis.fsh` after the storm glow; the closest approach of the view ray (clamped at the scene) and the
  tip-eye segment, a thin core and a halo. `StasisPost` aims the eye's saccades at the tip while the beam is on.
- Not seen by eye yet (lab).

## Invariants
- Reversed-Z depth: the shaders reconstruct world positions accordingly (`stasis.fsh`; EA's `lamp_beam.fsh` too).
- Slots 0-15 are inverse(projection x view rotation) with the projection the level was drawn with: vanilla multiplies
  the view bob, the hurt tilt and the nausea warp into it, and `CameraRenderState.projectionMatrix` has none of them
  (`GameRendererMixin` captures it; `StasisPost.viewProjection`, used by the bolts too; EA captures its own for the lamp beam). Without it
  the fields swayed as the camera bobbed (Baughn, 2026-10-30).
- Shell fragments past the render distance are cut only over the sky (no terrain there); in front of drawn terrain,
  Distant Horizons' included, they stay (Baughn: a big field's shell had holes that moved with the camera).
- Order: EA's lamp beam, then stasis, then the suited hand. `GameRendererMixin` skips the hand pass in
  `render3dHud` and redraws it after `applyPostEffects`, but only once its late hook has proven it runs
  (otherwise the hand would vanish).
- The shader mirrors Java: `Noise` (hash32/vnoise32/fbm32), `Field.collapseScore`, `Pockets` periods, the
  deep shapes. A change on one side needs the other.
- Frozen textures depend on `Stasis.sectionState` and `rateAtLand` from mesh worker threads, which read the
  lock-free `clientIndex`, `StaticDeeps.sectionMayHave` and the client's `SpreadTiles` (a `ConcurrentHashMap`).

## Tests
- `frozen_texture_math` (the `FrozenTextures` pure parts), `tower_shield_shows_drain`, `stretched_field_shape`.
  The rest is checked by eye: AdventurAgent and λ-Nero playtests and screenshots.
- `FieldBoundsTest` (the screen boxes against the shader's rays), `ShieldMathTest` (`FACE_N` against `ICO`/`FACES`;
  hexCell by cosine against by acos; the round fast path of fieldSpan against the general one), `DataSlotsTest`,
  `ProfileMaskTest`, `PostTexChainTest`.
- LabAssistant's `tools/postbench` renders the full pass headless; for step 0 the old and new shaders gave the same
  pixels (RGBA8, llvmpipe) on field scenes (camera inside a field, stretched, columns looking up and down, failing,
  collapsing, a remnant, a lull, one beside the eye), with the boxes from `FieldBounds` and with none.

### Lab check for the field bounds and shield math (step 0)
Nothing should look different from before. Look for a shield or a field's colour cut off along a straight screen line
(a box too small), or hexes that changed:
- Shields near and far (a quern a few blocks off, a tower field at 100+ blocks), and from inside a field looking out at
  its shell and at another field's.
- A stretched tower field (booms), from its long side and its short side, and from inside its stretched part.
- Column fields and lulls: looking straight up and straight down beside one, from outside its footprint and inside it,
  and with the view tilted (hurt tilt, nausea).
- A field at the screen's edge, turning slowly so it slides off; a big field beside you, partly behind the camera.
- Failing and collapsing fields' eddy mist and dropping hexes; a frozen remnant; an acceleration field's gold shield.
- The colour inside a field seen from outside (its land in colour, the grey round it), with the camera at its edge.
- F7 bug report: `post_data.fields[].screen_box` per field; (-2, -2, 2, 2) is the whole screen, (3, 3, 4, 4) off it.
- The new profile phases: stand where fields and a rift are in view, type `/stasisprofile`, click `[Start]`, close the
  chat and stand still (about 70 s). The file (`<game>/stasisprofiles/`, and the server's `stasis-profiles/`) has
  `mask_shields` and `mask_rift_vol` after `mask_deeps`, and a top-level `scene`. While `mask_shields` runs the
  shields vanish but the colour inside fields stays; while `mask_rift_vol` runs a rift's floating black body and violet
  border vanish but its surface black and its eye stay.

## Gotchas
- Sodium-like renderers bypass `SectionCompiler` and `FluidRenderer`, so frozen textures and water lines are lost.
  The cosmetic mixin config warns instead of crashing (mixins.md).
- Post chains are loaded by id. The textures the chain binds must exist before it is requested (`tick` waits for
  `ready`, set by `init`).
- The `StasisData` block is 20 KB: above GL's guaranteed 16 KB per block, within the 64 KB every desktop driver gives.
  Splitting it at 16 KB was measured: the branch per read cost the field loops 18 %.
- `TowerRenderer` buffers are native (`MemoryUtil.memAlloc`). A superseded build must free them (fixed in 1e07087), as must a
  pending build dropped because the layout went back to the drawn one.
