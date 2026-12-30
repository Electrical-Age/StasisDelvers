# Mixins

There are 39 mixin classes in three configs, plus an access transformer. Mixin sources are in
`src/main/java/org/erisia/stasis/mixin/`; the configs are in `src/main/resources/`. All three configs are listed
in `src/main/templates/META-INF/neoforge.mods.toml` (`[[mixins]]`), along with the AT (`[[accessTransformers]]`).
The background audit (written before the cleanup, with 36 mixins) is
`/var/lib/mclab/agent/notes/quality/stasis-mixins.md`.

## Policy
- Use a NeoForge event when one exists, an access transformer for plain field or method access, and a mixin
  only when there is no other route.
- No `@Redirect` and no `@Overwrite`. Hooks are `@Inject`, MixinExtras `@WrapOperation` / `@WrapWithCondition`
  (these chain with other mods), or un-annotated merged methods (see the risks below).
- `src/main/resources/META-INF/accesstransformer.cfg` replaced the 8 accessor and invoker mixins and backs
  the event-based replacements. Each line has a comment saying who uses it.
  - Server: `ItemEntity.pickupDelay`, `StructurePiece.getWorldPos`, `Display.setTransformation`,
    `Display$BlockDisplay.get/setBlockState`, `ServerPlayerGameMode.gameTicks`, `LivingEntity.attackStrengthTicker`,
    `EnderDragonFight.dragonEvent/dragonKilled/hasPreviouslyKilledDragon` (`HardMode.endFight`).
  - Client: `RenderSectionRegion.level`, `SoundManager.soundEngine`, `Channel.source`,
    `SoundEngine.instanceToChannel`, `ChatComponent.allMessages`, `Particle` fields.
- Moved to events in the cleanup:
  - the server mining clock (`PlayerRates.miningClock`)
  - the attack cooldown (`PlayerRates.attackClock`)
  - the empty-hand guard for spawn-protection block use (`SpawnUse.useOn`, `UseItemOnBlockEvent` at `HIGHEST`: the
    mixin ran before every listener, so the event must too; `SpawnUseMixin` is still required for `isUnderSpawnProtection`/`mayInteract`)

## Required config: `stasisdelvers.mixins.json` (gameplay; `required: true`, `defaultRequire: 1`)
If one of these can't apply, the game stops at startup, on purpose: without them time doesn't stop correctly.

