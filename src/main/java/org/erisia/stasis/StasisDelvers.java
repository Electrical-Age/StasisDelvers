package org.erisia.stasis;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Stasis Delvers: time stands still outside fields kept running by Electrical Age power (Baughn's design). */
@Mod(StasisDelvers.MODID)
public final class StasisDelvers {
    public static final String MODID = "stasisdelvers";
    public static final Logger LOG = LoggerFactory.getLogger("stasisdelvers");

    public StasisDelvers(IEventBus modBus, ModContainer container) {
        container.registerConfig(ModConfig.Type.SYNCED, StasisConfig.SPEC);
        CuriosCompat.register(modBus);
        // commit transactions other mods leak (Curios beta.3), before they crash the server (ErisiAgent, 2026-11-04)
        TransactionGuard.register();
        // stopped land and fields on BlueMap's web map (λ-Nero; server side, optional)
        if (net.neoforged.fml.ModList.get().isLoaded("bluemap")) org.erisia.stasis.compat.bluemap.BlueMapOverlay.register();
        // jrddunbr's trainmod (optional): the field wagon and its dock (Baughn 2026-12-06); its classes load only behind such a check or its own tags (docs/trainmod.md)
        if (net.neoforged.fml.ModList.get().isLoaded("trainmod")) org.erisia.stasis.compat.trainmod.FieldWagon.register(modBus);
        // EA's handbook, the Electrical Engineer's Ledger, opens on our contents page (pages: assets/stasisdelvers/guides/eln/handbook)
        try {
            mods.eln.handbook.Handbook.setStartPage(net.minecraft.resources.Identifier.fromNamespaceAndPath(MODID, "index.md"));
        } catch (NoClassDefFoundError e) {
            LOG.info("This EA has no handbook (the Ledger); its pages stay unused");
        }
        // EA's robots stop before stopped time (steady: an eddy passing over only holds one still for a while)
        modBus.addListener(net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent.class, e -> e.enqueueWork(() -> {
            try {
                mods.eln.robotics.bogie.RobotBogie.timeStops = (level, pos) -> !Stasis.isRunningSteady(level, pos);
            } catch (NoClassDefFoundError none) {
                LOG.info("This EA has no robots");
            }
        }));
        // (only our synced config: the client config's Loading came first on clients and crashed refresh, AdventurAgent)
        modBus.addListener(ModConfigEvent.Loading.class, e -> {
            if (e.getConfig().getSpec() == StasisConfig.SPEC) StasisConfig.refresh();
        });
        modBus.addListener(ModConfigEvent.Reloading.class, e -> {
            if (e.getConfig().getSpec() == StasisConfig.SPEC) StasisConfig.refresh();
        });
        NeoForge.EVENT_BUS.addListener(StasisEvents::entityTick);
        NeoForge.EVENT_BUS.addListener(StasisEvents::cropGrow);
        NeoForge.EVENT_BUS.addListener(StasisEvents::pistonMove);
        NeoForge.EVENT_BUS.addListener(StasisEvents::spawnCheck);
        NeoForge.EVENT_BUS.addListener(StasisEvents::finalizeSpawn);
        NeoForge.EVENT_BUS.addListener(StasisEvents::griefing);
        NeoForge.EVENT_BUS.addListener(Phantoms::spawn);
        NeoForge.EVENT_BUS.addListener(Phantoms::target);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.tick.EntityTickEvent.Post.class, Phantoms::tick);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.tick.ServerTickEvent.Post.class, FaunaSpawner::tick);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.tick.ServerTickEvent.Post.class, FrozenMobCap::tick);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.tick.ServerTickEvent.Post.class, Speeds::tick);
        NeoForge.EVENT_BUS.addListener(AcceleratorLevers::click);
        NeoForge.EVENT_BUS.addListener(FaunaSpawner::logout);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.tick.ServerTickEvent.Post.class, Possession::tick);
        NeoForge.EVENT_BUS.addListener(Possession::hurt);
        NeoForge.EVENT_BUS.addListener(Possession::afterTick);
        NeoForge.EVENT_BUS.addListener(PossessedStatue::joined);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.tick.ServerTickEvent.Post.class, PossessedStatue::tick);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.tick.ServerTickEvent.Post.class, PossessedStatue::sweep);
        NeoForge.EVENT_BUS.addListener(PossessedStatue::ownerDied);
        NeoForge.EVENT_BUS.addListener(DeathAdvancements::died);
        NeoForge.EVENT_BUS.addListener(PossessedStatue::login);
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST, Remains::drops);
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST, Remains::dying);   // (slots, for putting things back)
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST, Remains::experience);
        NeoForge.EVENT_BUS.addListener(PlayerEvent.PlayerRespawnEvent.class, Remains::respawn);
        NeoForge.EVENT_BUS.addListener(StasisEvents::keepFriendlyInside);
        NeoForge.EVENT_BUS.addListener(FieldSleep::canSleep);
        NeoForge.EVENT_BUS.addListener(FieldSleep::canContinue);
        NeoForge.EVENT_BUS.addListener(FieldSleep::tick);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.tick.LevelTickEvent.Post.class, FieldData::tickMoves);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.tick.LevelTickEvent.Post.class, FieldData::tickLeases);
        NeoForge.EVENT_BUS.addListener(RitualTime::died);   // (Occultism dawn/dusk rituals move the field's clock: λ-Nero)
        NeoForge.EVENT_BUS.addListener(RitualTime::tick);
        NeoForge.EVENT_BUS.addListener(RitualTime::left);
        NeoForge.EVENT_BUS.addListener(FieldSleep::noWorldSkip);
        // EA's solar panels, light sensors and streetlights see a field's own sun (FieldDaylight.forEa)
        modBus.addListener(net.neoforged.fml.event.lifecycle.InterModEnqueueEvent.class, e -> {
            java.util.function.BiFunction<net.minecraft.world.level.Level, net.minecraft.core.BlockPos, float[]> daylight = FieldDaylight::forEa;
            net.neoforged.fml.InterModComms.sendTo("eln", "daylight", () -> daylight);
        });
        NeoForge.EVENT_BUS.addListener(StasisEvents::levelLoad);
        NeoForge.EVENT_BUS.addListener(StasisEvents::levelUnload);
        NeoForge.EVENT_BUS.addListener(NewChunkGrace::chunkLoad);
        NeoForge.EVENT_BUS.addListener(UnboundTicks::chunkUnload);
        NeoForge.EVENT_BUS.addListener(RegisterCommandsEvent.class, e -> StasisCommands.register(e.getDispatcher()));
        StasisRegistry.register(modBus);
        EndSites.init();
        RuinedCottages.register(modBus);
        StasisNet.register(modBus);
        // GPU profile uploads (ProfileStore): the timeout sweep, a leaving player's upload, a fresh store per server
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.tick.ServerTickEvent.Post.class, ProfileStore::tick);
        NeoForge.EVENT_BUS.addListener(ProfileStore::logout);
        NeoForge.EVENT_BUS.addListener(ProfileStore::stopped);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.tick.PlayerTickEvent.Post.class, Freezing::tick);
        // (the starter suit first: a new player in stopped land is protected by it at once)
        NeoForge.EVENT_BUS.addListener(PlayerEvent.PlayerLoggedInEvent.class, StarterKit::login);
        NeoForge.EVENT_BUS.addListener(PlayerEvent.PlayerLoggedInEvent.class, Freezing::grace);
        NeoForge.EVENT_BUS.addListener(PlayerEvent.PlayerRespawnEvent.class, Freezing::grace);
        NeoForge.EVENT_BUS.addListener(PlayerEvent.PlayerChangedDimensionEvent.class, Freezing::grace);
        NeoForge.EVENT_BUS.addListener(Freezing::logout);
        NeoForge.EVENT_BUS.addListener(Freezing::respawnPosition);
        NeoForge.EVENT_BUS.addListener(StasisEvents::pickup);
        NeoForge.EVENT_BUS.addListener(StasisEvents::itemJoin);
        NeoForge.EVENT_BUS.addListener(FrozenExpiry::join);
        NeoForge.EVENT_BUS.addListener(Launches::join);
        NeoForge.EVENT_BUS.addListener(StasisEvents::incomingDamage);
        NeoForge.EVENT_BUS.addListener(StasisEvents::deathLog);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.tick.ServerTickEvent.Post.class, LocalTime::tick);
        NeoForge.EVENT_BUS.addListener(SpawnCottage::serverStarted);
        NeoForge.EVENT_BUS.addListener(Spread::serverStarted);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.server.ServerStartedEvent.class, e -> Exempt.load(e.getServer()));
        NeoForge.EVENT_BUS.addListener(Spread::serverStopped);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.tick.ServerTickEvent.Post.class, Spread::tick);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.tick.ServerTickEvent.Post.class, SpawnMove::tick);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.tick.ServerTickEvent.Post.class, FrontWarnings::tick);
        // spreading mode's hard mode (the dragon's death) and the End's wall
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.tick.ServerTickEvent.Post.class, HardMode::tick);
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.HIGHEST, HardMode::death);
        NeoForge.EVENT_BUS.addListener(HardMode::travel);
        NeoForge.EVENT_BUS.addListener(HardMode::damage);
        NeoForge.EVENT_BUS.addListener(HardMode::dragonJoin);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.tick.PlayerTickEvent.Post.class, HardMode::playerTick);
        NeoForge.EVENT_BUS.addListener(PlayerEvent.PlayerLoggedInEvent.class, HardMode::login);
        NeoForge.EVENT_BUS.addListener(HardMode::serverStopped);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.tick.ServerTickEvent.Post.class, EndRift::tick);
        NeoForge.EVENT_BUS.addListener(EndRift::entityLeave);
        NeoForge.EVENT_BUS.addListener(EndRift::entityJoin);
        NeoForge.EVENT_BUS.addListener(EndRift::serverStopped);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.tick.PlayerTickEvent.Post.class, EndBarrier::tick);
        NeoForge.EVENT_BUS.addListener(EndBarrier::logout);
        NeoForge.EVENT_BUS.addListener(PlayerEvent.PlayerChangedDimensionEvent.class, Lance::changedDimension);
        NeoForge.EVENT_BUS.addListener(Lance::logout);
        NeoForge.EVENT_BUS.addListener(Lance::serverStopped);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.tick.ServerTickEvent.Post.class, Lance::tick);
        // (after Spread::tick: the clients hear this tick's P)
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.tick.ServerTickEvent.Post.class, SpreadSync::tick);
        NeoForge.EVENT_BUS.addListener(PlayerEvent.PlayerLoggedInEvent.class, SpreadSync::join);
        NeoForge.EVENT_BUS.addListener(PlayerEvent.PlayerRespawnEvent.class, SpreadSync::join);
        NeoForge.EVENT_BUS.addListener(PlayerEvent.PlayerChangedDimensionEvent.class, SpreadSync::join);
        NeoForge.EVENT_BUS.addListener(SpreadSync::leave);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.tick.ServerTickEvent.Post.class, PlayerRates::tick);
        NeoForge.EVENT_BUS.addListener(PlayerRates::logout);
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST, PlayerRates::miningClock);
        NeoForge.EVENT_BUS.addListener(PlayerRates::attackClock);
        NeoForge.EVENT_BUS.addListener(Freezing::onBreakSpeed);
        NeoForge.EVENT_BUS.addListener(StilledLiquids::placeAgainst);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.tick.ServerTickEvent.Post.class, NodeFreezer::tick);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.tick.ServerTickEvent.Post.class, Flames::tick);
        NeoForge.EVENT_BUS.addListener(Flames::chunkLoad);
        NeoForge.EVENT_BUS.addListener(Crystals::chunkLoad);
        NeoForge.EVENT_BUS.addListener(StilledLiquids::use);
        NeoForge.EVENT_BUS.addListener(StilledLiquids::useOnBlock);
        // HIGHEST: the mixin this replaced ran before every listener; another mod's listener must not run the held
        // item's use for a non-op under spawn protection before we cancel it
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.HIGHEST, SpawnUse::useOn);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.tick.ServerTickEvent.Post.class, Gates::tick);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.tick.ServerTickEvent.Post.class, HardRifts::tick);
        NeoForge.EVENT_BUS.addListener(HardRifts::chunkLoad);
        NeoForge.EVENT_BUS.addListener(HardRifts::serverStopped);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.tick.ServerTickEvent.Post.class, StormCrystals::tick);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.tick.ServerTickEvent.Post.class, GateRoom::fallDebris);
        NeoForge.EVENT_BUS.addListener(Crystals::chunkUnload);
        NeoForge.EVENT_BUS.addListener(net.neoforged.neoforge.event.tick.ServerTickEvent.Post.class, Crystals::tick);
        NeoForge.EVENT_BUS.addListener(Flames::watch);
        NodeFreezer.install();
        // an EA macerator grinds riftstone to dust: three sand to one make riftstone glass (Baughn 2026-10-23)
        mods.eln.registry.ElnMachineRecipes.EXTRA.add(() -> mods.eln.Eln.maceratorRecipes.addRecipe(new mods.eln.misc.Recipe(
            new net.minecraft.world.item.ItemStack(StasisRegistry.RIFTSTONE.get()), new net.minecraft.world.item.ItemStack(StasisRegistry.RIFTSTONE_DUST.get()), 4000)));
        // and a rift shard to two rift dust (λ-Nero 2026-11-13: dust only dropped from small and medium crystals)
        mods.eln.registry.ElnMachineRecipes.EXTRA.add(() -> mods.eln.Eln.maceratorRecipes.addRecipe(new mods.eln.misc.Recipe(
            new net.minecraft.world.item.ItemStack(StasisRegistry.RIFT_SHARD.get()), new net.minecraft.world.item.ItemStack(StasisRegistry.RIFT_DUST.get(), 2), 4000)));
        org.erisia.stasis.gametest.StasisGameTests.register(modBus);
    }
}
