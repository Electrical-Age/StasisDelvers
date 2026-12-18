# GPU profiles (/stasisprofile)

Baughn asked (2026-12-14) for a client command that profiles Stasis' rendering on the player's own GPU and sends the
result to the server, after the post effect's move to a uniform block seemed to slow Isaarlk's old GPU down. Design:
`notes/stasis/profile/plan.md` (outside the repo).

## The profiler (client: `client/profile`)
### The command
- `/stasisprofile` (full run, about 70 s) or `/stasisprofile view` (about 20 s): a chat message says what runs, what is
  collected and that it's uploaded, with a clickable `[Start]` (`/stasisprofile start`, `/stasisprofile view start`).
- The run begins on the first frame with no screen open (close the chat after clicking; 30 s to do so). The action
  bar names each phase. Stand still: movement or turning by more than 0.1 block / 2 degrees during a measurement sets
  the phase's `moved` flag (the samples are kept).
- `/stasisprofile cancel`, any screen opening (Esc, inventory, death), leaving the level (dimension change) or the
  server cancel it. A cancelled run is saved (marked cancelled) but not uploaded. A run that failed (an exception in
  the profiler) is saved and uploaded: a broken run on an old GPU is the profile most wanted.

### Phases (`Profiler.specs`, run by `ProfileRun`)
Each phase: set up; wait until it really draws (at most 8 s, else an error and the next phase); settle 1 s; measure.
"Really draws" is seen through the pass hook: the Stasis chain of the wanted data path ran its passes last frame (or
none ran, for `off`). A chain that's requested but failed to compile never satisfies it, so it can't pass for a fast one.

| Phase | Measures | Full | View |
|---|---|---|---|
| `probe` | whether GPU timestamps work (below); no measurement | yes | yes |
| `live` | the view as it is, on the configured data path | 5 s | 5 s |
| `off` | the Stasis effect removed (`StasisPost.profileOff`): its marginal cost | 3 s | 3 s |
| `mask_rifts`, `mask_fields`, `mask_lightning`, `mask_deeps`, `mask_shields`, `mask_rift_vol` | one feature class hidden (`StasisPost.profileMask`) | 3 s each | - |
| `live_<other path>` | the other data path (`StasisPost.overridePath`) | 5 s | 5 s |
| `live_<path>_again` | the configured path again (drift between the two `live` runs bounds the A/B) | 5 s | - |
| `micro_ubo_dynamic`, `micro_ubo_constant`, `micro_texture_fetch`, `micro_alu` | microbenchmarks (below) | 1 s each | - |

- Masks (`StasisPost.applyMask`, at the end of `frame()`, before the upload): rifts zero the static deep count
  [218], the lance beam [250] and the strain [1596]; fields the field count [24] (shells and shields); lightning the
  bolt points [256] and groups [4799]; deeps the drifting deep counts [31] and [1900], the storm [1312] and the
  strata mask flag [187]. Two finer ones (GPU plan step 0, Neon's review: `mask_fields` also hides the time-runs loop,
  `mask_rifts` the rifts' surface shape and eye) set skip flags instead: shields [130] (the shield loop with its eddy
  mist; the fields' colour stays) and rift volume [131] (the static deeps' volume march; their surface black, fringe
  and eye stay). The first four keep their names and order, so old and new profiles compare. `ProfileMaskTest` checks
  the shader tests these slots.
- In a dimension where the effect isn't drawn, `live` still measures the frame; the others are skipped.
- `live_<other path>` first asks `ChainProbe` whether that chain compiles here (docs/client-rendering.md): loading
  one that doesn't would trigger resource-pack recovery. If not, the phase fails with "setup: the <path> chain doesn't
  compile on this GPU: ..." and the run goes on.