| Mixin | Target | What | Why no event |
|---|---|---|---|
| `ServerLevelMixin` | `ServerLevel.isPositionTickingWithEntitiesLoaded` (RETURN), `tickBlock`/`tickFluid` (HEAD cancel), `tickChunk` (HEAD cancel + 2 `@WrapOperation` on `randomTick`), `startTickingChunk` (RETURN), merged `createTick` x2 | Scheduled ticks wait or are rate-delayed (`Stasis.dueTick`; shortened by `speedAt` in acceleration fields), except those of `UnboundTicks`; no random ticks, snow or ice in stopped land; random ticks run `ticksThisTurn` times in acceleration fields | No scheduled-tick or random-tick event exists |
| `LevelMixin` | `Level.setBlock(BlockPos, BlockState, int, int)` (HEAD cancel); adds an override of `LevelReader.getMaxLocalRawBrightness(BlockPos)` | A random tick (bracketed by `ServerLevelMixin`, `Stasis.randomTicking`) writes nothing into stopped land (`Stasis.refusesWrite`): plants at a field's edge don't grow out into it (Baughn: bamboo); `StasisEvents.cropGrow` (`CropGrowEvent.Pre`) stops bamboo, cactus and kelp before they try. Spawn darkness and undead burning in a wild field follow its clock (`FieldDaylight`) | `CropGrowEvent` covers only some plants and names different blocks per plant; vines, grass and lava fire have none |
| `LevelChunkMixin` | `LevelChunk.isTicking` (RETURN) | Block entities tick only on running ticks; `Stasis.exemptBlockEntity` is exempt | No block-entity-tick event |
| `BoundTickingBlockEntityMixin` | `LevelChunk$BoundTickingBlockEntity.tick` (HEAD cancel; `@WrapOperation` on `BlockEntityTicker.tick`) | The time-stop gate again (Lithium's `world_border` mixin replaces `isTicking`, so `LevelChunkMixin` alone let furnaces run in stopped land on Incognito); block entities in an acceleration field tick `ticksThisTurn` times (`Stasis.multiTickExempt`: towers, lances, querns, EA) | No block-entity-tick event |
| `ServerLevelEntityMixin` | `ServerLevel.tickNonPassenger` (TAIL) | Entities (not players or passengers) in an acceleration field get the extra ticks, through `tickNonPassenger` again under a re-entrancy guard | `EntityTickEvent.Post` can't re-run the whole tick (old position, riders) |
| `FrozenVehicleMoveMixin` | `ServerGamePacketListenerImpl.handleMoveVehicle` (HEAD cancel, on the server thread) | A rider's client can't move a frozen vehicle (`Grip.refusesMove`): the server sends the vehicle's position back instead (review of #160: a frozen boat could be sailed through stopped water by a client that moved it) | No event for client vehicle moves |
| `LiquidBlockMixin` | `LiquidBlock.getCollisionShape` (RETURN) | Stopped water and lava are solid (both sides), except water to a boat (`StilledLiquids.sails`: boats sail stopped water, #160) | No collision hook for vanilla blocks |
| `FluidCellCollisionMixin` | `BlockStateBase.getCollisionShape(getter, pos, context)` (RETURN) | Stopped fluid in a shapeless non-liquid block (EA reservoir surface cells, seagrass, kelp, bubble columns) is solid too (both sides), except water to a boat | Same; a per-block mixin would miss other mods' fluid cells |
| `BlockMixin` | `Block.stepOn` (HEAD) + merged `getLightEmission(state, getter, pos)` / `hasDynamicLightEmission` | Stopped lava burns like magma; flame light by position (`Flames`) | The light API has no hook for vanilla blocks |
| `BlockStateBaseMixin` | `BlockStateBase.isRandomlyTicking`, `randomTick` (HEAD) | Flames get random ticks so they can gutter | None |
| `LivingEntityMixin` | `LivingEntity.tick` (`updatingUsingItem`, `@WrapOperation`), `hurtServer` (`playHurtSound`, `@WrapWithCondition`), `onClimbable` (`@ModifyReturnValue`) | Item use counts only on the player's running ticks; frozen mobs make no hurt sound; a player against a formed tower core's side is on a ladder (`TowerBlock.handhold`, #180) | `LivingEntityUseItemEvent.Tick` would still fire `onUseTick` effects; no entity-specific sound event; `isLadder` is asked only of the block the feet are in, and the core is a solid block beside them |
| `StrongholdPortalRoomMixin` | `StrongholdPieces$PortalRoom.postProcess` (TAIL) | The End portal becomes a gate rift in a shattered room (`GateRoom`, `Gates`); in spreading mode the room stays intact and is recorded for hard mode (`PendingGates`, rewritten by `HardRifts`) until hard mode begins, then generates as in stopped mode (chunks of a recorded room noted as shattered) | Strongholds are code-built pieces; there is no data route |
| `StrongholdLibraryMixin` | `StrongholdPieces$Library.postProcess` (TAIL) | Spreading mode: a surveyor's desk on each library's floor | No template, so no structure processor; NeoForge has no per-piece event |
| `EnderDragonFightMixin` | `EnderDragonFight.setDragonKilled`, `tryRespawn` (HEAD cancel) | Spreading mode only: the dragon's death keeps vanilla's bookkeeping (boss bar, killed flags) and enters hard mode (`HardMode.enter`) instead of opening the exit portal, spawning an End gateway and placing the egg; the dragon can't be summoned again | `LivingDeathEvent` fires 10 s earlier (the death animation) and can't stop the portal, gateway or egg, which `setDragonKilled` places directly |
| `StructureTemplateMixin` | `StructureTemplate.processBlockInfos` (RETURN) | Random crop ages in structures (`TimeScars.cropAge`) | A processor_list route covers only listed pools and conflicts with datapacks |
| `SpawnUseMixin` | `ServerGamePacketListenerImpl.handleUseItemOn` (`isUnderSpawnProtection`, `mayInteract`; `@WrapOperation`) | Lets EA and Stasis blocks be used under spawn protection | No spawn-protection event |
| `BucketItemMixin` | `BucketItem.emptyContents` (`Level.setBlock`) | Water poured in stopped land becomes stilled water | Events would mean reimplementing bucket placement |
| `EntityPushMixin` | `Entity.push(DDD)` (HEAD cancel) | A push moves a frozen entity one tick's worth, with no momentum: a vehicle by its own tick (rails), anything else by `move` only, so a mob runs no AI (Baughn 2026-10-29: bumped pillagers shot) | `LivingKnockBackEvent` covers knockback only |
| `EndBarrierMixin` | `Entity.collide` (RETURN) | Spreading mode's End wall stops movement like a world border, predicted by the client (`EndBarrier.clamp`) | No movement or collision event; a circle can't be an axis-aligned collision shape |
| `PathfindingContextMixin` | `PathfindingContext.<init>` (RETURN), implements `StasisPathContext` | Remembers the mob's level for the next mixin | None |
| `WalkNodeEvaluatorMixin` | `WalkNodeEvaluator.getPathTypeStatic` (RETURN) | Stopped land counts as dangerous to path into | `getBlockPathType` applies only to our own blocks |
| `PistonBaseBlockMixin` | `PistonBaseBlock.moveBlocks` (`@WrapOperation` on `PistonStructureResolver.resolve`) | A piston won't move a block in or out of stopped land, or break one there (`StasisEvents.pistonRefuses`): the structure reads as unmovable, so an extending piston stays put and a retracting sticky one comes back without its block. Both sides (the client replays a retract through `moveBlocks`; refusing only on the server left a ghost of the pulled block). The piston and its head are checked in `PistonEvent.Pre` (`StasisEvents.pistonMove`, server) | `PistonEvent.Pre` fires before vanilla takes a retracting piston's head away, and until then the head blocks the pull's structure, so the event can't see what a sticky piston would pull |
| `BoatClampMixin` | `AbstractBoat.clampRotation` (HEAD) | A frozen boat (`FROZEN` attachment) leaves its player rider's view free (Baughn: a frozen boat pinned the camera; vanilla clamps to ±105° of a boat that can't turn) | No event exists for it |

## Cosmetic config: `stasisdelvers.cosmetic.mixins.json` (client, `required: false`, `defaultRequire: 0`)
These only change how things look or sound. If another mod (Sodium-like renderers, shader, weather or sound
mods) has rewritten a target, only that effect is lost.

| Mixin | Target | Effect lost without it |
|---|---|---|
| `ClientLevelFastMixin` | `ClientLevel.tickNonPassenger` (TAIL) | Client-moved entities (items, falling blocks, arrows; not interpolated mobs, players or what they ride) in an acceleration field ticking at the server's pace: without it they jump at each sync |
| `GameRendererMixin` | `render3dHud` (HEAD), `renderItemInHand` (HEAD cancel), `render` after `applyPostEffects`; `renderLevel` (HEAD, RETURN, `@ModifyArg` on `ProjectionMatrixBuffer.getBuffer(Matrix4f)`) | The suited hand drawn in colour after the post chain; the level's projection with the view bob, hurt tilt and nausea for the post shaders (`StasisPost.viewProjection`; Baughn: view bobbing moved fields). Without it they fall back to the camera's projection |
| `ClientLevelMixin` | `doAnimateTick` (3 calls), `tickWeatherEffects` (particles, rain sounds) | No ambience, drips or rain sound in stopped land; muffled rain under a shield |
| `ClientClockManagerMixin` | `ClientClockManager.getInstance` | Marks the overworld clock (`LocalClockMark`) |
| `ClientClockInstanceMixin` | `ClientClockInstance.totalTicks`, `partialTick` | The local sky time (frozen, or the field's clock) |
| `ParticleGroupMixin` | `ParticleGroup.tickParticle` (`Particle.tick`) | Particles hold still, but keep ageing |
| `SectionCompilerMixin` | `SectionCompiler.compile` (`tesselateBlock`) | Still block textures (`FrozenSprites`) |
| `FluidRendererMixin` | `FluidRenderer.tesselate` (HEAD + `sprite()` wraps) | Still fluids and water lines |
| `SoundEngineMixin` | `SoundEngine.calculatePitch` (RETURN) | Pitch sag in a failing field |
| `WeatherEffectRendererMixin` | `extractRenderState` (rain and snow column instances) | Hanging rain and snow; shields keep weather out |
| `EntityRendererAgeMixin` | `EntityRenderer.extractRenderState` (TAIL) | Frozen idle animations. Not `RegisterRenderStateModifiersEvent`: it runs after subclasses derive state from `ageInTicks` (`PhantomRenderer` flapTime) |
| `LivingEntityRendererFrozenMixin` | `LivingEntityRenderer.extractRenderState` (TAIL) | A frozen living entity drawn at its exact pose: body and head yaw, pitch and walk phase without the partial-tick blend (its cancelled client tick leaves the last-tick values stale, so a Puppeteer's host stopping mid-stride flickered: Baughn). Same reason as above for not using the modifier event |
| `PostPassProfileMixin` | `PostPass.addToFrame` (`@ModifyArg` on `FramePass.executes(Runnable)`) | `/stasisprofile`'s per-pass GPU timing: during a run the Stasis chains' pass Runnables are wrapped between GPU timestamps and counted (`ProfileHooks.wrapPass`; the identity outside a run). No event covers one post pass. Without it: no per-pass times, and phases wait on the requested chain (an error in the profile says so) |
| `GameRendererProfileMixin` | `renderLevel`, `applyPostEffects` (HEAD, RETURN) | `/stasisprofile`'s GPU zones for the level and all post effects (the whole frame comes from `RenderFrameEvent`). No-ops outside a run |

- `mixin/client/CosmeticPlugin.java` (`IMixinConfigPlugin`) runs before any game class loads (ASM, Mixin and
  SLF4J only).
  - `shouldApplyMixin` always applies (fail open: the config is `required: false`, so Mixin skips a missing
    target itself). It warns when the target class is missing: a resource lookup, and on a miss Mixin's
    bytecode provider to confirm it.
  - `postApply` checks that each injector found its spot. For Mixin's own injectors, the target must call the
    handler. For MixinExtras wrappers, which are woven later, the wrapped INVOKE must still be in the method.
  - It logs one warning per mixin, naming the lost effect (`EFFECT` map).
- `GameRendererMixin` skips the hand only after its late hook has proven it runs (`stasis$lateHookLive`), so
  a half-applied mixin never makes the hand vanish.

## Xaero config: `stasisdelvers.xaero.mixins.json` (client, optional)
- `xaero/MinimapSessionMixin`, `xaero/WorldMapSessionMixin`: `@WrapOperation` on `HighlighterRegistry.end()`
  (`remap = false`, `require = 0`). They register `compat/xaero` highlighters.
- `xaero/XaeroPlugin.java` applies them only when Xaero's classes are present. Xaero is `compileOnly` from the
  Modrinth maven.

## Risks to keep in mind
- Lithium (in Incognito's pack) replaces `LevelChunk.isTicking` in block-entity ticking (`world_border`): the gate in
  `BoundTickingBlockEntityMixin` covers it. Other mods that tick block entities their own way would need the same.
- **Merged methods** (no annotation, so they behave like an overwrite of an interface default):
  `BlockMixin.getLightEmission`/`hasDynamicLightEmission` (every block that doesn't override it) and
  `ServerLevelMixin.createTick` x2. If another mod merges the same method, one wins silently.
- Hot paths: `LevelChunk.isTicking`, `getPathTypeStatic`, `getCollisionShape`, `isRandomlyTicking`,
  `getLightEmission`, `doAnimateTick`. Keep the handlers cheap: the column index, no allocation.
- Modded light sources that override `getLightEmission` themselves skip the "no flame light in stopped land" rule.
- `compatibilityLevel` is `JAVA_25` in all three configs.

## Tests
- The behaviour behind the required mixins is covered by GameTests (time-stop.md, players-suits.md):
  `rate_scheduled_button`, `rate_random_ticks`, `furnace_burns_only_inside`, `stopped_fluids_are_solid`,
  `flames_*`, `poured_water_freezes`, `furnace_cart_pushes_frozen_cart`, `mobs_avoid_stopped_land`,
  `rate_player_eats_slowly`, `pistons_refuse_in_stopped_land`, `rift_gates`, `spread_stronghold_rooms`, `spread_hard_mode_entry` (the entry point
  `EnderDragonFightMixin` calls; the mixin itself needs a real dragon fight and is untested).
- Cosmetic mixins have no automated test; a missing hook shows as a startup warning.
