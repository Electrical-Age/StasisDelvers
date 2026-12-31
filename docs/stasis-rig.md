# The stasis rig

A module for EA's quad bike (Baughn 2026-12-30, Discord 1587829371153027164: "a teensy Stasis tower", "R=5 and 2 vertically",
only while parked, cables laid round the bike). `StasisRigItem` is the item (`quad_bike_stasis_rig`) and all its rules; it
implements EA's `mods.eln.quadbike.VehicleModule`, place FRAME. EA's `docs/quadbike.md` describes that interface.

| | |
|---|---|
| Parked | In stopped or slow land its field comes up once the bike has stood as long as an unsuited player takes to freeze (`freezeTicks`, 5 s): with less, someone without a suit could cross the grey from stop to stop. Radius 2, stretched 2.5 times along the ground (`Field.Stretch`), centred 1 block over the bottom of the bike's block. By the whole-block rule 90 blocks run on flat ground: two layers, 7 across along the axes. The ground under them stays stopped. It runs at a tower's rate (`towerFieldRate`). |
| Parked with a trailer | The field covers EA's trailer with a full load too, however it stands to the bike: radius 4, 7.5 blocks along the ground, its middle 0.3 of the way from the bike to the trailer, its lowest layer the same. It changes as a trailer is hitched up or let go. 250 W. |
| Moving | The field goes once the bike has moved half a block, or into another block up or down. The bike itself keeps running, but not what stands on its trailer (`StasisRigItem.holds`, asked by `Stasis.frozenByPlace`), so its driver needs no Grip Gloves, and worn ones aren't charged for it. Riders need suits as ever. |
| Power | From the bike's engine: 100 W with the field up; 20 W times `Freezing.holdDrain` (the factor a field wagon pays) without. Nothing where time runs. In its own field the bike runs at the field's rate as everything does (unless a player rides it), so by the world's clock it draws 60 W. |
| Without power | No usable fuel, or switched off on the bike's screen: no field, and the bike stands still with the land. Its engine is off then, and its screen says why (`QuadBike.standStill`, called from `StasisEvents.entityTick`). Fuel poured in, or the switch, starts it again; a bike that hasn't moved has its field back at once. |
| Rifts | No field holds there; the bike is still kept running. |
| Grace | None: the field's going never gives the grace period, whether the bike drove off, was switched off, or its fuel ran out or was dumped. Any of these could be repeated every few seconds by someone without a suit. Instead, with under a minute of fuel left the screen says so and those in the field are warned every 5 s. |

The field is **leased** (`FieldData.lease`): it stands only while the bike asks for it again within 5 s, and neither the lease nor
the field is saved. So it goes when the bike no longer ticks (out of the simulated chunks), and a crash can't leave a field nobody
owns. Taken out, broken up, unloaded or sent to another level, the module ends it at once (`removed`). Where the bike parked, and
for how long, is the module's data, saved with the bike, so a loaded bike has its field back at once. The field isn't bound to the
bike (`FieldData.bind`): it never moves, and a bound field's land isn't redrawn in colour.

Look: `client/StasisRigModel` (plain numbers: a mast on the front rack, standoffs on the racks' corners, two turns of cable) and
`client/StasisRigRenderer`, registered with EA's `QuadBikeRenderer.register`. The emitters are full bright while the field is up.

Known: who stands lower than the bike's own block (a path beside a bike on full blocks) has their feet under the field.
A bike under more than 1.1 blocks of water can't run its engine, so in stopped land it stands still there until it is broken.

Tests: `stasis_rig_on_a_quad_bike`, `stasis_rig_is_no_suit`, `stasis_rig_leaves_no_field_behind`, `stasis_rig_idle_where_time_runs`, `stasis_rig_covers_a_trailer`, `stasis_trailer_on_stopped_water`.
