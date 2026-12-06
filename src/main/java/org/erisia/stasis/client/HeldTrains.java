package org.erisia.stasis.client;

import net.minecraft.client.Minecraft;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.erisia.stasis.StasisRegistry;

/**
 * St. Elmo's fire on a train a field wagon holds through stopped or slow time (Baughn 2026-12-06, Discord
 * 1579185120760434723): electric sparks crawling along the top edges and corners of each car, now and then a faint soul
 * flame at a corner. Reads only the synced HELD attachment (compat/trainmod/Trains sets it), never trainmod's classes.
 */
public final class HeldTrains {
    private HeldTrains() {
    }

    /** Cars nearer the camera than this get the fire (vanilla drops particles past 32 blocks anyway, but a car is long). */
    static final double NEAR = 48;
    private static final RandomSource RND = RandomSource.create();

    static void tick(ClientTickEvent.Post e) {
        var mc = Minecraft.getInstance();
        Entity viewer = mc.getCameraEntity();
        if (mc.level == null || viewer == null || mc.isPaused()) return;
        Vec3 cam = viewer.position();
        var held = StasisRegistry.HELD.get();
        for (Entity car : mc.level.getEntities((Entity) null, new AABB(cam, cam).inflate(NEAR), x -> x.hasData(held) && x.getData(held)))
            fire(mc, car.getBoundingBox());
    }

    /** 2-4 sparks a tick at random points on the box's top edges, and a soul flame at a top corner one tick in five. */
    static void fire(Minecraft mc, AABB b) {
        int n = 2 + RND.nextInt(3);
        for (int i = 0; i < n; i++) {
            double t = RND.nextDouble(), x, z;
            switch (RND.nextInt(4)) {
                case 0 -> { x = b.minX + t * b.getXsize(); z = b.minZ; }
                case 1 -> { x = b.minX + t * b.getXsize(); z = b.maxZ; }
                case 2 -> { x = b.minX; z = b.minZ + t * b.getZsize(); }
                default -> { x = b.maxX; z = b.minZ + t * b.getZsize(); }
            }
            mc.level.addParticle(ParticleTypes.ELECTRIC_SPARK, x, b.maxY, z,
                (RND.nextDouble() - 0.5) * 0.1, RND.nextDouble() * 0.06, (RND.nextDouble() - 0.5) * 0.1);
        }
        if (RND.nextInt(5) == 0)
            mc.level.addParticle(ParticleTypes.SOUL_FIRE_FLAME, RND.nextBoolean() ? b.minX : b.maxX, b.maxY,
                RND.nextBoolean() ? b.minZ : b.maxZ, 0, 0.01, 0);
    }
}
