# GPU profiles (/stasisprofile)

Baughn asked (2026-12-14) for a client command that profiles Stasis' rendering on the player's own GPU and sends the
result to the server, after the post effect's move to a uniform block seemed to slow Isaarlk's old GPU down. Design:
`notes/stasis/profile/plan.md` (outside the repo).

## The profiler (client)
(Part B adds this half: `client/profile`, the command, the phases, the JSON.)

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
  - The first chunk (`index` 0) starts an upload. It replaces the player's unfinished one, if any. It is checked
    for `count` 1..80, `total` 2..2 MiB with `count ≤ total ≤ count × 30 000`, the gzip magic, the rate limit and
    the in-flight cap, all before anything is buffered: `bad_size`, `not_gzip`, `rate_limited`, `busy`.
  - Later chunks must have the next index, the same `count` and `total` (`bad_order`). The running length never
    passes `total` and is exactly `total` on the last chunk, and no chunk is empty (`bad_size`).
  - Chunks of an upload the server no longer has (refused, dropped, replaced) are ignored without a reply.
  - One assembly per player, 4 on the server (`busy`). Each is dropped 60 s after its first chunk (`timed_out`:
    on the next chunk, or by the once-a-second sweep in `ProfileStore.tick`, which acks the player), or when the
    player logs out.
  - Rate: one stored upload per player per 10 min, 3 in 24 h. Only stored uploads count. The limits are in memory:
    a restart forgets them.
- Success: ack `ok` with the id (the file name without `.json.gz`), and one INFO log line with the id, the player's
  name and the size. Refusals are not logged, so a client can't fill the log.
- Reading profiles: their content is untrusted data (strings and any images came from a player's machine).

## Channel
`profile_chunk` (client → server) and `profile_ack` (server → client) are optional channels, like the report ones
(docs/networking.md). So a client or server without them still connects, and the network version stayed 22.

## Tests
- `ProfileStoreTest`: assembly, and each refusal (order, repeat, count/total changes, sizes, magic, rate, timeout,
  the in-flight cap, replacement, logout), names that are taken, and the directory caps (count, bytes, stale tmp).
- `NetCodecTest.profilePayloadsRoundTrip`, `profileChunkSizeCap` (a full chunk fits under 32 767; 30 001 bytes
  are refused both ways).
- GameTest `profile_upload_stored`: a mock player's 3-chunk upload, through the server's own store, is one file
  in `stasis-profiles` with the server's name and the same bytes (the test deletes it after).
