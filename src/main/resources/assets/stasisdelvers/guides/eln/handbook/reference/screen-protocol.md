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

This is **Wire 2**. A computer has **one operator**: the first player to open its screen. Only the operator's
clicks and keys reach the computer. Anyone else who opens it, and everyone who can see the monitor, watches a picture
of the screen.

## The channel

The screen's channel is a device at 0x10007000:

| register | does |
|---|---|
| `+0`, `+4` | send a byte; read one (−1: none) |
| `+8` | status: 1 input waiting, 2 room to send |
| `+0xC` | interrupt enables (the same bits) |
| `+0x10`, `+0x14`, `+0x18` | **block send**: the address of your bytes, their count, then write anything to `+0x18`. The screen takes them in one go; `+0x14` then reads how many it took (fewer when its buffer was full: send the rest later) |
| `+0x20`, `+0x24`, `+0x28`, `+0x2C` | **block read**: where to put waiting input, how much room there is, write anything to `+0x28`; `+0x2C` reads how many bytes it wrote |

Both ways it carries **one message per line**: a Janet form such as `(text 2 5 0 0 :lime "Hello")`, ended by a
newline. A byte sent with no room is lost together with the rest of its message, never fused into the next one.

What the screen sends is a **canonical subset** of Janet: a word first, then integers, strings (escapes `\"` `\\`
`\n` `\t` `\r` `\xNN` only), keywords, `true`, `false`, `nil`, and vectors at most three deep. The Applications floppy
has a parser for it in C under `System/` (`wire.h`, `wire.c`, 1 KB), for a system of your own without Janet.
Strings use Janet's escapes. Colours are dye names (`:white`,
`:orange`, `:magenta`, `:light-blue`, `:yellow`, `:lime`, `:pink`, `:gray`, `:light-gray`, `:cyan`, `:purple`,
`:blue`, `:brown`, `:green`, `:red`, `:black`).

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
player sizes lays itself out again on their own screen. Sending an element again with the same `id` changes it in
place; a different kind replaces it. Elements are drawn in the order they were first made, so make backgrounds first.

**Pictures** (pixmaps) are up to 256 by 128 dots in up to 36 colours, numbered 1 to 4095 for the whole screen, 256
at most and 32 of the largest size in dots all told. A palette entry is a dye or `"#rrggbb"`; the data has one character a dot, `0` to `9` then `a` to `z` into
the palette, `.` for clear, and must be exactly `pw` × `ph` long (else the picture is ignored). A picture stretches
over the cells it is given.

## What the computer sends

| message | does |
|---|---|
| `(screen w h)`, `(reset w h)` | the screen's size (20 to 200 by 8 to 100; the Janet ROM uses 80 by 25 and 120 by 40), windows kept and made smaller if they must be; `reset` instead closes every window and forgets the title and pictures |
| `(title "text")` | the screen bar's title |
| `(pens "Amber")` | the pen set for the desk, the bar, window titles, buttons and requesters: `"Grid Blue"` (the start), `"Amber"` or `"Paper"`; window contents keep their colours |
| `(clock 12)`, `(clock 24)` | the menu bar's clock in 12 or 24 hours (24 at the start) |
| `(window w x y cw ch "title" [flags])` | opens a window. Sent again for an open window, it changes only the title and flags |
| `(place w x y cw ch)` | moves or sizes a window on purpose (it wins over a drag in progress) |
| `(unwindow w)`, `(front w)`, `(back w)`, `(activate w)` | closes, raises, lowers, or gives it the keyboard |
| `(minimize w)`, `(restore w)`, `(window-icon w pic)` | minimises it to an icon, brings it back; the picture its icon shows |
| `(pixmap pic pw ph [palette] "data")`, `(unpixmap pic)` | makes a picture, or forgets it |
| `(backdrop pic)` | the desk's picture (0: none) |
| `(image w id x y cw ch pic)` | a picture stretched over cells |
| `(icon w id x y "label" pic)` | an icon (a picture of 4 by 3 cells over its label), as on the desk: a double-click sends `open` |
| `(menus w [["Project" ["Open" "o"] nil ["Save" "s" :save 4]]])` | its menus (`nil`: a line between items; `"o"`: Alt+O picks it). A third word is an **action** the screen does before sending the pick, on the editor named by the fourth: `:save` (save first), `:save-as` (send a `stash`), `:find`, `:find-next`, `:go-to-line`, `:name` (the keys go to the line asking a name). The label can be anything, in any language |
| `(enable w "Project" "Open" false)` | greys a menu item out, or back with `true` |
| `(ask w id "title" "body" ["OK" "Cancel"])`, `(unask w)` | a requester over the window, which takes nothing else until answered; and its removal |
| `(clear w)`, `(remove w id)` | empties a window, or removes an element |
| `(box w id x y cw ch colour)` | a filled rectangle |
| `(text w id x y colour "text" bg)` | a line of text (`bg` is optional) |
| `(log w id x y cw ch)`, `(append w id colour "text")` | a log keeping its last 1000 lines (128 K characters, lines of 1000), and text added to it (it may hold newlines); 32 logs a screen |
| `(button w id x y cw "label")` | a button |
| `(list w id x y cw ch ["row" ...] chosen)` | rows of text the player can scroll and click; `chosen` (optional) shows a row inverted |
| `(line w id x y cw "prompt")` | a line the player types in, on their own client |
| `(busy w id seq true)`, `(busy w id seq false)` | a line's submission `seq` is taken and running, or done |
| `(editor w id x y cw ch :janet path rev "text")` | a text editor (`:plain` for no colours) holding a file at revision `rev` (any string). Add `:whole true` after the text and saves bring the whole text instead of hunks |
| `(saved w id seq rev)`, `(conflict w id seq rev "text")` | the answer to a save, for the operator: the new revision, or a refusal with the file as it is now. A refused save stays refused: the player keeps their text (Save As writes it elsewhere) |
| `(raw w id x y cw ch)` | an area that takes the keyboard once clicked (or when its window has no line) |
| `(dict w ["name" ...])` | names Tab may complete in window `w` (0: every window) |

