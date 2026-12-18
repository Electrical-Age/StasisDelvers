package org.erisia.stasis;

/** A tower's booms: how far they stretch its field (Baughn 2026-10-18), and how that reads for players. Pure. */
public final class TowerBooms {
    private TowerBooms() {
    }

    /** A side reaches 1 + k * (its longest boom's share of its allowed length, H - y) (Field.Stretch). */
    public static Field.Stretch stretch(org.erisia.stasis.towergen.Layout layout, double k) {
        double[] f = new double[4];
        for (var b : layout.booms()) {
            int room = layout.H() - b.y();
            if (room > 0) f[b.dir()] = Math.max(f[b.dir()], Math.min(1.0, b.length() / (double) room));
        }
        return new Field.Stretch(1 + k * f[0], 1 + k * f[1], 1 + k * f[2], 1 + k * f[3]);
    }

    /**
     * The booms for players (Baughn 2026-10-30: the wording on boom sizes was unclear): each as its side, its length of
     * the most it may have (the mast above where it starts), and how far the field reaches that way (on a side's first
     * boom, times its radius), e.g. "Booms (length/max, reach): east 6/8 1.38×, north 4/4 1.50×." With none, what a boom
     * would do. Tight:
     * the console shows three lines of the structure text, this last (AdventurAgent 2026-11-22: four booms' wording ran
     * past them).
     */
    public static String text(org.erisia.stasis.towergen.Layout layout, double k) {
        String[] side = {"east", "south", "west", "north"};
        if (layout.booms().isEmpty())
            return String.format("No booms: a full-length boom stretches the field its way up to %.2f×.", 1 + k);
        var t = stretch(layout, k);
        double[] reach = {t.e(), t.s(), t.w(), t.n()};
        boolean[] told = new boolean[4];
        var parts = new java.util.ArrayList<String>();
        for (var b : layout.booms()) {
            int room = Math.max(0, layout.H() - b.y());
            String part = String.format("%s %d/%d", side[b.dir()], b.length(), room);
            if (!told[b.dir()] && reach[b.dir()] > 1 + 1e-9) part += String.format(" %.2f×", reach[b.dir()]);
            told[b.dir()] = true;
            parts.add(part);
        }
        return "Booms (length/max, reach): " + String.join(", ", parts) + ".";
    }
}
