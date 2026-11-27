---
navigation:
  title: Janet on the Computer
  parent: reference.md
  position: 8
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
| `(run-file path)` | runs a file's forms in this task in a fresh environment, as at start-up |
| `(load path)` | runs a file's forms in this task's environment so definitions persist |
| `(getline &opt prompt)` | waits for a line typed on this task's tab |
| `(alarm & msg)` | prints `ALARM: …` in red |

Each form entered at the REPL runs as its own task, so `(sleep 10)` does not block other tasks. Ctrl+C stops it.

## Processes

A process is a program with its own tab, environment, and tasks. `startup.janet` runs as one.

| call | does |
|---|---|
| `(proc/start name f & args)` | starts `(f ;args)` as a new process in its own tab; returns the tab |
| `(proc/list)` | lists processes as `[tab name tasks]` |
| `(proc/stop t)` | stops every task of the process in tab `t` (same as Ctrl+C) |
| `(proc/close t)` | stops the process and removes its tab (same as right-clicking the tab) |
| `(proc/tab)` | tab of the current task's process |
| `(proc/env t)` | process environment (`((proc/env t) 'x)` looks up `x`) |
| `(proc/new-tab name)` | empty tab with its own process for custom UI drawing |
| `(spawn-in env f & args)` | spawns a task in another environment |
| `(edit path)`, `(files &opt dir)`, `(inspect)` | opens the editor, file list, or inspector tab |

## Drawing your own screen

A process can fill its tab with text, boxes, buttons, lists, input lines, and raw keyboard/mouse areas. Positions and sizes are in character cells (`52 × 17` default). `t` is the tab, `id` is a numeric element ID (redrawing with the same `id` updates it in place), and colours are dye names such as `:lime`.

| call | does |
|---|---|
| `(ui/text t id x y colour s &opt bg)` | a line of text |
| `(ui/box t id x y w h colour)` | a filled rectangle |
| `(ui/log t id x y w h)`, `(ui/append t id colour s)` | a scrolling log, and appending a line to it |
| `(ui/output env t id)` | routes printed output from `env` into log `id` |
| `(ui/button t id x y w label f)` | a button; clicking runs `(f)` as a task |
| `(ui/list t id x y w h items f)` | scrollable rows; clicking runs `(f index)` |
| `(ui/line t id x y w prompt f)` | an input line; Enter runs `(f text seq)` |
| `(ui/raw t id x y w h on-key &opt on-click)` | raw input area once clicked: `(on-key key mods)`, `(on-click x y)` |
| `(ui/remove t id)`, `(ui/clear t)` | removes one element, or all elements in tab `t` |
| `(ui/tab t title)`, `(ui/focus t)` | renames a tab, or brings it forward |

Elements draw in creation order. Raw area keys are typed characters or `"enter"`, `"backspace"`, `"tab"`, `"delete"`, `"left"`, `"right"`, `"up"`, `"down"`, `"home"`, `"end"`, `"pageup"`, `"pagedown"`, `"insert"`, `"f1"`–`"f12"`, or a letter with Ctrl/Alt held. `mods` adds `1` for Shift, `2` for Ctrl, and `4` for Alt.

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

Type each form at the REPL, or save them in a file and click **Run**.

## The bus

Addresses: `0` broadcast, `17` to `255` devices. Colour channels are `:white` … `:black`, or `0` to `15`.

| call | does |
|---|---|
| `(bus/send target type index value)` | sends from this computer's address (`type`: `:signal`, `:press`, `:power`, `:write`, `:read`, `:reply`, `:fault`, `:arrive`, `:data`, or a number) |
| `(bus/raw-send target source type index value)` | sends with an explicit source address |
| `(bus/level ch)` | colour channel level (`0..1`) |
| `(bus/set ch level)` | sets a colour channel until overwritten |
| `(bus/wait &opt pred timeout)` | waits for a packet matching `pred`, or `nil` after `timeout` seconds |
| `(bus/on type f)` | runs `(f packet)` as a task for matching packets until the process stops |
| `(bus/on-press address f)` | runs `(f index)` whenever the button at `address` is pressed |
| `(bus/handlers-clear)` | removes all `bus/on` handlers |
| `(bus/address)` | this computer's address and whether it is connected to a bus |

Packets are structs: `{:target :source :type :index :value}`. A computer can send at most 16 packets per tick.

Computers exchange `:data` packets carrying a user-chosen `index` and up to 64 bytes (`(bus/send 42 :data 1 "hello")`, or target `0` to broadcast). Devices ignore `:data` packets.

## Devices

| call | does |
|---|---|
| `(light/set address level)` | sets a light or button lamp brightness (`0..1`) |
| `(device/write address reg value)` | writes a device register |
| `(device/read address reg)` | reads a device register (errors if no reply within 1 s) |
| `(drive/move address height &opt timeout)` | moves a Linear Servo Drive to `height` and waits (errors on fault or after `timeout` s, default 60) |
| `(drive/position address)`, `(drive/state address)` | car height, and `:idle`, `:in-position`, `:moving`, or `:fault` |

## Floppies

`slurp`, `spit`, `file/open`, and `import` work on paths like `a:/main.janet` and `b:/lib/util.janet`. `(import a:/lib/util)` loads `a:/lib/util.janet` under `util/…`; pass `:fresh true` to reload after edits. Disks are FAT12 (1.44 MB).

| call | does |
|---|---|
| `(disk/format drive &opt label)` | formats `:a` or `:b`, erasing its contents |
| `(disk/list &opt path)` | lists entries in a directory (default `a:/`; directories end in `/`) |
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

[The Computer](computer.md) · [The Screen Protocol](screen-protocol.md) · [Reference index](../reference.md) · [Back to the contents](../index.md)
