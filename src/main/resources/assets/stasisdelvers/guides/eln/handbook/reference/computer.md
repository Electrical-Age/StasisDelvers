---
navigation:
  title: The Computer
  parent: reference.md
  position: 11
  icon: eln:computer
item_ids:
  - eln:computer
  - eln:ram_chip
  - eln:boot_rom_chip
  - eln:floppy_disk
  - eln:elevator_disk
  - eln:applications_disk
---

# The Computer

A RISC-V machine in a cabinet: eight chip slots, two floppy drives, a terminal screen, and a violet RS485 bus pin.

## Setting it up

* **Power:** 48 V on the back. Draws 2 W idle and up to 60 W under load. On a brownout it **pauses**, keeping its RAM intact, and resumes when power returns.
* **Bus pin:** On the floor edge of the right flank, at its right end (as you face that flank), matching the Linear Servo Drive. Set an address (`17` to `255`) in its screen for outgoing packets.
* **Chips:** Slot 1 holds the boot ROM; RAM chips go in the slots after it.
  * **ROM Chip: Janet** needs RAM chips in slots 2 and 3 at least (2 MB). More slots add more RAM.
  * **ROM Chip: Floppy Boot** loads drive A's first sector into slot 2's RAM and executes it (see [Your own system](#your-own-system) below).
  * Swapping a chip restarts the computer. RAM is volatile: removing a chip clears it.
* **Floppy disks:** Fit in drives A and B. Format a blank disk before use with `(disk/format :a "LABEL")`. Right-click a floppy in hand to toggle its write-protect tab; rename it on an anvil to label it.

**Front run lamp:** bright green while working, dim green while waiting, red when halted, dark when off.

## The screen

The computer drives its screen through short messages (see [Wire, the Window Protocol](screen-protocol.md)). It
starts at 80 by 25 characters: the menu bar on top, and windows on a desk below. `(ui/mode 120 40)` in the Shell
switches it to 120 by 40, and `(ui/mode 80 25)` back; open windows stay, shrunk if they must be.

Drag a window by its title row, size it from its bottom right corner, and click it to bring it forward. In its title
row, the box at the left closes it, the box at the right sends it to the back, and the one beside that minimises it to
an icon on the desk (double-click the icon to bring it back).

The menu bar shows the menus of the window you last clicked. Click a menu's name to open it, then click an item (or
press on the name, drag to the item and let go). An item marked Alt-K is also picked by Alt and that letter, without
opening the menu. Escape closes an open menu. The first menu, **Dynamo**, lists every window, minimised ones in
brackets: pick one to bring it back. Its **About Dynamo** names the system.

One player at a time operates a computer: the first to open its screen. Anyone else who opens it, and everyone near
the monitor, watches.

With the Janet ROM:

* **Shell:** Type a Janet form and press Enter. Your line shows grey until accepted. Up/Down recall history, Tab completes names (press again to list choices), mouse wheel scrolls, Ctrl+A / Ctrl+E jump to line ends, and Ctrl+Shift+C copies. A line that starts with one of the Shell's **commands** runs it instead: `dir [path]`, `cd path` (`cd ..` goes up, `cd B:` changes drive), `type file`, `copy from to`, `delete file`, `rename from to`, `makedir name`, `ed file`, `run file`, `format drive [label]` (it asks first) and `help`. Paths start from the Shell's current directory, `A:/` at first; put a name with spaces in double quotes. A line starting with `(` is always Janet. `(shell/new)`, or the desk's Shell icon while the Shell is up, opens another Shell with its own definitions and current directory.
* **Kernel:** Low-level boot and crash output. It appears as an icon on the desk the first time there is something to show: double-click it to read. It has no close box.
* **Program windows:** One window per running process showing its output. Its close box ends that process.
* **Ed, the editor:** `(edit "a:/main.janet")` (or `ed file` in the Shell) opens a file, with syntax highlighting for a `.janet` file. Ctrl+S saves (if the file changed on disk since opening, the first Ctrl+S warns and a second overwrites). Ctrl+F opens a find bar under the text (Enter finds the next, Esc closes the bar) and Ctrl+G goes to a line. Its menus: **Project** (New, Open, Save, Save As, Run, Close: Run and Close save first, and Save As writes your text under the new name and leaves the old file as it was) and **Edit** (Find, Find next with Alt+G, Go to line). Files over 32 KB can't be opened in it. `(files)` lists a floppy's files; click one to edit.
* **Probe, the debugger:** `(probe)`, or **Probe** in the desk's Desk menu. It lists programs and their tasks; pick a task to see its source with `>` at the line it has reached, the calls that led there, and their variables (click a list or table to look inside). Click a line to set or clear a breakpoint, marked `*`. A task that reaches one stops there while everything else runs on (the program's other tasks pass that line meanwhile). Some code can't be stopped: the filter given to `bus/on` or `bus/wait`, a function that a built-in like `string/replace` calls, and a file being imported. **Step** runs to the next line, going into calls; **Over** skips over them; **Out** runs until this call is done; **Continue** runs on. In its menu, **Shell here** opens a Shell inside that program. Closing Probe removes the breakpoints and lets stopped tasks go on. `(debug)` in a program is a breakpoint too.
* **Crashes:** When a task crashes, a red box over its program's window gives the error and the line, on a full-screen machine program too. That window takes no clicks until you answer: **Probe** opens the debugger there, **Ignore** puts the box away and keeps crashes at that line quiet for ten seconds. The program's other tasks keep running meanwhile. A task stopped with Ctrl+C has no box.