### Timing
- GPU: `GpuTimer` over renderpearl's timestamp queries (`createTimestampQueryPool`, `CommandEncoder.writeTimestamp`,
  `GpuQueryPool.getValues`, scaled by `DeviceInfo.timestampPeriod`), the same backend-neutral API vanilla's
  `TimerQuery` uses, so it works on GL and Vulkan. A ring of 8 frames in flight, 10 zones each: `frame`
  (`RenderFrameEvent.Pre` to `.Post`: all of `GameRenderer.render`, GUI included), `level` (`renderLevel`), `post`
  (`applyPostEffects`: every post chain), `pass_mist`, `pass_strata`, `pass_full`, `pass_blit` (each Stasis pass,
  `PostPassProfileMixin`), `micro`. `stasis` is the passes' per-frame sum. A frame whose slot is still waiting for the
  GPU isn't timed (Vulkan resets a query when it's written). A slot waits whenever any timestamp was written in it,
  even if a zone wasn't closed (only its begin is read; the slot is then freed with no sample); results that haven't
  come 240 frames later are given up and the slot reused.
- The probe: 5 good frames make the timer available. None by 3 s, or only all-zero or negative intervals (a Vulkan
  queue without timestamp bits), make it unavailable: then the run uses CPU timing (below), with vsync off and the
  fps cap at "unlimited" for the run.
