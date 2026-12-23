---
navigation:
  title: Wire, the Window Protocol
  parent: reference.md
  position: 13
  icon: eln:computer
---

# Wire, the Window Protocol

The computer's screen is drawn from short line-oriented messages. The screen keeps the whole picture, and moves,
sizes and stacks windows, opens menus and edits text itself, telling the computer afterwards. The Janet library speaks
this protocol for you (see [Drawing your own screen](janet.md#drawing-your-own-screen)); this page is for programs
that drive the screen directly, such as systems booted from a floppy.

This is **Wire 2**. A computer has **one operator**: the first player to open its screen. Only the operator's
clicks and keys reach the computer. Anyone else who opens it, and everyone who can see the monitor, watches a picture
of the screen.

## The channel

The screen channel sits at `0x10007000`:

| register | does |
|---|---|
| `+0`, `+4` | send byte; read byte (`-1`: none) |
| `+8` | status: `1` input waiting, `2` room to send |
| `+0xC` | interrupt enables (the same bits) |
| `+0x10`, `+0x14`, `+0x18` | **block send**: the address of your bytes, their count, then write anything to `+0x18`. The screen takes them in one go; `+0x14` then reads how many it took (fewer when its buffer was full: send the rest later) |
| `+0x20`, `+0x24`, `+0x28`, `+0x2C` | **block read**: where to put waiting input, how much room there is, write anything to `+0x28`; `+0x2C` reads how many bytes it wrote |

Both directions carry **one message per line**: a Janet form such as `(text 2 5 0 0 :lime "Hello")` terminated by a
newline. A byte sent with no room is lost together with the rest of its message, never fused into the next one.

What the screen sends is a **canonical subset** of Janet: a word first, then integers, strings (escapes `\"` `\\`
`\n` `\t` `\r` `\xNN` only), keywords, `true`, `false`, `nil`, and vectors at most three deep. The Applications floppy
has a parser for it in C under `System/` (`wire.h`, `wire.c`, 1 KB), for a system of your own without Janet. Colours
are dye names (`:white`, `:orange`, `:magenta`, `:light-blue`, `:yellow`, `:lime`, `:pink`, `:gray`, `:light-gray`,
`:cyan`, `:purple`, `:blue`, `:brown`, `:green`, `:red`, `:black`).

**After every reset** the first message waiting is the screen's hello: `(wire 2 :modes [[80 25] [120 40]] :pens [...]
:max-message 65536 :max-event 256 :max-submit 8192 :max-save 40960 :max-windows 32 :max-elements 256 :max-pixmaps 256
:pixmap [256 128] :keys [...])`. A message the screen refuses is answered `(error verb w id "why")` (`id` is −1 for a message without one); taking
away what isn't there is no error.

## The screen and its windows

The screen is 80 by 25 character cells until the computer sends another size. Row 0 is the menu bar: the system menu "Dynamo" (drawn by the screen itself:
the windows, to bring one back), then the active window's menus, the screen's title and a clock. Below it is the
desk, and windows over it, numbered 1 to 255 (the machine keeps window 0, Kernel, for what it prints at
`0x10002000`). `w` below is a window and `id` an element (0 to 65535).

A window has a content area of `cw` by `ch` cells at `(x, y)`. Around it is a frame of one cell: the title row above
with the close box at its left end and the minimise and depth boxes at its right, and the size handle at the bottom
right corner. Flags choose which it has: `:close`, `:iconify`, `:depth`, `:size`, `:drag` (the usual five),
`:borderless` (no frame), `:backdrop` (the desk itself: no frame, filling it, behind everything, its icons on the
desk's picture) and `:full` (filling the desk). A minimised window waits as an icon on the desk's bottom row.

**Players move windows, not programs.** Once a window is open its place and size belong to the operator. Their
screen moves, sizes, raises and activates windows at once, then reports it. When the screen fits a window
differently from what the program asked (too big for the screen, or a smaller mode), the program hears `moved`
too. A program's `place` ends a drag in progress.

Each element's position is in the window's content. A negative `x` or `y` counts from the right or bottom edge (`-1`:
the last row). A width or height of `:fill`, or `[:fill n]`, reaches the window's edge, less `n` cells, so a window a
player resizes lays itself out again. Resending an element with the same `id` updates it in place; changing its kind
replaces it. Elements draw in creation order, so create backgrounds first.

**Pictures** (pixmaps) are up to 256 by 128 dots in up to 36 colours, numbered 1 to 4095 for the whole screen, 256
at most and 32 of the largest size in dots all told. A palette entry is a dye or `"#rrggbb"`; the data has one character a dot, `0` to `9` then `a` to `z` into
the palette, `.` for clear, and must be exactly `pw` × `ph` long (else the picture is ignored). A picture stretches
over the cells it is given.

## What the computer sends

| message | does |
|---|---|
| `(screen w h)`, `(reset w h)` | sets screen size (`20` to `200` by `8` to `100`; the Janet ROM uses `80 × 25` and `120 × 40`), keeping windows and shrinking them if they must; `reset` instead closes every window and forgets the title and pictures |
| `(title "text")` | the screen bar's title |
| `(pens "Amber")` | the pen set for the desk, the bar, window titles, buttons and requesters: `"Grid Blue"` (the start), `"Amber"` or `"Paper"`; window contents keep their colours |
| `(clock 12)`, `(clock 24)` | the menu bar's clock in 12 or 24 hours (24 at the start) |
| `(window w x y cw ch "title" [flags])` | opens a window. Sent again for an open window, it changes only the title and flags |
| `(place w x y cw ch)` | moves or resizes a window on purpose (it wins over a drag in progress) |
| `(unwindow w)`, `(front w)`, `(back w)`, `(activate w)` | closes, raises, lowers, or gives it the keyboard |
| `(minimize w)`, `(restore w)`, `(window-icon w pic)` | minimises it to an icon, brings it back; the picture its icon shows |
| `(pixmap pic pw ph [palette] "data")`, `(unpixmap pic)` | makes a picture, or forgets it |
| `(backdrop pic)` | the desk's picture (`0`: none) |
| `(image w id x y cw ch pic)` | a picture stretched over cells |
| `(icon w id x y "label" pic)` | an icon (a picture of 4 by 3 cells over its label), as on the desk: a double-click sends `open` |
| `(menus w [["Project" ["Open" "o"] nil ["Save" "s" :save 4]]])` | its menus (`nil`: a line between items; `"o"`: Alt+O picks it). A third word is an **action** the screen does before sending the pick, on the editor named by the fourth: `:save` (save first), `:save-as` (send a `stash`), `:find`, `:find-next`, `:go-to-line`, `:name` (the keys go to the line asking a name). The label can be anything, in any language |
| `(enable w "Project" "Open" false)` | greys a menu item out, or back with `true` |
| `(ask w id "title" "body" ["OK" "Cancel"] :fault)`, `(unask w)` | a requester over the window, which takes nothing else until answered (`:fault`, optional: red, for a crash); and its removal |
| `(clear w)`, `(remove w id)` | empties a window, or removes an element |
| `(box w id x y cw ch colour)` | filled rectangle |
| `(text w id x y colour "text" bg)` | line of text (`bg` optional) |
| `(log w id x y cw ch)`, `(append w id colour "text")` | scrolling log (keeps last 1,000 lines, 128 K characters, lines of 1,000) and appended text (may include newlines); 32 logs per screen |
| `(button w id x y cw "label")` | clickable button |
| `(list w id x y cw ch ["row" ...] chosen)` | scrollable clickable rows; `chosen` (optional) shows a row inverted |
| `(line w id x y cw "prompt")` | text input line |
| `(busy w id seq true)`, `(busy w id seq false)` | marks submitted line `seq` as accepted/running or complete |
| `(editor w id x y cw ch :janet path rev "text")` | text editor (`:plain` for uncoloured) holding revision `rev` (any string). Add `:whole true` after the text and saves bring the whole text instead of hunks |
| `(saved w id seq rev)`, `(conflict w id seq rev "text")` | save reply, for the operator: new revision, or refusal with current contents. A refused save stays refused: the player keeps their text (Save As writes it elsewhere) |
| `(raw w id x y cw ch)` | keyboard/mouse capture area once clicked (or when its window has no input line) |
| `(dict w ["name" ...])` | names Tab may complete in window `w` (`0` = all windows) |

## What the screen sends

| message | when |
|---|---|
| `(wire 2 ...)` | the hello, first after every reset (above) |
| `(operator true "name")`, `(operator false "")` | someone took the screen, or nobody has it open now |
| `(error verb w id "why")` | a message the screen refused (a few a moment at most) |
| `(moved w x y cw ch)` | the operator let go of a window they dragged or resized, or the screen fitted it |
| `(active w)`, `(lowered w)` | a window clicked, which raises it and gives it the keyboard; a window lowered by its depth box |
| `(minimized w)`, `(restored w)` | a window minimised by its box, or brought back from its icon or the system menu |
| `(open w id)` | an icon double-clicked |
| `(closed w)` | its close box. Closing is the program's choice: send `unwindow` |
| `(pick w "Project" "Open")` | a menu item, from the menus or its Alt key (`(pick 0 "Dynamo" "About Dynamo")`: the system menu's) |
| `(answer w id i)` | a requester's button `i` (0-based) |
| `(submit w id seq "text")` | Enter on an input line; `seq` increments, and the line displays grey until `busy` arrives |
| `(press w id)`, `(select w id row)` | button clicked, or list row clicked (0-based) |
| `(save w id seq rev [[start deleted ["line" ...]] ...])` | Ctrl+S in an editor: at 0-based line `start` of `rev`, replace `deleted` lines with the new lines (or the whole text, for an editor with `:whole true`); reply with `saved` or `conflict` |
| `(stash w id seq rev [[start deleted ["line" ...]] ...])` | as `save`, but nothing is written: the editor's text for the program to keep (Ed's Save As), sent before the `pick` |
| `(key w id "key" mods)`, `(keyup w id "key" mods)`, `(click w id x y)` | in a raw area: character or key name (the hello's `:keys`, a letter with Ctrl or Alt) with `mods` (Shift `1` + Ctrl `2` + Alt `4`); a named key or letter released; or click cell offset from corner |
| `(break w)` | Ctrl+C in window `w` (also raises the Break interrupt) |

## Limits

* **Computer → screen:** up to **64 K characters** per message.
* **Screen → computer:** up to **256 characters** per message (submitted line up to **8 K**, editor save up to **40 K**), at most **20 messages per tick**. Every one is checked against what the screen shows before the program gets it (the menu item is there and not greyed out, the requester is open, the row exists).
* **Input waiting** for a program: up to **256 KB**.
* **Screen capacity:** up to **32 windows**, **256 pictures**, and **256 elements per window**.
* Screen state, windows where the operator left them, persists across openings and world saves, so the next operator sees it all.

---

[The Computer](computer.md) · [The Janet library](janet.md) · [Reference index](../reference.md) · [Back to the contents](../index.md)
