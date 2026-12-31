# Bug reports (F7)

The client side is in `src/main/java/org/erisia/stasis/client/report/` unless a path says otherwise.
The spec is `/var/lib/mclab/agent/notes/bugreport/SPEC.md`.

## What it does
- F7 ("Save bug report", key category `stasisdelvers:keys`) takes a screenshot, collects the client's state,
  asks the server for its view, and writes a redacted zip to `<game>/bugreports/pending/`. Shift+F7 asks for
  a one-line note first (`NoteScreen.java`).
- Chat then says what is in it and offers **[Send]** (`ReportUpload.java`). Nothing leaves the PC before that. Not sent, the
  zip stays in `pending/`; `/bugreport send [name]` sends it later, `/bugreport list` shows what is pending, and
  `/bugreport sent [name]` moves one posted by hand to `sent/`.
- One report at a time, with 5 s between reports (`COOLDOWN_MS`).

## Pipeline (`BugReport.java`)
1. `request` → `start`: a nonce, a screenshot (`screenshot`, downscaled), then sections, each caught on its own
   and capped at `REPORT_SECTION_CAP` = 256 KiB. A failing section lands in `errors` and never breaks the game.
   - `ClientCollector.java`: versions, mods, client, player, world, look, screen, inventory, F3, chat.
   - `src/main/java/org/erisia/stasis/client/StasisReport.java`: fields, deeps, post data slots (decoded
     plus raw, and `data_path`: the chain drawing, ubo / texture / off), towers, remnants, sprites. `ReportData.java` exposes package-private common state.
   - `ElnReport.java`: EA client state (node entities, the EA block looked at, open EA GUI).
   - `FrameTimes.java`: frame-time percentiles.
2. `StasisNet.ReportQuery(nonce, look)` goes to the server. `poll` waits for the screenshot (≤ 6 s), the
   note, and the server reply (≤ 3 s, `SERVER_WAIT_MS`). Then the server status is ok / timeout / no_channel /
   error.
