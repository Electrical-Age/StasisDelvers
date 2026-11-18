---
navigation:
  title: Wire, the Window Protocol
  parent: reference.md
  position: 9
  icon: eln:computer
---

# Wire, the Window Protocol

The computer's screen is drawn by each player's own client from short messages. The client keeps the whole picture,
and moves, sizes and stacks windows, opens menus and edits text itself, telling the computer afterwards. So nothing
the hand does waits for the server, even across an ocean. The Janet library speaks it for you (see
[Drawing your own screen](janet.md)). This page is for programs that speak it themselves, such as your own system
booted from a floppy.

## The channel

The screen's channel is a device at 0x10007000 with the console's registers: `+0` send a byte, `+4` read one (−1:
none), `+8` status (1: input waiting, 2: room to send), `+0xC` interrupt enables (the same bits). Both ways it
carries **one message per line**: a Janet form such as `(text 2 5 0 0 :lime "Hello")`, ended by a newline. Messages
it doesn't understand are ignored. Strings use Janet's escapes (`\n`, `\"`, `\\`). Colours are dye names (`:white`,
`:orange`, `:magenta`, `:light-blue`, `:yellow`, `:lime`, `:pink`, `:gray`, `:light-gray`, `:cyan`, `:purple`,
`:blue`, `:brown`, `:green`, `:red`, `:black`).

## The screen and its windows

The screen is 80 by 25 character cells. Row 0 is the screen bar: the screen's title, or the active window's menus
while the right mouse button is held. Below it is the desk, and windows over it, numbered 1 to 255 (the machine keeps
window 0, Kernel, for what it prints at `0x10002000`). `w` below is a window and `id` an element.

A window has a content area of `cw` by `ch` cells at `(x, y)`. Around it is a frame of one cell: the title row above
with the close box at its left end and the depth box at its right, and the size handle at the bottom right corner.
Flags choose which it has: `:close`, `:depth`, `:size`, `:drag` (the usual four), `:borderless` (no frame),
`:backdrop` (no frame, filling the desk, behind everything) and `:full` (filling the desk).

**Players move windows, not programs.** Once a window is open its place and size belong to the players. Each player's
screen moves, sizes, raises and activates windows at once, then reports it. The computer passes the report on to
every other screen, and the last report wins.

Each element's position is in the window's content. A negative `x` or `y` counts from the right or bottom edge (`-1`:
the last row). A width or height of `:fill`, or `[:fill n]`, reaches the window's edge, less `n` cells, so a window a
player sizes lays itself out again on their own screen. Sending an element again with the same `id` changes it in
place; a different kind replaces it. Elements are drawn in the order they were first made, so make backgrounds first.

## What the computer sends

| message | does |
|---|---|
| `(screen w h)`, `(reset w h)` | the screen's size; `reset` also closes every window |
| `(title "text")` | the screen bar's title |
| `(window w x y cw ch "title" [flags])` | opens a window. Sent again for an open window, it changes only the title and flags |
| `(place w x y cw ch)` | moves or sizes a window on purpose (it wins over a drag in progress) |
| `(unwindow w)`, `(front w)`, `(back w)`, `(activate w)` | closes, raises, lowers, or gives it the keyboard |
| `(menus w [["Project" ["Open" "o"] nil ["Quit" "q"]]])` | its menus (`nil`: a line between items; `"o"`: Alt+O picks it) |
| `(enable w "Project" "Open" false)` | greys a menu item out, or back with `true` |
| `(ask w id "title" "body" ["OK" "Cancel"])`, `(unask w)` | a requester over the window, which takes nothing else until answered; and its removal |
| `(clear w)`, `(remove w id)` | empties a window, or removes an element |
| `(box w id x y cw ch colour)` | a filled rectangle |
| `(text w id x y colour "text" bg)` | a line of text (`bg` is optional) |
| `(log w id x y cw ch)`, `(append w id colour "text")` | a log keeping its last 1000 lines, and text added to it (it may hold newlines) |
| `(button w id x y cw "label")` | a button |
| `(list w id x y cw ch ["row" ...])` | rows of text the player can scroll and click |
| `(line w id x y cw "prompt")` | a line the player types in, on their own client |
| `(busy w id seq true)`, `(busy w id seq false)` | a line's submission `seq` is taken and running, or done |
| `(editor w id x y cw ch :janet path rev "text")` | a text editor (`:plain` for no colours) holding a file at revision `rev` (any string) |
| `(saved w id seq rev)`, `(conflict w id seq rev "text")` | the answer to a save: the new revision, or a refusal with the file as it is now |
| `(raw w id x y cw ch)` | an area that takes the keyboard once clicked (or when its window has no line) |
| `(dict w ["name" ...])` | names Tab may complete in window `w` (0: every window) |

## What the player sends

| message | when |
|---|---|
| `(moved w x y cw ch)` | a player let go of a window they dragged or sized |
| `(raised w)`, `(lowered w)`, `(active w)` | a window raised, lowered by its depth box, or given the keyboard |
| `(closed w)` | its close box. Closing is the program's choice: send `unwindow` |
| `(pick w "Project" "Open")` | a menu item, from the menus or its Alt key |
| `(answer w id i)` | a requester's button `i` (from 0) |
| `(submit w id seq "text")` | Enter on a line. `seq` counts up; the line shows the text grey until a `busy` for it comes |
| `(press w id)`, `(select w id row)` | a button clicked, a list's row clicked (from 0) |
| `(save w id seq rev [[start deleted ["line" ...]] ...])` | Ctrl+S in an editor: at line `start` (from 0) of revision `rev`, `deleted` lines replaced by the new ones. Answer with `saved` or `conflict` |
| `(key w id "key" mods)`, `(click w id x y)` | in a raw area: a character or a key's name, and Shift 1 + Ctrl 2 + Alt 4; a click in cells from its corner |
| `(break w)` | Ctrl+C in window `w`. The Break interrupt is raised as well |

## Limits

A message is at most 64 KB. A player's message is at most 256 bytes (a submitted line 8 KB, a save 40 KB), and at
most 20 a tick. A screen has at most 32 windows, and a window 256 elements. The server keeps what the screen shows,
windows where the players left them, so a player who opens it later sees it all, and it is saved with the world.

[The Computer](computer.md) · [The Janet library](janet.md) · [Back to the reference](../reference.md)
