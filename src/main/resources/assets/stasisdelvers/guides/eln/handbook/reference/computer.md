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

A RISC-V machine in a cabinet: eight chip slots, two floppy drives, a screen, and the violet bus pin. It runs off the
server's main thread, and costs almost nothing while it waits.

## Setting it up

* **Power:** 48 V on the back. It draws 2 W while it waits and up to 60 W flat out. On a brownout it **pauses**,
  keeping everything in its RAM, and carries on when the line comes back.
* **The bus pin** is on the right flank's floor edge, at its right end (as you face that flank), as on the Linear
  Servo Drive. Give it an address in its screen (17 to 255): that is the source of the packets it sends.
* **Chips:** slot 1 holds the ROM it starts from. RAM goes in the slots after it.
  * **ROM Chip: Janet** needs RAM chips in slots 2 and 3 at least (2 MB). More slots, more room.
  * **ROM Chip: Floppy Boot** loads drive A's first sector into slot 2's RAM and runs it (see the end of the
    [Janet page](janet.md)).
  * Changing a chip restarts the computer. RAM is volatile: a chip taken out comes back empty.
* **Floppy disks** go in drives A and B. A blank disk must be formatted before use: `(disk/format :a "LABEL")`.
  Right-click a floppy in your hand to flip its write-protect tab. Rename it on an anvil to label it.

The run lamp on the front: bright green while it works, dim green while it waits, red when halted, dark when off.

## The screen

The screen is drawn by your own client, so nothing you do on it waits for the server (see
[Wire, the Window Protocol](screen-protocol.md)). It starts at 80 by 25 characters: the menu bar on top, and
windows on a desk below. `(ui/mode 120 40)` in the Shell switches it to 120 by 40, and `(ui/mode 80 25)` back; open
windows stay, made smaller if they must be. Drag a window by its title row, size it from its bottom right corner, click it to bring it forward. Of
the boxes in its title row, the one at the left closes it, the one at the right sends it to the back, and the one
beside that minimises it to an icon on the desk (double-click the icon to bring it back). The menu bar shows the menus of the
window you last clicked. Click a menu's name to open it, then click an item (or press on the name, drag to the item
and let go). An item marked Alt-K is also picked by Alt and that letter, without opening the menu. Escape closes an
open menu. The first menu, **Dynamo**, lists every window, minimised
ones in brackets: pick one to bring it back. Its **About Dynamo** names the system. One player at a time operates a computer: the first to open its screen. Anyone else who opens it, and everyone near the monitor, watches.

With the Janet ROM:

* **Shell:** type a Janet form and press Enter. Your line shows grey until the computer takes it. Up and down recall
  earlier lines, Tab completes a name (press it again to see the choices), and the mouse wheel scrolls back.
  Ctrl+A and Ctrl+E jump to the start and end of the line, and Ctrl+Shift+C copies it. A line that starts with one of
  the Shell's **commands** runs it instead: `dir [path]`, `cd path` (`cd ..` goes up, `cd B:` changes drive), `type file`,
  `copy from to`, `delete file`, `rename from to`, `makedir name`, `ed file`, `run file`, `format drive [label]` (it asks
  first) and `help`. Paths start from the Shell's current directory, `A:/` at first; put a name with spaces in double
  quotes. A line starting with `(` is always Janet. `(shell/new)`, or the desk's Shell icon while the Shell is up, opens
  another Shell with its own definitions and current directory.
* **Kernel:** what the machine itself prints (start-up, crashes). It opens as an icon on the desk the first time
  there is something to show: double-click it to read. It has no close box.
* **A window per program** (a process): what it prints. Its close box ends it.
* **Ed, the editor:** `(edit "a:/main.janet")` (or `ed file` in the Shell) opens a file, with Janet's colours for a
  `.janet` file. Ctrl+S saves it, and if the file changed on the disk since you opened it, the save is refused once:
  press Ctrl+S again to overwrite. Ctrl+F opens a find bar under the text (Enter finds the next, Esc closes the bar) and
  Ctrl+G goes to a line. Its menus: **Project** (New, Open, Save, Save As, Run, Close: Run and Close save first, and
  Save As writes your text under the new name and leaves the old file as it was) and **Edit** (Find, Find next with
  Alt+G, Go to line). Files over 32 KB can't be opened in it. `(files)` lists a floppy's files: click one to edit it.
* **Inspector:** `(inspect)` lists the processes and their tasks. Click down into a task's stack, a frame's local
  values and what is inside them. **Back** goes up, and **REPL here** opens a Shell inside that program, to look
  around and change it while it runs.