3. `finish`: `redact` runs `Redactor` over every JSON key and string, then builds `report.json`.
4. Off-thread, `Packager.java` does the rest:
   - writes `report.json`, `f3.txt`, `log.txt` (head 200 lines + tail ≤ 3000 lines / 512 KiB, redacted),
     `chat.txt`, `crash.txt` (this session's crash report, if any), and the screenshot
   - `log.txt` has no chat lines (`Packager.isChat`: the client's `[CHAT]` lines, and the integrated server's `<name> text`,
     `/say` and `/me` lines in single player or on a LAN host); a line says how many were left out. `chat.txt` has the last 50 system lines
     (by `GuiMessageSource`; Baughn 2026-12-31), so no `/say` or `/me` either. What a chat bridge relays is a system line.
   - zips them in `.tmp/` and publishes to `pending/`
   - over EA's `ReportZip.MAX_ZIP` (7.5 MB; the service takes 8,000,000 bytes), halves the screenshot (at most twice), then
     leaves it out
5. `done` hands over to `ReportUpload.offer`.

## Sending
1. `/bugreport send` uploads the zip with EA's `Upload` to the client's own setting `bugReport.url` (default
   `https://bugs.brage.info/v1/report/stasis`; empty: only saved). Never to an address a server names: that server could
   collect logs and screenshots.
2. The zip moves to `sent/`, with its ID in `<name>.receipt.txt`.
3. Then `StasisNet.ReportSend` asks the server for EA's part: `ReportResponder.sendEln` calls EA's `BugReports.sendWith`, under
   the limits of `/eln bugreport`. It is about the place F7 was pressed (kept on the server, `PLACES`), for 10 minutes, once.
   Several reports can wait at once.
   `StasisNet.ReportPart` answers with its ID (`ELN-...`) or why there is none.
- Both reports hold the same code: `link` in this `report.json`, `with` in EA's.
- Only zips named `stasis-...` are uploaded: older ones (`incognito-...`) hold chat and texts as players wrote them.
- EA's part doesn't pass through the client: it has coordinates of whole networks, other players' machines among them.
- The server's answer to F7 says where that part would go (`eln_upload`; null: no machines near, or uploads are off), so
  that the message before Send can say so. Without an answer there is no EA part.

- Retention (`Packager.retain`): `sent/` keeps `SENT_KEEP` = 10; `pending/` keeps ≤ `PENDING_MAX` = 20 files, and
  `pending/` + `sent/` combined stay ≤ 100 MiB (evicting oldest `sent/` first, then oldest `pending/`).

## Server side (`src/main/java/org/erisia/stasis/ReportResponder.java`)
- `answer(player, query)` runs on the server thread and returns JSON sections: server, player, statue, world,
  fields, towers, and `eln_upload`. EA's machines themselves are in EA's part.
- Rate limit: one per 10 s per UUID (`LAST`, `MIN_INTERVAL_MS`). The look position is honoured within 8 blocks.
- The answer is capped at `ReportState.REPORT_MAX - 256`; sections are dropped until it fits.

## Redactor (`Redactor.java`)
- Pure Java with no Minecraft classes, so the server GameTest and the unit tests can use it.
- Order of replacement:
  1. the game directory, in every spelling (/ and \, `file:` URLs, longest first) → `<game>`
  2. other absolute paths → `<path>` (a `.jar`'s file name is kept); POSIX roots `/home`, `/Users`, `/root`, `/var`,
     `/tmp`, `/opt`, `/mnt`, `/media`, `/run`, `/nix`, `/srv`, `/data`, `/Volumes`; on POSIX only the folder right after the root may contain spaces
  3. the server address and host → `<server>`
  4. IP literals → `<ip>`
  5. the OS user name (≥ 4 characters, word-bounded) → `<user>`
  6. tokens, passwords, `sessionId=` → `<redacted>`
- `BugReport.redactor(mc)` builds one from `gameDirs` (the absolute and real path), the current server
  address and `user.name`.

## Config
- Client config `stasisdelvers-client.toml` (`ReportConfig.java`, registered in `StasisClient`): `url`, `includePostData`.

## What players wrote (`ReportPrivacy.java`)
EA's `Privacy` with Stasis's own item data kept. Saved data (inventory, the block entity or entity looked at, texts in an open
EA screen) loses signs, books, names and container contents. Other players' names (all seen online since the game started, a
statue's owner, names given to what is looked at) and ids are replaced in every text of the zip. The reporter's own name stays; the message before Send says so.

## Invariants and tests
- No chat in `log.txt`: `PackagerTest` (review of 2026-11-09).
- No text a player wrote in saved data, no name of a player seen online: `ReportPrivacyTest`, EA's `PrivacyTest`.
- No private path, IP or user name leaves unredacted. Redacting twice changes nothing.
  - `src/test/java/org/erisia/stasis/client/report/RedactorTest.java`: `noPrivateNameSurvives`,
    `redactingTwiceChangesNothing`, `theUserNameNeverSurvives`, `knownLeaks` (regressions), and
    `gameTestExamples` (the same examples as the GameTest).
  - GameTest `bugreport_redaction` (examples, run on the server).
- The report payloads round-trip, and over the cap they throw: `NetCodecTest.reportPayloadsRoundTrip`,
  `reportStateOverTheCapThrows`.
- A failing collector never breaks the report: each `section(...)` is caught on its own, on both sides.

## Gotchas
- `ReportResponder.LAST` is never pruned (one entry per UUID that ever reported). That is small, but unbounded.
- The client's report payloads are optional channels. Against a server without them the report still
  completes, with `server: no_channel`.
- Anything new written into a report must go through `redact` (JSON) or `Redactor.redact` (text), and saved data through
  `ReportPrivacy.tag` first. The log and
  crash text are redacted in `Packager`.
