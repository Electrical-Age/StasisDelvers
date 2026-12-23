---
navigation:
  title: Janet on the Computer
  parent: reference.md
  position: 12
  icon: eln:janet_rom_chip
item_ids:
  - eln:janet_rom_chip
---

# Janet on the Computer

The Janet ROM runs [Janet 1.41](https://janet-lang.org), a small Lisp, with this library on top. Standard Janet code works here; there are no network, thread, or operating-system calls, but floppy files work normally.

## Tasks

A program is a set of cooperative tasks. While every task waits, the computer idles.

| call | does |
|---|---|
| `(spawn f & args)` | runs `(f ;args)` as its own task |
| `(sleep s)` | waits `s` seconds of computer time (other tasks run meanwhile) |
| `(now)`, `(ticks)` | computer clock in seconds or ticks (20 per second while running) |
| `(world-time)` | the world's time: `{:day :hour :minute :ticks}`, as the menu bar shows it; it jumps when players sleep |
| `(run-file path)` | runs a file's forms in this task in a fresh environment, as at start-up |
| `(load path)` | runs a file's forms in this task's environment so definitions persist |
| `(getline &opt prompt)` | waits for a line typed in this task's window (a program's window gets an input line at its bottom meanwhile) |
| `(alarm & msg)` | prints `ALARM: …` in red |

Each form entered in the Shell runs as its own task, so `(sleep 10)` does not block other tasks. Ctrl+C stops it.

## Processes

A process is a program with its own window, environment, and tasks. `startup.janet` runs as one.

| call | does |
|---|---|
| `(proc/start name f & args)` | starts `(f ;args)` as a new process in its own window; returns the window |
| `(proc/list)` | lists processes as `[window name tasks]` |
| `(proc/stop t)` | stops every task of the process in window `t` (same as Ctrl+C) |
| `(proc/close t)` | stops the process and closes its window (same as its close box) |
| `(proc/tab)` | window of the current task's process (`nil` at the Shell) |
| `(proc/env t)` | process environment (`((proc/env t) 'x)` looks up `x`) |
| `(proc/new-window name &opt geometry)` | empty window with its own process for custom UI drawing (`proc/new-tab` is its old name) |
| `(proc/start-window name geometry f & args)` | as `proc/start`, in a window of that geometry: `[x y cw ch title flags]` |
| `(spawn-in env f & args)` | spawns a task in another environment |
| `(edit path)`, `(files &opt dir)`, `(probe)` | opens the editor, file list, or Probe, the debugger |

## Drawing your own screen

A process can fill its window with text, boxes, buttons, lists, input lines, and raw keyboard/mouse areas (see [Wire](screen-protocol.md)). Positions and sizes are in character cells, inside the window. `proc/start` opens a window of 60 × 16; `(ui/size t)` is a window's current size, as the player left it. The screen is `ui/screen-width` × `ui/screen-height` cells (`80 × 25` at start-up), and a window's inside can be at most `ui/width` × `ui/height` (`78 × 22`). `(ui/mode 120 40)` switches the screen to `120 × 40` (and these to `118 × 37`), `(ui/mode 80 25)` back; `ui/modes` lists the two. A negative position counts from the right or bottom edge, and `:fill` as a size reaches the edge, so the layout follows a window the player resizes. `t` is the window, `id` is a numeric element ID (redrawing with the same `id` updates it in place), and colours are dye names such as `:lime`.

