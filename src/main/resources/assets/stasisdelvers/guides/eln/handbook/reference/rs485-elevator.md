---
navigation:
  title: The RS485 Bus, Elevator and Radar
  parent: reference.md
  position: 10
  icon: eln:linear_servo_drive
item_ids:
  - eln:field_bus_cable
  - eln:cable_kit_bus
  - eln:bus_io_module
  - eln:addressable_button
  - eln:addressable_light
  - eln:floor_sensor
  - eln:linear_servo_drive
  - eln:servo_rail
  - eln:track_kit
  - eln:ground_radar
  - eln:ground_radar_with_goggles
---

# The RS485 Bus, Elevator and Ground Radar

One violet cable, any number of devices. Laid with a **Field Bus Cable Kit**.

## The bus

A run of **Field Bus Cable** and every device whose bus pin a run reaches form one bus. It carries two things:

* **16 colour channels:** Levels from `0` to `1` (a share of 5 V), numbered like dyes (`0` white to `15` black). Each channel holds its level; when two writers disagree, the **last change wins**, and when a writer stops, remaining writers take over. An unwritten channel falls to `0`.
* **Packets** addressed as `[target][source][type][payload]`:

| target | meaning |
|---|---|
| 0 | everyone (broadcast) |
| 1 to 16 | colour channel 0 to 15 |
| 17 to 255 | one device, by the address set in its screen |

| type | name | payload | what it does |
|---|---|---|---|
| 1 | signal | level `0..1` | to 1–16: sets that colour channel |
| 2 | press | button index | a button was pressed (broadcast) |
| 3 | power | level `0..1` | lamp brightness or button light |
| 4 | write | register, value | writes a device register |
| 5 | read | register | requests a device register |
| 6 | reply | register, value | answer sent back to the requester |
| 7 | fault | code | device fault report (broadcast) |
| 8 | arrive | sensor index | a Floor Sensor saw the car stop (broadcast) |
| 9 | data | index, up to 64 bytes | computer-to-computer or radar bulk data; other devices ignore it |

Packets sent in one tick arrive on the next, sorted by sender. A bus carries **64 packets per tick** (excess packets are dropped). Diagnostics on the cable list active addresses, dropped packets, and flag colliding addresses as **DUPLICATE**.

## Bus devices

* **Bus I/O Module:** Nine signal terminals mapped to colour channels, input or output. Each pin shows its channel's dye colour.
* **Addressable Button:** Click sends `press` from its address; its lamp responds to `power`. Sneak-click to set its address.
* **Addressable Light:** Brightness matches the last `power` sent to it.
* **Floor Sensor:** Placed on a landing beside the elevator shaft. Register `0` reads `1` while the car stands level with its floor, and it broadcasts `arrive` when the car stops there.
* **230 V Linear Servo Drive:** Addressed device; click to set its address.
* **Ground Radar:** Addressed device (bus port on its back); set its address in its screen.

## Linear Servo Drive and Elevator

| register | drive |
|---|---|
| 0 | target: blocks from the start, up the mast or along the run (write) |
| 1 | current position (read) |
| 2 | speed limit, m/s, `0` for none (write) |
| 3 | state: `0` idle, `1` in position, `2` moving, `3` fault |
| 4 | load, kg |

Fault codes: `1` obstruction, `2` overheated, `3` rail missing or broken, `4` line voltage too high.

### Building the elevator

1. **Drive and shaft:** Place the **230 V Linear Servo Drive** at the foot of the shaft with a **Servo Rail** mast of 2 to 32 blocks on top and **230 V on its back**. The **3 × 3 × 3** cabin rides in front of the drive (open at the front); keep that 3 × 3 shaft clear up to 3 blocks above the top stop.
2. **Drive pins:** All six pins sit along the floor edges of the two flanks (three per flank, listed left-to-right when facing each flank):
   * **Left flank** (the flank on your left when standing in the car shaft facing the drive): in-position, **setpoint** (middle), position.
   * **Right flank** (opposite): fault, **enable** (middle), violet **bus** pin.
   Cable laid from a kit can end at any of the three: click the pin you want.
