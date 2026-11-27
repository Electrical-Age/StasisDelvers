---
navigation:
  title: The Screen Protocol
  parent: reference.md
  position: 9
  icon: eln:computer
---

# The Screen Protocol

The computer's terminal renders from short line-oriented messages. The Janet library speaks this protocol for you (see [Drawing your own screen](janet.md#drawing-your-own-screen)); this page is for programs that drive the screen directly, such as systems booted from a floppy.

## The channel

The screen channel sits at `0x10007000` with the same register layout as the console (`+0` send byte, `+4` read byte or `-1`, `+8` status: `1` input waiting / `2` room to send, `+0xC` interrupt enables). Both directions carry **one message per line**: a Janet form such as `(text 2 5 0 0 :lime "Hello")` terminated by a newline. Unrecognised messages are ignored. Strings use Janet escapes (`\n`, `\"`, `\\`). Colours are dye names (`:white`, `:orange`, `:magenta`, `:light-blue`, `:yellow`, `:lime`, `:pink`, `:gray`, `:light-gray`, `:cyan`, `:purple`, `:blue`, `:brown`, `:green`, `:red`, `:black`).

The default size is `52 × 17` character cells. Tabs are numbered `1` to `255` (tab `0` is reserved for Console output from `0x10002000`). Each tab holds elements indexed by an `id` you choose (`t` = tab, `id` = element). Resending an element with the same `id` updates it in place; changing its kind replaces it. Elements draw in creation order, so create backgrounds first.

## What the computer sends

| message | does |
|---|---|
| `(screen w h)`, `(reset w h)` | sets screen size; `reset` also clears all tabs |
| `(tab t "title")`, `(untab t)` | adds or renames a tab, or removes it |
| `(focus t)`, `(clear t)` | focuses a tab, or empties it |
| `(remove t id)` | removes an element |
| `(box t id x y w h colour)` | filled rectangle |
| `(text t id x y colour "text" bg)` | line of text (`bg` optional) |
| `(log t id x y w h)`, `(append t id colour "text")` | scrolling log (keeps last 1,000 lines) and appended text (may include newlines) |
| `(button t id x y w "label")` | clickable button |
| `(list t id x y w h ["row" ...])` | scrollable clickable rows |
| `(line t id x y w "prompt")` | text input line |
| `(busy t id seq true)`, `(busy t id seq false)` | marks submitted line `seq` as accepted/running or complete |
| `(editor t id x y w h :janet path rev "text")` | text editor (`:plain` for uncoloured) holding revision `rev` (any string) |
| `(saved t id seq rev)`, `(conflict t id seq rev "text")` | save reply: new revision, or refusal with current contents |
| `(raw t id x y w h)` | keyboard/mouse capture area once clicked (or when its tab has no input line) |
| `(dict t ["name" ...])` | names Tab may complete in tab `t` (`0` = all tabs) |

## What the terminal sends

| message | when |
|---|---|
| `(submit t id seq "text")` | Enter on an input line; `seq` increments, and the line displays grey until `busy` arrives |
| `(press t id)`, `(select t id row)` | button clicked, or list row clicked (0-based) |
| `(save t id seq rev [[start deleted ["line" ...]] ...])` | Ctrl+S in an editor: at 0-based line `start` of `rev`, replace `deleted` lines with the new lines; reply with `saved` or `conflict` |
| `(key t id "key" mods)`, `(click t id x y)` | in a raw area: character or key name with `mods` (Shift `1` + Ctrl `2` + Alt `4`), or click cell offset from corner |
| `(break t)` | Ctrl+C on tab `t` (also raises the Break interrupt) |
| `(close t)` | player right-clicked tab `t` to close it |

## Limits

* **Computer → terminal:** up to **64 KB** per message.
* **Terminal → computer:** up to **256 bytes** per message (submitted line up to **8 KB**, editor save up to **40 KB**), at most **20 messages per tick**.
* **Screen capacity:** up to **32 tabs** and **256 elements per tab**.
* Screen state persists across openings and saves, and is shared by any player viewing the computer.

---

[The Computer](computer.md) · [The Janet library](janet.md) · [Reference index](../reference.md) · [Back to the contents](../index.md)