**Ctrl+C** stops whatever runs in the current window (the Shell's active form, or all tasks in a program window). **Reset** reboots from slot 1, and the power button shuts the machine off (clearing RAM) or turns it on. Half-typed lines and unsaved edits remain when you close the screen.

## At start-up

With the Janet ROM, the computer looks for `startup.janet` on drive A, then drive B, and runs the first it finds as a process in its own window; the Shell then waits as an icon. With no disk in either drive, a small window asks for one and starts it when you put it in; you can also type a Shell line in that window, which puts it away, as its **Use the Shell** button does. A floppy with `main.janet` instead runs it in one window filling the screen, with no desk: the way to build a machine that does one job. Keep programs on a floppy as `startup.janet` or `main.janet` so they survive restarts.

## The Applications floppy: Dynamo's desk

In drive A at start-up (or in B, if A has no `startup.janet`) it turns the screen into **Dynamo**'s desk, over a
picture of poles along a road. The desk is made from what is in the drives, never saved: the drives that hold a disk
top left (A:, B:, and RAM:, a 192 KB ramdisk that is empty at every start and gone at a reset or power off), the
Shell, then every application found on them. An application is a directory named `NAME.app` holding `main.janet`
(what runs) and `icon.pix` (its icon), at a disk's top or one directory down: copy one to another floppy and it shows
up there too. The desk looks at the drives every two seconds.

Double-click an application to start it (one of each: a running one comes back instead), and a drive to open it in
the **Filer**: click a name to choose it, again within two seconds to open it, and use its menus to copy files to A:,
B: or RAM:, rename, delete, make drawers (directories) and format.

Click the desk itself for its menus: **Desk** opens the Shell (Alt-S) or a new one (Alt-N), looks at the drives again
(Alt-R) or opens a drive's Filer, and **Screen** switches between 80 by 25 and 120 by 40 (a star marks the one in use;
the choice is kept as Prefs keeps it).

* **Tutorial:** New to the mouse, or to Dynamo? Seven short lessons on clicking, windows and the menu bar, each moving on once you have done it.
* **Ed:** The editor (above), on a new file on RAM:.
* **Guide:** The disk's manual, `System/Dynamo.guide`, as hypertext: click a link to follow it, **Retrace** to go back the way you came, **`<`** and **`>`** to page through the nodes, **Up** and **Dn** to scroll. Its Project menu opens another guide. A guide is plain text: `@node NAME "Title"` ... `@endnode` around each page, links written `@{"label" link NAME}` in the text, lines indented by two spaces kept as they are. `(guide)` in the Shell opens it.
* **Prefs:** The text mode, the **pen set** (the colours of the desk, the bar, window titles and buttons: Grid Blue, Amber or Paper), the clock's 12 or 24 hours, and the **station name** the computer gives on the bus (BBS signs posts with it). A choice shows at once; **Save** keeps it on the disk in `System/prefs.jdn` and the desk puts it back at every start, **Use** keeps it until power-off, **Cancel** puts back what was there. From Janet: `(ui/pens "Amber")`, `(ui/clock 12)`, `(bus/name)`, `(prefs/load)`, `(prefs/apply p)`, `(prefs/save p)`.

