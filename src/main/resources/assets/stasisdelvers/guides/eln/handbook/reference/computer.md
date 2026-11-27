---
navigation:
  title: The Computer
  parent: reference.md
  position: 7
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

The computer drives its screen through short protocol messages (see [The Screen Protocol](screen-protocol.md)). With the Janet ROM, it presents tabs:

* **REPL:** Type a Janet form and press Enter. Your line shows grey until accepted. Up/Down recall history, Tab completes names (press again to list choices), mouse wheel scrolls, Ctrl+A / Ctrl+E jump to line ends, and Ctrl+Shift+C copies.
* **Console:** Low-level boot and crash output; appears when non-empty.
* **Program tabs:** One tab per running process showing its output. Right-click a tab to end that process.
* **Editors:** `(edit "a:/main.janet")` opens a file with syntax highlighting. Ctrl+S saves (if the file changed on disk since opening, the first Ctrl+S warns and a second overwrites). **Run** launches the saved file as a process. `(files)` lists a floppy's files; click one to edit.
* **Inspector:** `(inspect)` lists processes and tasks. Drill into call stacks and local values; **Back** goes up, and **REPL here** opens a REPL inside that live process.

**Ctrl+C** stops whatever runs in the current tab (the REPL's active form, or all tasks in a program tab). **Reset** reboots from slot 1, and the power button shuts the machine off (clearing RAM) or turns it on. Half-typed lines and unsaved edits remain when you close the screen.

## At start-up

With the Janet ROM, the computer looks for `startup.janet` on drive A, then drive B, and runs the first it finds as a process in its own tab before opening the REPL (`main.janet` is also accepted). Keep programs on a floppy as `startup.janet` so they survive restarts.

## The Applications floppy

Opens a menu of small programs when placed in drive A at start-up (or run `(proc/start "menu" run-file "a:/startup.janet")`). Open any file from the Files tab to read, edit, or run it.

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

Pressed buttons light until the car arrives. The car continues in its current direction while calls remain ahead, then reverses. Faults or stalls appear in its tab before retrying.

## Your own system

With the **Floppy Boot** ROM in slot 1, the computer loads drive A's sector 0 (512 bytes) to `0x100000` (slot 2's RAM) and jumps there with `a0 = 0` and `a1 = 0x10000000`. The CPU is RV32IMAFDC in machine mode, with timer, external, and software (Break) interrupts.

| address | device / mapping |
|---|---|
| `0x000000` to `0x0003FF` | unmapped (catches NULL) |
| slot *n* (`1` to `8`) | from `(*n* − 1) × 0x100000`, chip memory |
| `0x10000000` | info: `+0x10 + 4·k` slot kind (`0` none, `1` RAM, `2` ROM), `+0x30 + 4·k` size, `+0x50` ticks |
| `0x10001000` | timer: 64-bit compare at `+0`, interrupt while `ticks ≥ compare` |
| `0x10002000` | console: `+0` send byte, `+4` read byte (`-1` none), `+8` status (`1` input, `2` room), `+0xC` interrupt enables |
| `0x10003000` | bus: packet registers; `+0x14` send, `+0x24` pop next received; channel levels from `+0x80` |
| `0x10004000` | floppies: drive, sector, RAM address, count, command (`1` read, `2` write), status, interrupt, error |
| `0x10005000` | power: `+0` write `1` to halt, `2` to reset; `+4` Break pending |
| `0x10007000` | screen channel ([The Screen Protocol](screen-protocol.md)): same register layout as console |

All device registers are 32-bit words.

---

[The Janet library](janet.md) · [The Screen Protocol](screen-protocol.md) · [Reference index](../reference.md) · [Back to the contents](../index.md)
