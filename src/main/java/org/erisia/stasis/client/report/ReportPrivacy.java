package org.erisia.stasis.client.report;

import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import mods.eln.bugreport.Privacy;
import net.minecraft.client.Minecraft;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import org.erisia.stasis.StasisDelvers;

import java.util.List;
import java.util.Map;

/**
 * What keeps text that players wrote out of one bug report, by EA's rules (mods.eln.bugreport.Privacy): saved data
 * without the texts in it (signs, books, names, channels) or what is in containers, and the rest without other
 * players' names. Paths, addresses and tokens are the Redactor's.
 */
final class ReportPrivacy {
    /** For saved data. Its codes aren't looked for elsewhere: a tag can hold "north" or "none" as well as a name. */
    private final Privacy tags = privacy();
    /** For names: replaced wherever they stand. */
    private final Privacy names = privacy();
    private final String self;

    /** self: the player whose report it is; their own name stays. */
    ReportPrivacy(String self) {
        this.self = self;
    }

    private static Privacy privacy() {
        return new Privacy(Privacy::registered, (x, y, z) -> true, StasisDelvers.MODID);
    }

    static ReportPrivacy of(Minecraft mc) {
        ReportPrivacy p = new ReportPrivacy(mc.player.getGameProfile().name());
        if (mc.getConnection() != null) mc.getConnection().getOnlinePlayers().forEach(i -> p.name(i.getProfile().name()));
        return p;
    }

    /** Somebody's name, or one they gave something: it goes, wherever it stands. */
    void name(String s) {
        if (s != null && !s.equals(self)) names.names(List.of(s));
    }

    /** A text that may be a player's: a registered id stays, anything else becomes a code. */
    String text(String s) {
        return s.isEmpty() || Privacy.registered(s) ? s : tags.code(s);
    }

    /** Saved data without players' texts and what is in containers. */
    CompoundTag tag(CompoundTag t) {
        return tags.clean(t);
    }

    /** The same, as JSON. */
    JsonElement json(CompoundTag t) {
        return NbtOps.INSTANCE.convertTo(JsonOps.INSTANCE, tag(t));
    }

    /** Text without the names. */
    String scrub(String s) {
        return names.scrub(s);
    }

    JsonElement scrub(JsonElement e) {
        return names.scrub(e);
    }

    /** The zip's texts, all but report.json (which is scrubbed as a tree). */
    static void put(Map<String, byte[]> zip, String file, String text, ReportPrivacy p) {
        if (text != null) zip.put(file, p.scrub(text).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
}