## What the screen and the player send

| message | when |
|---|---|
| `(wire 2 ...)` | the hello, first after every reset (above) |
| `(operator true "name")`, `(operator false "")` | someone took the screen, or nobody has it open now |
| `(error verb w id "why")` | a message the screen refused (a few a moment at most) |
| `(moved w x y cw ch)` | the operator let go of a window they dragged or sized, or the screen fitted it |
| `(active w)`, `(lowered w)` | a window clicked, which raises it and gives it the keyboard; a window lowered by its depth box. The screen also takes `(raised w)`, though the game's own client never sends it |
| `(minimized w)`, `(restored w)` | a window minimised by its box, or brought back from its icon or the system menu |
| `(open w id)` | an icon double-clicked |
| `(closed w)` | its close box. Closing is the program's choice: send `unwindow` |
| `(pick w "Project" "Open")` | a menu item, from the menus or its Alt key (`(pick 0 "Dynamo" "About Dynamo")`: the system menu's) |
| `(answer w id i)` | a requester's button `i` (from 0) |
| `(submit w id seq "text")` | Enter on a line. `seq` counts up; the line shows the text grey until a `busy` for it comes |
| `(press w id)`, `(select w id row)` | a button clicked, a list's row clicked (from 0) |
| `(save w id seq rev [[start deleted ["line" ...]] ...])` | Ctrl+S in an editor: at line `start` (from 0) of revision `rev`, `deleted` lines replaced by the new ones (or the whole text, for an editor with `:whole true`). Answer with `saved` or `conflict` |
| `(stash w id seq rev [[start deleted ["line" ...]] ...])` | as `save`, but nothing is written: the editor's text for the program to keep (Ed's Save As), sent before the `pick` |
| `(key w id "key" mods)`, `(keyup w id "key" mods)`, `(click w id x y)` | in a raw area: a character or a key's name (the hello's `:keys`, a letter with Ctrl or Alt), and Shift 1 + Ctrl 2 + Alt 4; a named key or letter let go; a click in cells from its corner |
| `(break w)` | Ctrl+C in window `w`. The Break interrupt is raised as well |

## Limits

A message is at most 64 K characters. A player's message is at most 256 characters (a submitted line 8 K, a save
40 K), and at most 20 a tick; every one is checked against what the screen shows before the program gets it (the
menu item is there and not greyed out, the requester is open, the row exists). Input waiting for a program is at most
256 KB. A screen has at most 32 windows and 256 pictures, and a window 256 elements. The server keeps what the screen
shows, windows where the operator left them, so the next operator sees it all, and it is saved with the world.

[The Computer](computer.md) · [The Janet library](janet.md) · [Back to the reference](../reference.md)
