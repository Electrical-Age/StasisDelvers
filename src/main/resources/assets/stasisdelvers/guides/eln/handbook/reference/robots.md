---
navigation:
  title: Robots
  parent: reference.md
  position: 13
  icon: eln:robot_bogie
item_ids:
  - eln:robot_rail
  - eln:rail_feeder
  - eln:robot_bogie
  - eln:robot_pendant
---

# Robots

A robot runs on rails, takes its power from them, and does as it is told: by hand, or by a computer over the [RS485 bus](rs485.md).

## Rails

**Robot Rail** goes on a floor, a wall or a ceiling. Placed against another rail in open air, it becomes a freestanding cage for vertical shafts or spans. Two rails connect where both have an arm towards the other. A new rail joins the one you click, any rail whose arm points at it, and the end of a line it points at; a row it only runs past stays as it is. A **wrench** toggles the arm you point at, also one that is off.

## Power

A **Rail Feeder** stands beside any rail, facing it: placed beside a rail it turns to it, and a wrench turns it further. It takes **400 V** (up to 10 kW) at its back and powers every rail connected to that one. Its right flank (as you face the front) has a violet bus pin: one bus cable there reaches every robot on the network. Several feeders on one network share the load, and their grids stay apart. Too high a voltage trips the feeder, not the robots.

Without power, a robot stops. If the power stays off for 5 seconds its order ends; once it returns, send the order again.

## The robot

Place a **Robot Bogie** on a rail; it faces the way you look (rename it on an anvil to label it). It stays upright, turns in 90° steps, and runs at up to 3 blocks/s. Hit it to pick it up; mobs can't break it.

It stops at the last rail before anything solid, another robot, the end of the loaded area, or stopped time. In an unloaded chunk it waits where it is; a chunk loader keeps it going.

Right-click it for its controls: move it 1, 5 or 25 blocks, turn it, stop it, or send it to a station. The screen stays open while it drives, up to 128 blocks away. Its lamp is green when idle, amber at work, red when something stopped it.

## The pendant

Sneak-right-click a robot with a **Robot Pendant** to bind it. Then right-click in the air (or on any non-rail block) within 128 blocks for its controls.

Right-click a rail with any pendant to name or clear the **station** there (up to 24 plain characters). A robot sent to a station takes the shortest way; if several have the name, it goes to the nearest.

## On the bus

Give the robot an address (`17` to `255`) on its screen, which offers a free one. A `read` gets a register's value:

| register | meaning |
|---|---|
| 0 | state: `0` idle, `1` moving, `2` turning, `5` stopped (fault) |
| 1, 2, 3 | X, Y, Z of its rail |
| 4 | facing: `0` north, `1` east, `2` south, `3` west |
| 6 | supply: its feeders' share of full voltage (`0..1`) |
| 7 | last stop reason (results below), `0` if none |
| 8, 9 | sequence number and result of the last finished request |
| 10 | sequence number of the request under way, `0` if none |

Results: `0` ok, `1` blocked, `2` no rail, `3` low power, `6` edge of the loaded area, `7` stopped time, `8` invalid (or no such station), `9` busy, `10` stopped by order.

## Programs

The computer needs an address of its own (`17` to `255`) too. These wait until the robot finishes and return `:ok` or a reason it stopped: `:blocked`, `:no-rail`, `:low-power`, `:unloaded-edge`, `:stasis`, `:busy`, `:stopped`, `:invalid`, or `:no-reply` if it doesn't answer.

| call | does |
|---|---|
| `(bot/move address way &opt n)` | drives `n` blocks (default `1`): `:forward` `:back` `:left` `:right` relative to facing, `:up` `:down`, or `:north` `:south` `:east` `:west` |
| `(bot/turn address way)` | turns it `:left`, `:right` or `:around` |
| `(bot/goto address station)` | sends it to a station |
| `(bot/stop address)` | stops it at the next rail |
| `(bot/describe address)` | returns `{:pos [x y z] :facing :north :state :idle :supply 1 :modules [] :stations ["dock"]}`; when stopped, `:state` is `:fault` and `:fault` says why; raises an error if it doesn't answer |

`# there and back`\
`(forever`\
`  (bot/goto 70 "mine")`\
`  (sleep 10)`\
`  (bot/goto 70 "dock")`\
`  (sleep 10))`

Two at once: start each with `spawn`, then `join` both.

`(def a (spawn bot/goto`\
`  70 "mine"))`\
`(def b (spawn bot/goto`\
`  71 "dock"))`\
`[(join a) (join b)]`

The Shell is busy until a call returns. To be able to type `(bot/stop 70)` meanwhile, start the drive with `spawn`: `(spawn bot/goto 70 "mine")`.

---

[Janet on the Computer](janet.md) · [The RS485 Bus](rs485.md) · [Reference index](../reference.md) · [Back to the contents](../index.md)