**Ctrl+C** in a window stops what runs there: the Shell's current form, or every task of that window's program.
**Reset** starts the computer again from slot 1, and the power button turns it off (its RAM is lost) or on.
Your half-typed lines and unsaved edits stay with you when you close the screen.

## At start-up

With the Janet ROM, the computer looks for `startup.janet` on drive A, then on drive B, and runs the first it finds
as a process with its own window; the Shell then waits as an icon. A floppy with `main.janet` instead runs it in one window filling
the screen, with no desk: the way to build a machine that does one job. That is how a program survives a restart: keep
it on a floppy as `startup.janet` or `main.janet`.

Saving the world keeps a running program where it was. A mod update that changes a ROM restarts every computer that
uses it, which runs `startup.janet` again.

## The Applications floppy: Dynamo's desk

In drive A at start-up (or in B, if A has no `startup.janet`) it turns the screen into **Dynamo**'s desk, over a picture of poles along a road. The desk is
made from what is in the drives, never saved: the drives that hold a disk top left (A:, B:, and RAM:, a 192 KB
ramdisk that is empty at every start and gone at a reset or power off), the Shell, then every application found on them. An application is a directory named
`NAME.app` holding `main.janet` (what runs) and `icon.pix` (its icon), at a disk's top or one directory down: copy
one to another floppy and it shows up there too. The desk looks at the drives every two seconds. Double-click an application to start it (one of each: a running one
comes back instead), and a drive to open it in the **Filer**: click a name to choose it, again within two seconds to open it, and use
its menus to copy files to A:, B: or RAM:, rename, delete, make drawers (directories) and format.

Click the desk itself for its menus: **Desk** opens the Shell (Alt-S) or a new one (Alt-N), looks at the drives again
(Alt-R) or opens a drive's Filer, and **Screen** switches between 80 by 25 and 120 by 40 (a star marks the one in use;
the choice is kept as Prefs keeps it).

* **Ed:** the editor (above), on a new file on RAM:.
* **Guide:** the disk's manual, `System/Dynamo.guide`, as hypertext: click a link to follow it, **Retrace** to go back
  the way you came, **<** and **>** to page through the nodes, **Up** and **Dn** to scroll. Its Project menu opens
  another guide. A guide is plain text: `@node NAME "Title"` ... `@endnode` around each page, links written
  `@{"label" link NAME}` in the text, lines indented by two spaces kept as they are. `(guide)` in the Shell opens it.
* **Prefs:** the text mode, the **pen set** (the colours of the desk, the bar, window titles and buttons: Grid Blue,
  Amber or Paper), the clock's 12 or 24 hours, and the **station name** the computer gives on the bus (BBS signs posts
  with it). A choice shows at once; **Save** keeps it on the disk in `System/prefs.jdn` and the desk puts it back at
  every start, **Use** keeps it until power-off, **Cancel** puts back what was there. From Janet: `(ui/pens "Amber")`,
  `(ui/clock 12)`, `(bus/name)`, `(prefs/load)`, `(prefs/apply p)`, `(prefs/save p)`.

* **Calculator:** click its keys, or type digits, `+ - * / %`, Enter and Backspace (C clears). The tape on the right
  keeps your sums.
* **BBS:** message boards shared by every computer on the bus that runs it. Pick a board on the left and type a post
  on the bottom line; `/board NAME` opens or starts a board, and `/name NAME` signs your posts. Each computer keeps
  every post it has seen on its floppy, so the boards live on while computers come and go. Posts can't be edited or
  deleted.
* **Snake:** steer with the arrow keys. The keys go over the network, so it plays best on a computer near you.
* **Gorillas:** for two players, each at a computer on the same bus with an address set. The two find each other,
  then take turns throwing a banana at the other's gorilla: type an angle (degrees up from the ground, towards the
  other gorilla) and a speed. Mind the wind.

Click a game's field before you play, so it gets the keys.

## The Elevator floppy

A ready-made controller for the elevator of the [RS485 page](rs485-elevator.md). Put it in drive A, then:

1. Type `(edit "a:/main.janet")` and change `settings` at the top:
   * the drive's address,
   * the floors' heights in blocks above the drive's foot, lowest first,
   * each floor's landing button address, and its car panel button (`nil` where there is none),
   * how long the car waits at a floor.
2. Press Ctrl+S, then Reset.

Each pressed button lights up until the car arrives. The car carries on in its direction while there are calls
ahead, and turns round when there are none. A fault or stall shows in its window, and the car tries again.

[The Janet library](janet.md) · [The Screen Protocol](screen-protocol.md) · [Back to the reference](../reference.md)