3. **Analogue control (no computer):** A 0–5 V signal on **setpoint** selects a fraction of travel rounded to the nearest block, overriding the bus while connected.
4. **Car panel:** Twelve slots (3 across × 4 down) on the cabin's back wall. Right-click a slot with an Addressable Button or Light to install it; sneak-click with an empty hand to remove it. **"Car panel from"** in the drive's screen sets the first slot's address, incrementing left-to-right, top-to-bottom. The panel rides on the drive's own bus and needs no extra cable.
5. **Landings:** Place an Addressable Button by each door on the shaft bus, and a Floor Sensor at each landing if your controller discovers floors automatically.

A [48 V Computer](computer.md#the-elevator-floppy) with the **Elevator floppy** provides a ready-made controller.

### Level runs

The rail on the drive's top can also lie flat along one of its flanks. Look along that flank, not steeply down, as you place it, then keep laying rail that way. The car runs sideways beside the rail, as far as it goes past the one on the drive: 2 to 32 blocks. Registers `0` and `1` count blocks along the run. On the level the motor needs only its idle draw. Riders standing on the floor go with the car; anything jumping clear as it moves is left behind. Turn the top rail another way and the drive follows it, putting the car back at the start.

### Laid track

For a car that turns corners, lay track with a **Track Kit** instead of rail blocks. One Servo Rail makes one block of track; click more rails onto the kit to fill it, up to 64 blocks.

* Start at a drive with no rail on its top: right-click the drive.
* Right-click a block's face for each **corner**. The corner goes at the floor of the block in front of the face. Between corners the track may run at any heading.
* Sneak-right-click for a **stop**. The track runs straight through a stop, so the next leg carries on in line with the last.
* Right-click the last point again to finish. Sneak-right-click the last point to take it back.

Corners round off as wide as the legs either side allow, never tighter than 3 blocks; a stop keeps a block and a half of straight track either side. The car stops only at the two ends and at stops, and it slows to take a tight corner. Registers `0` and `1` count metres along the track; a target between stops goes to the nearest one.

On anything but one straight run, the car carries a **round cabin**. Its door, on the side away from the rail, opens only while the car stands at a stop. Laying a new track replaces the old one and puts the car back at the start. Track Kits don't go in the Toolbag.

## Ground Radar

The **Ground Radar** exposes an RS485 bus port on its **back** (address `17` to `255`, set in its screen). A `read` gets the register's value in reply; a `write` updates writable registers or triggers commands.

| register | access | meaning |
|---|---|---|
| 0 | read | state: `0` idle, `1` scanning, `2` fault |
| 1 | read | scan progress (`0..1`, `-1` when idle) |
| 2 | read / write | range (`1..3`, corresponding to 24 / 48 / 72 cells across) |
| 3 | read / write | detail (`1..4`) |
| 4 | read | layer count in last scan (`0` if none) |
| 5 | read | cells across in last scan (`0` if none) |
| 6, 7, 8 | read / write | cursor cell: layer (`6`), X (`7`), Z (`8`) |
| 9 | read | density at cursor (`g/cm³`, `-1` if out of range) |
| 10 | read | flags at cursor (bitmask: `1` liquid, `2` oil, `4` lava, `8` structure, `16` unknown, `32` sky; `-1` if out of range) |
| 11 | read | signal strength at cursor (`0..1`, `-1` if out of range) |
| 12 | read | cursor layer depth below radar (blocks, `-1` if no such layer) |
| 13 | read | cursor layer cell size (blocks, `-1` if no such layer) |
| 14 | read | depth of first oil cell under centre (`-1` if none) |
| 15 | read | depth of first void cell under centre (`-1` if none) |
| 16 | read | internal battery charge (`0..1`) |
| 17 | read | age of last scan (seconds, `-1` if none) |
| 20 | write | start a new scan |
| 21 | write | stream layer `k`'s densities back as `:data` packets (1 byte/cell, `0..255` = `0..8.5 g/cm³`) |
| 22 | write | stream layer `k`'s flags back as `:data` packets (1 byte/cell, flag bitmask above) |

Bulk transfers (`21` and `22`) pack rows along X into 64-byte `:data` packets (`index` = chunk number), sent at up to 16 packets per tick; issuing a new transfer replaces one still in progress.

---

[Reference index](../reference.md) · [Back to the contents](../index.md)