| call | does |
|---|---|
| `(ui/text t id x y colour s &opt bg)` | a line of text |
| `(ui/box t id x y w h colour)` | a filled rectangle |
| `(ui/log t id x y w h)`, `(ui/append t id colour s)` | a scrolling log, and appending a line to it |
| `(ui/output env t id)` | routes printed output from `env` into log `id` |
| `(ui/button t id x y w label f)` | a button; clicking runs `(f)` as a task |
| `(ui/list t id x y w h items f &opt chosen)` | scrollable rows; clicking runs `(f index)`; row `chosen` shows inverted |
| `(ui/line t id x y w prompt f)` | an input line; Enter runs `(f text seq)` |
| `(ui/raw t id x y w h on-key &opt on-click on-keyup)` | raw input area once clicked: `(on-key key mods)`, `(on-click x y)`, `(on-keyup key mods)` when a named key or letter is released |
| `(ui/remove t id)`, `(ui/clear t)` | removes one element, or all elements in window `t` |
| `(ui/window t x y cw ch title &opt flags)` | opens window `t` (1 to 255); flags default to `ui/standard`, `[:close :iconify :depth :size :drag]`; also `:borderless`, `:backdrop`, `:full` (see [Wire](screen-protocol.md)) |
| `(ui/place t x y cw ch)`, `(ui/size t)` | moves or resizes it on purpose; its current content size |
| `(ui/focus t)`, `(ui/front t)`, `(ui/back t)`, `(ui/unwindow t)` | gives it the keyboard, raises, lowers, closes it |
| `(ui/menus t menus f)`, `(ui/enable t menu item on)` | its menus on the screen bar: `(f menu item)` for a pick; an item's third word is an action for an editor (Wire's `:save`, `:find`, ...) |
| `(ui/wire)`, `(ui/operator)`, `(ui/errors)` | the screen's hello (its modes, pens, limits, key names); the name of the player operating the computer, or `nil`; the screen's last refusals |
| `(ui/ask t id title body buttons f)` | a requester: `(f i)` with the button's index |
| `(ui/on-close t f)`, `(ui/on-move t f)` | `(f)` for its close box (otherwise it ends its process); `(f cw ch)` when a player moves or resizes it |
| `(ui/title s)` | the screen's title on the menu bar |
| `(ui/pens name)`, `(ui/clock hours)` | draws the desk, the bar and the window frames with a pen set (one of `ui/pen-sets`); the menu bar's clock in 24 or 12 hours |
| `(ui/minimize t)`, `(ui/restore t)` | minimises it to an icon on the desk, or brings it back |
| `(ui/pixmap pic p)`, `(pix/load path)` | makes picture `pic` (1 to 4095, at most 256 on a screen) from `{:w :h :palette :data}`; reads one from a `.pix` file |
| `(ui/image t id x y cw ch pic)`, `(ui/icon t pic)` | a picture over cells; the picture of its icon when minimised |
| `(ui/desk-icon t id x y label pic f)`, `(ui/backdrop pic)` | an icon, as on the desk (a double-click runs `(f)`); the desk's picture (`0`: none) |
| `(ui/tab t title)`, `(ui/untab t)` | old names: a window as big as the screen allows, and `ui/unwindow` |
| `(ui/send verb & args)`, `(ui/busy t id seq on)`, `(ui/dict t names)` | sends any [Wire](screen-protocol.md) message; a line's busy mark; names Tab completes in window `t` (`0`: every window) |
| `(app/launch dir)`, `(app/list drive)`, `(app/dir)`, `(app/name dir)` | starts the application in `dir` (`"A:/Calculator.app/"`, one of each); those on `:a`, `:b` or `:ram`; this program's own directory; `"Calculator"` |

Elements draw in creation order. Raw area keys are typed characters or `"enter"`, `"backspace"`, `"tab"`, `"delete"`, `"left"`, `"right"`, `"up"`, `"down"`, `"home"`, `"end"`, `"pageup"`, `"pagedown"`, `"insert"`, `"f1"`–`"f12"`, or a letter with Ctrl/Alt held. `mods` adds `1` for Shift, `2` for Ctrl, and `4` for Alt; it is `0` for a typed character (Shift is in the character).

`# a counter`\
`(var n 0)`\
`(defn show [t]`\
`  (ui/text t 2 2 1`\
`   :yellow (string`\
`    "count: " n)))`

`(defn up [t]`\
`  (++ n) (show t))`\
`(defn down [t]`\
`  (-- n) (show t))`

`(defn counter []`\
`  (def t (proc/tab))`\
`  (ui/clear t)`\
`  (ui/button t 3 2 3`\
`   5 "+1" |(up t))`\
`  (ui/button t 4 8 3`\
`   5 "-1" |(down t))`\
`  (show t))`

