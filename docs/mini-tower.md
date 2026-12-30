# The mini tower

A module for EA's quad bike (Baughn 2026-12-30, Discord 1587829371153027164: "R=5 and 2 vertically", only while parked, cables
laid round the bike). `MiniTowerItem` is the item and all its rules; it implements EA's `mods.eln.quadbike.VehicleModule`, place
FRAME. EA's `docs/quadbike.md` describes that interface.

| | |
|---|---|
| Parked | After 3 s (`SETTLE`) in stopped or slow land its field comes up: radius 2 stretched 2.5 times along the ground (`Field.Stretch`), centred 1 block over the wheels. By the whole-block rule 90 blocks run: two layers, up to 9 across. The ground under them stays stopped. It runs at a tower's rate (`towerFieldRate`). |
| Moving | The field goes once the bike has moved half a block. The bike itself keeps running (`MiniTowerItem.holds`, asked by `Stasis.frozenByPlace`), so its driver needs no Grip Gloves, and worn ones aren't charged for it. Riders need suits as ever. |
| Power | From the bike's engine: 100 W with the field up; 20 W times `Freezing.holdDrain` (the factor a field wagon pays) without. Nothing where time runs. |
| Without power | No usable fuel, or switched off on the bike's screen: no field, and the bike stands still with the land. Fuel poured in, or the switch, starts it again; a bike that hasn't moved has its field back at once. |
| Rifts | No field holds there; the bike is still kept running. |

The field is a plain one, not bound to the bike (`FieldData.bind`): it never moves, and a bound field's land isn't redrawn in
colour. Its id, its level and where the bike parked are the module's data, saved with the bike. `removed()` takes the field down
when the module or the bike goes, in every way including unloading: unlike a quern vehicle's, whose shard pays for it, a field
left standing by an unloaded bike would cost nothing.

Look: `client/MiniTowerModel` (plain numbers: a mast on the front rack, standoffs on the racks' corners, two turns of cable) and
`client/MiniTowerRenderer`, registered with EA's `QuadBikeRenderer.register`. The emitters are full bright while the field is up.

Tests: `mini_tower_on_a_quad_bike`, `mini_tower_leaves_no_field_behind`, `mini_tower_idle_where_time_runs`.