- CPU, always: `cpu_frame` (`Minecraft.getFrameTimeNs`: the CPU side of a frame, which ends before submit and present,
  so it misses most GPU time) and `frame_interval` (wall clock between frames: GPU-bound frames show here; the
  fallback's numbers). Each phase also notes the chain seen drawing, vsync, the fps limit, window focus and size, the
  timer (`gpu`, `none (...)`, `lost at phase X`), and `fps_throttled` (vanilla's reason) when the effective fps
  limit was below the cap while it was measured.
- Vanilla's inactivity limit (`inactivityFpsLimit = afk`: 30 fps after 60 s without input, 10 after 10 min) would
  throttle the late phases of a full run: each frame of the run reports input to `FramerateLimitTracker`, which
  holds it off and changes no option. An iconified window can't be lifted (`fps_throttled: window_iconified`).
- The timer can fail mid-run (a timestamp write throws in a render hook): `timer.state: lost`, `timer.lost_at`
  names the phase; the phases before keep their GPU times, the later ones are timed on the CPU (vsync off, no cap,
  as the fallback, unless the run has already restored). The chat summary takes GPU times from each phase that has
  them; in the data-path line a phase without them is "n/a (timer lost)" (its frame time ran under other limits), and
  frame time is used only when no phase there has GPU times.
- Stats per zone: `n`, `median_ms`, `p95_ms`, `p99_ms` (nearest rank), `mean_ms`, `min_ms`, `max_ms`.

### Microbenchmarks (`Micro`, `shaders/post/stasis_micro.fsh`)
One full-screen draw a frame into an offscreen RGBA8 target the window's size, between timestamps; 64 reads a pixel:
`ubo_dynamic` (the 20 KB `StasisData` block indexed by pixel position and loop counter), `ubo_constant` (constant
indices), `texture_fetch` (texelFetch and unpack from a 1024x5 RGBA8 texture, as the texture path does), `alu` (sin and
fract, no memory). The pipelines are built like `PostChain.createPass` (not registered: a failed registered pipeline
disturbs resource loading) and compiled on first use; one that doesn't compile is that phase's error. Skipped without
a GPU timer.

### The file
- `{schema: 1, id, created, mode, system, timer, phases: [...], micro: [...], errors: [...], current_path,
  effect_at_start, scene}`. (`scene` was added later without a schema bump: it only adds a key, and the server never
  parses the file.)
- `scene` (`StasisPost.scene`, from the last frame drawn without a mask as the run began; numbers only): `fields` (live
  ones), `fields_column`, `fields_stretched` (any slot with a stretch), `fields_failing` (failing, not collapsing),
  `fields_collapsing`, `fields_eddy_mist` (the shield loop's eddy march: collapsing, failing past 0.25, remnants),
  `lulls`, `remnants`, `field_slots_on_screen` and `field_slots_full_screen` (by their screen boxes,
  docs/client-rendering.md), `camera_in_field`, `static_deeps`, `static_deep_nearest_m` and `static_deep_nearest_radius`
  (to the centre; the radius times the lance strength), `drifting_deeps`, `far_deeps`, `storm`, `bolt_points`,
  `bolt_groups`, `bolts_active`. `system`: renderpearl's `DeviceInfo` (every field: limits, features, hints, extensions, type),
  GL's uniform block limits and GLSL version (OpenGL only), the window, `ClientCollector.client` (with the language
  and resource pack names), the video options (`SystemInfo.videoOptions`: an allow-list, so sound, chat and controls
  stay out), Distant Horizons (present, distance, drawing) and Iris (present, shaderpack), OS,
  CPU name and cores, RAM, Java and heap, every mod's id and version, the Stasis client config, the dimension,
  whether time stops there, and the post shader's slot counts (`StasisPost.slotCounts`).
- Every part and phase fails on its own into `errors` ("where: what"); the run goes on. A microbenchmark that
  doesn't compile or throws while drawing fails its phase only (`ProfileRun.failCurrent`). A timestamp write that
  throws inside the renderer (the mixin hooks) is caught there, never let into vanilla's code: the timer is dropped
  and the rest of the run uses the CPU fallback.
- Redacted with the bug report's `Redactor` (`BugReport.redactor`, `Redactor.redactJson`: every string and key),
  gzipped, saved as `<game>/stasisprofiles/<yyyyMMdd-HHmmss>.json.gz`, then given to `ProfileUpload.send`.
- Chat at the end: the effect's GPU ms on this view (per pass, and the whole frame), UBO vs texture (and the current
  path again), and the upload's result. Without a timer: frame times with and without the effect.

### Restore
`Profiler.restore` (called once by `ProfileRun`, when the run ends or is cancelled, and by `finish` as a safety net;
a hook that throws cancels the run): the path override back to the config, `profileOff` and `profileMask` cleared,
vsync and the fps cap put back to the values read when the run began (`putBackOptions`), the micro target, buffer
and texture freed. The query pool is closed after the last results are drained.
- Nothing changes an option after the restore (a timer failing in DRAIN only changes the timer's state), and
  `finish` calls `putBackOptions` again whatever happened.
- If the run changed vsync or the cap, `options.save()` runs once after they're put back: a save during the run
  (F11, the options screen) may have written the run's values to options.txt, and this writes the player's own
  back. A JVM crash mid-run can't restore; options.txt then holds whatever was last saved.

### Debug switches (JVM properties, to test the old-GPU paths on a modern GPU)
- `-Dstasis.profile.noTimer=true`: no query pool; the run takes the CPU fallback (vsync off, no cap) and skips the
  microbenchmarks. The file says `timer.state: unavailable`, `why: forced off ...`.
- `-Dstasis.profile.failMicro=true`: `micro_ubo_dynamic` gets `#error` (`MICRO_BROKEN`): that phase has
  "setup: ... didn't compile" and the other three run.

### Hooks
- `ProfileHooks`: a static `active` flag tested first, so outside a run the hooks cost a field read.
- Cosmetic mixins (docs/mixins.md): `PostPassProfileMixin`, `GameRendererProfileMixin`. Without the pass hook there's
  no per-pass time, the phases fall back to the requested chain, and `errors` says so.

## Upload (client: `client/profile/ProfileUpload`)
- `ProfileUpload.send(byte[] gz, Consumer<String> result)`: the profiler hands it the gzipped JSON it has already
  saved in `<game>/stasisprofiles/`. `result` gets exactly one chat line, on the client thread.
- No connection, or a server without the `profile_chunk` channel: answered at once ("server doesn't take
  profiles; saved in stasisprofiles/, post it in Discord"). Nothing is sent.
- Otherwise the bytes go as `StasisNet.ProfileChunk`s (`ProfileChunk.split`: ≤ 30 000 bytes each, ≤ 80 chunks,
  ≤ 2 MiB in all), 2 a client tick. Then it waits up to 15 s after the last chunk for the `ProfileAck`.
- One upload at a time. A stray or late ack (another `uploadId`) is ignored. Leaving the server ends the wait.
- The listener and `StasisNet.profileSink` are set on the first `send`, so `StasisClient` doesn't change.

## Storage (server: `ProfileStore`)
- Files go to `<server dir>/stasis-profiles/<yyyyMMdd-HHmmss>-<uuid8>.json.gz`: UTC time and the first 8 hex digits
  of the player's UUID. `-1`, `-2`, ... are added if that name is taken; an existing file is never overwritten.
  The name is made by the server only. Nothing from the client goes into it.
- The bytes are stored as they came. The server never decompresses or parses them; it only checks that the first
  chunk starts with the gzip magic `1f 8b`.
- Written to a tmp file in the same directory (`upload-*.tmp`), then moved (atomic where the file system allows).
- The directory is capped at 500 files / 200 MiB. After each write, the oldest (by mtime) stored profiles go
  first; files not matching the name pattern are never touched. Tmp files over an hour old are removed.
- Assembly rules (each refusal drops the player's assembly and acks a status):
  - The first chunk (`index` 0) starts an upload. It replaces the player's unfinished one, if any, keeping that
    one's clock (restarting can't hold a slot past 60 s). It is checked for the start limit (below), `count` 1..80,
    `total` 2..2 MiB with `count` exactly what `ProfileChunk.split` makes of `total`, the gzip magic, the rate limit
    and the in-flight cap: `rate_limited`, `bad_size`, `not_gzip`, `rate_limited`, `busy`.
  - Later chunks must have the next index, the same `count` and `total` (`bad_order`). Every chunk but the last is
    exactly 30 000 bytes, and the last brings the length to `total` exactly (`bad_size`).
  - Chunks are kept as they come and joined on the last one: memory grows with the bytes received, never with the
    declared `total` (a 20-byte first chunk declaring 2 MiB used to allocate the 2 MiB).
  - Chunks of an upload the server no longer has (refused, dropped, replaced) are ignored without a reply.
  - One assembly per player, 4 on the server (`busy`). Each is dropped 60 s after its first chunk (`timed_out`:
    on the next chunk, or by the once-a-second sweep in `ProfileStore.tick`, which acks the player), or when the
    player logs out.
  - Starts: at least 5 s apart per player and 20 an hour, refused starts included (a start refused by this limit
    isn't recorded, so the record stays small). Kept over a logout.
  - Rate: one stored upload per player per 2 min (a GL and a Vulkan run in a row), 6 in 24 h. Stored uploads and failed writes count; refused ones
    don't. The limits are in memory: a restart forgets them.
  - The write and the prune run on the server thread: the ack carries the stored id, and the limits above bound them
    to a few 2 MiB writes a player a day.
- Success: ack `ok` with the id (the file name without `.json.gz`), and one INFO log line with the id, the player's
  name and the size. Refusals are not logged, so a client can't fill the log.
- Reading profiles: their content is untrusted data (strings and any images came from a player's machine).

## Channel
`profile_chunk` (client → server) and `profile_ack` (server → client) are optional channels, like the report ones
(docs/networking.md). So a client or server without them still connects, and the network version stayed 22.

## Tests
- `ProfileStoreTest`: assembly, and each refusal (order, repeat, count/total changes, sizes, short non-last chunks,
  magic, rate, the start limit and its logout, a restart keeping the clock, a failed write counting, timeout, the
  in-flight cap, replacement, logout), names that are taken, and the directory caps (count, bytes, stale tmp).
- `NetCodecTest.profilePayloadsRoundTrip`, `profileChunkSizeCap` (a full chunk fits under 32 767; 30 001 bytes
  are refused both ways).
- GameTest `profile_upload_stored`: a mock player's 3-chunk upload, through the server's own store, is one file
  in `stasis-profiles` with the server's name and the same bytes (the test deletes it after).