`(proc/start "counter"`\
`  counter)`

Type each form in the Shell, or save them in a file and choose **Run** in Ed's **Project** menu.

## The bus

Addresses: `0` broadcast, `17` to `255` devices. Colour channels are `:white` … `:black`, or `0` to `15` (`bus/colours` lists them; `bus/types` maps packet type numbers to their names).

| call | does |
|---|---|
| `(bus/send target type index value)` | sends from this computer's address (`type`: `:signal`, `:press`, `:power`, `:write`, `:read`, `:reply`, `:fault`, `:arrive`, `:data`, or a number) |
| `(bus/raw-send target source type index value)` | sends with an explicit source address |
| `(bus/level ch)` | colour channel level (`0..1`) |
| `(bus/set ch level)` | sets a colour channel until overwritten |
| `(bus/wait &opt pred timeout)` | waits for a packet matching `pred`, or `nil` after `timeout` seconds |
| `(bus/on type f)` | runs `(f packet)` as a task for matching packets until the process stops |
| `(bus/on-press address f)` | runs `(f index)` whenever the button at `address` is pressed |
| `(bus/tap)` | listens in on the whole bus: `[packets lost]`, every packet since the last call whoever it was for. Call it at least every 2 seconds; it stops listening by itself |
| `(bus/handlers-clear)` | removes all `bus/on` handlers |
| `(bus/address)` | this computer's address and whether it is connected to a bus |
| `(bus/name)` | the name this computer gives on the bus (the station name in Prefs), or `nil` |

Packets are structs: `{:target :source :type :index :value}`. A computer can send at most 16 packets per tick.

Computers exchange `:data` packets carrying a user-chosen `index` and up to 64 bytes (`(bus/send 42 :data 1 "hello")`, or target `0` to broadcast). Devices ignore `:data` packets.

## Devices

| call | does |
|---|---|
| `(light/set address level)` | sets a light or button lamp brightness (`0..1`) |
| `(device/write address reg value)` | writes a device register |
| `(device/read address reg)` | reads a device register (errors if no reply within 1 s) |
| `(drive/move address height &opt timeout)` | moves a Linear Servo Drive to `height` and waits (errors on fault or after `timeout` s, default 60) |
| `(drive/position address)`, `(drive/state address)` | car height, and `:idle`, `:in-position`, `:moving`, or `:fault` (`:unknown` for any other value; `drive/states` maps them) |

## Floppies

`slurp`, `spit`, `file/open`, and `import` work on paths like `a:/main.janet` and `b:/lib/util.janet`. `(import a:/lib/util)` loads `a:/lib/util.janet` under `util/…`; pass `:fresh true` to reload after edits. Disks are FAT12 (1.44 MB).

`ram:/` is a third drive, `:ram`: a 192 KB ramdisk, empty at start-up and gone at a reset or power off. It needs no
formatting.

| call | does |
|---|---|
| `(disk/format drive &opt label)` | formats `:a`, `:b` or `:ram`, erasing its contents (label up to 11 characters) |
| `(disk/list &opt path)` | lists entries in a directory (a path, or `:a`, `:b`, `:ram`; default `a:/`; directories end in `/`) |
| `(disk/present? drive)` | whether the drive holds a readable disk (`:ram` always does) |
| `(disk/label drive)`, `(disk/free drive)` | volume label and free bytes |
| `(disk/delete path)`, `(disk/rename from to)`, `(disk/mkdir path)`, `(disk/exists? path)` | file and directory management |

## A small program

`# a:/startup.janet:`\
`# button 30 toggles`\
`# lamp 31`\
`(var on false)`

`(defn toggle [_]`\
`  (set on (not on))`\
`  (light/set 31`\
`    (if on 1 0)))`\
`(bus/on-press 30`\
`  toggle)`

`# keep its task alive`\
`(forever (sleep 60))`

For bare-metal booting with the **Floppy Boot** ROM, see [Your own system](computer.md#your-own-system).

---

[The Computer](computer.md) · [Wire, the Window Protocol](screen-protocol.md) · [Reference index](../reference.md) · [Back to the contents](../index.md)
