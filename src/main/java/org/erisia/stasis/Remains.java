package org.erisia.stasis;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.living.LivingExperienceDropEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Every player death leaves a {@link Statue} holding what would have dropped, not just a freeze (Baughn, msg
 * 1562051850273034272: he died in running land before hard mode and turned into items). Where time runs the statue
 * falls and lies there as remains; in stopped land it stands, as a frozen one does.
 * <ul>
 *   <li>The drops of any death (Curios slots and other mods' additions too) go into the statue: LivingDropsEvent at
 *       LOWEST, after everyone else has added theirs.</li>
 *   <li>A freeze already made its statue ({@link Freezing#freeze}, {@link #FREEZING}); what the death still drops
 *       (accessory slots) joins it.</li>
 *   <li>Experience: as much as vanilla would drop (Baughn), level x 7, at most 100 ({@link Statue#points}); no orbs.</li>
 *   <li>keepInventory: nothing drops, so no statue.</li>
 *   <li>The owner hears where it is when they respawn.</li>
 * </ul>
 */
public final class Remains {
    private Remains() {
    }

    /** The statue a freeze is making for this player, while its death runs (server thread). */
    static final Map<UUID, Statue> FREEZING = new ConcurrentHashMap<>();
    /** Each player's latest remains (memory only): where they lie is told at respawn, after any fall. */
    private static final Map<UUID, Statue> WHERE = new ConcurrentHashMap<>();

    static boolean keeps(ServerLevel level) {
        return level.getGameRules().get(net.minecraft.world.level.gamerules.GameRules.KEEP_INVENTORY);
    }

    /** No experience orbs from a player: the remains hold it all. */
    static void experience(LivingExperienceDropEvent e) {
        if (e.getEntity() instanceof ServerPlayer p && !keeps(p.level())) e.setDroppedExperience(0);
    }

    /** Per dying player: their inventory's stacks (by identity: the drops are the same objects) and slots. */
    static final java.util.Map<java.util.UUID, java.util.Map<ItemStack, Integer>> SLOTS = new java.util.HashMap<>();
    /** Per dying player: their worn accessories (Curios) and slots ("identifier#index"). */
    static final java.util.Map<java.util.UUID, java.util.Map<ItemStack, String>> CURIOS = new java.util.HashMap<>();

    /** Just before the death drops: where each stack sat. */
    static void dying(net.neoforged.neoforge.event.entity.living.LivingDeathEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer p)) return;
        java.util.Map<ItemStack, Integer> m = new java.util.IdentityHashMap<>();
        var inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) if (!inv.getItem(i).isEmpty()) m.put(inv.getItem(i), i);
        SLOTS.put(p.getUUID(), m);
        CURIOS.put(p.getUUID(), CuriosCompat.slots(p));
    }

    static void drops(LivingDropsEvent e) {
        if (!(e.getEntity() instanceof ServerPlayer p) || p.isSpectator()) return;
        ServerLevel level = p.level();
        Statue statue = FREEZING.get(p.getUUID());
        boolean fresh = statue == null;
        int xp = keeps(level) ? 0 : Statue.points(p);
        if (fresh && e.getDrops().isEmpty() && xp <= 0) return;
        if (fresh) {
            statue = Statue.remains(level, p, xp);
            p.totalExperience = 0;
            p.experienceLevel = 0;
            p.experienceProgress = 0;
        }
        java.util.Map<ItemStack, Integer> where = SLOTS.remove(p.getUUID());
        java.util.Map<ItemStack, String> worn = CURIOS.remove(p.getUUID());
        java.util.List<java.util.Map.Entry<ItemStack, String>> unmatched = worn == null ? new java.util.ArrayList<>() : new java.util.ArrayList<>(worn.entrySet());
        for (ItemEntity item : e.getDrops()) {
            ItemStack st = item.getItem();
            if (st.isEmpty()) continue;
            // (each item's inventory slot, from just before the death, so it goes back there: Statue.crumble; an
            // accessory its Curios slot, Baughn: the pendant and the backpack ended up in the main inventory)
            Integer slot = where == null ? null : where.get(st);
            String curio = null;
            if (slot == null) {
                for (var it = unmatched.iterator(); it.hasNext(); ) {
                    var w = it.next();
                    if (w.getKey() == st || ItemStack.matches(w.getKey(), st)) {
                        curio = w.getValue();
                        it.remove();
                        break;
                    }
                }
            }
            statue.add(st.copy(), slot == null ? -1 : slot, curio);
        }
        e.getDrops().clear();
        if (fresh) {
            level.addFreshEntity(statue);
            StasisDelvers.LOG.info("{} died at {}: remains with {} stacks, {} xp", p.getName().getString(),
                statue.blockPosition().toShortString(), statue.items().size(), statue.xp());
        }
        // a body in a static rift is always taken (Baughn: the core; nero 2026-11-27: anywhere in one): it walks out after
        // its owner
        if (inStaticRift(level, statue.blockPosition()) && PossessedStatue.takeFromRift(level, statue) != null) {
            RIFT_TAKEN.add(p.getUUID());
            return;
        }
        WHERE.put(p.getUUID(), statue);
    }

    /** Inside a rift's core (StaticDeeps.inRift), or the GameTests' stand-in rift. */
    static boolean inRiftCore(ServerLevel level, net.minecraft.core.BlockPos p) {
        return testRift != null ? testRift.test(p) : StaticDeeps.inRift(level, p.getX(), p.getY(), p.getZ());
    }

    /** Anywhere in a static rift, as Freezing.hazard: its core, and where the land is stopped (a body in a working field is
     *  within reach, and a possessed one couldn't stand there) its outer zone or a strata pocket in a rift spell. */
    static boolean inStaticRift(ServerLevel level, net.minecraft.core.BlockPos p) {
        if (inRiftCore(level, p)) return true;
        if (!RiftFauna.inStopped(level, p)) return false;
        if (!PossessedStatue.clearOfZone(level, p)) return true;
        Pockets.Weather w = Pockets.at(level, p.getX(), p.getY(), p.getZ());
        return w != null && w.state() == Pockets.State.RIFT;
    }

    /** GameTests: a stand-in for where a rift's core is (building a real rift there is a test of its own). */
    public static volatile java.util.function.Predicate<net.minecraft.core.BlockPos> testRift;

    /** A dimension as players call it ("Overworld", "the Nether", "the End"); another mod's by its id's path. */
    static String dimensionName(net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dim) {
        if (dim == net.minecraft.world.level.Level.OVERWORLD) return "Overworld";
        if (dim == net.minecraft.world.level.Level.NETHER) return "the Nether";
        if (dim == net.minecraft.world.level.Level.END) return "the End";
        return dim.identifier().getPath();
    }

    /** Owners whose body rose possessed in a rift: told so at respawn. */
    static final java.util.Set<java.util.UUID> RIFT_TAKEN = new java.util.HashSet<>();

    static void respawn(PlayerEvent.PlayerRespawnEvent e) {
        if (e.isEndConquered() || !(e.getEntity() instanceof ServerPlayer p)) return;
        if (RIFT_TAKEN.remove(p.getUUID()))
            p.sendSystemMessage(Component.literal("Something took your body in the rift. It is coming out after you."));
        Statue s = WHERE.remove(p.getUUID());
        if (s != null && (s.getRemovalReason() == null || !s.getRemovalReason().shouldDestroy())) {   // (unloaded: its last place)
            var at = s.restingPlace();   // (still sinking through the sea: where it will lie)
            p.sendSystemMessage(Component.literal(String.format("Your remains lie at %d %d %d (%s).", at.getX(), at.getY(), at.getZ(),
                dimensionName(s.level().dimension()))));
            reachable(p, s);
        }
    }

    /**
     * Remains hanging in mid-air (frozen mid-fall in stopped land) are a death point nothing can land on: Occultism's
     * wormhole set with a recovery compass found no floor there and wouldn't go (λ-Nero 2026-11-07). The player's last
     * death point becomes the ground under them, the same column, so the compass still points the same way.
     */
    public static void reachable(ServerPlayer p, Statue s) {
        if (s.isRemoved() || !(s.level() instanceof ServerLevel level) || !level.isLoaded(s.blockPosition())) return;
        var ground = s.groundBelow();
        if (ground.getY() < s.blockPosition().getY() - 2) {
            StasisNet.sendDeathPoint(p, level, ground);   // (the client's compass too: the respawn packet carried the old point)
        }
    }
}