* **Monitor:** Every packet on the computer's RS485 bus as it goes by, whoever it is for: time, from, to, type, index and value. Type an address or a colour to see only that one's packets, or pick a type from the Type menu; **Pause** holds the list still. Use it to find out whether a button's press or a program's write really goes out. Anyone with a computer on a bus can read what others send there, BBS posts included.

* **Clock:** The world's time in big digits, and alarms that write to the RS485 bus at a set time every day. **New** makes one; give it a time (`6:30`, `7:15 pm`), a target (a colour channel such as `red`, or a device's address: `30`, or `30/2` for its index 2) and a value, pressing Enter after each, then press **On**. **Ring now** tries it. For a lamp that burns at night, make one alarm that sets its colour to 1 and one that sets it to 0. Alarms ring only while Clock is open (minimised will do) and the computer is on. One whose time passes while everyone sleeps rings when they wake. They are kept on Clock's disk; for a machine that must keep time by itself, write a program with `(world-time)`.

* **Calculator:** Click keys or type digits, `+ - * / %`, Enter and Backspace (`C` clears). Tape on the right keeps past sums.
* **BBS:** Message boards shared across every computer on the bus running it. Pick a board on the left and post at the bottom; `/board NAME` opens or creates a board, and `/name NAME` signs posts. Each computer stores posts on its floppy; posts cannot be edited or deleted.
* **Snake:** Steer with the arrow keys.
* **Gorillas:** For two players at computers on the same bus (each with an address set). Take turns throwing bananas by entering an angle (degrees up towards the other gorilla) and speed; account for wind.

Click a game's field before playing so it receives keyboard focus.

## The Elevator floppy

A ready-made controller for the elevator on the [RS485 page](rs485-elevator.md). Place it in drive A, then:

1. Run `(edit "a:/main.janet")` and adjust `settings` at the top:
   * the drive's address,
   * floor heights in blocks above the drive's foot, lowest first,
   * each floor's landing button address and car panel button (`nil` if none),
   * door wait time at each floor.
2. Press Ctrl+S, then Reset.

Pressed buttons light until the car arrives. The car continues in its current direction while calls remain ahead, then reverses. Faults or stalls appear in its window before retrying.

## Your own system

Every ROM starts at address `0x1000`. With the **Floppy Boot** ROM in slot 1, the computer loads drive A's sector 0 (512 bytes) to `0x100000` (slot 2's RAM) and jumps there with `a0 = 0` and `a1 = 0x10000000`. The CPU is RV32IMAFDC in machine mode, with timer, external, and software (Break) interrupts.

| address | device / mapping |
|---|---|
| `0x000000` to `0x000FFF` | unmapped (catches NULL) |
| slot *n* (`1` to `8`) | from `(n − 1) × 0x100000`, chip memory |
| `0x10000000` | info: `+0` `"EAC1"`, `+0x10 + 4·k` slot kind (`0` none, `1` RAM, `2` ROM), `+0x30 + 4·k` size, `+0x50` ticks (64-bit), `+0x58` reason for the last reset, `+0x5C` the world's clock in ticks (64-bit; 24000 a day, 0 is 6:00 of the first day) |
| `0x10001000` | timer: 64-bit compare at `+0`, interrupt while `ticks ≥ compare` |
| `0x10002000` | console: `+0` send byte, `+4` read byte (`-1` none), `+8` status (`1` input, `2` room), `+0xC` interrupt enables |
| `0x10003000` | bus: packet registers; `+0x14` send, `+0x24` pop next received; channel levels from `+0x80` |
| `0x10004000` | floppies: drive, sector, RAM address, count, command (`1` read, `2` write), status, interrupt, error |
| `0x10005000` | power: `+0` write `1` to halt, `2` to reset; `+4` Break pending |
| `0x10007000` | screen channel ([Wire](screen-protocol.md)): console register layout, plus block transfers |

All device registers are 32-bit words.

---

[The Janet library](janet.md) · [Wire, the Window Protocol](screen-protocol.md) · [Reference index](../reference.md) · [Back to the contents](../index.md)
