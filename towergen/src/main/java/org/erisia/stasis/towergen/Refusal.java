package org.erisia.stasis.towergen;

/**
 * Why the generator refuses a layout: the game must not build it (show the message instead). Two ways to get one:
 * {@link RefusedException} from {@code TowerGen.build} when no tower can be made at all (the stay rule), or
 * {@link TowerGen.Result#refusal} on a tower that was built but does not stand (kept for previews). Use
 * {@link TowerGen#refusalOf} / {@link TowerGen#check} to get either in one place.
 * <p>
 * message is the solver's full account (logs, previews). boom, above and maxLength say the same for players in a line
 * (the game's console has three): the refused boom (null: the whole tower), the boom its stays must stay under (null:
 * the mast's top), and the longest it may be where it is (0: shortening alone won't do).
 */
public record Refusal(Reason reason, String message, Layout.Boom boom, Layout.Boom above, int maxLength) {
    public Refusal(Reason reason, String message) {
        this(reason, message, null, null, 0);
    }

    public enum Reason {
        /** A boom's stays can't anchor at or below the next boom level above it (Spine.anchorLevel) with enough rise. */
        STAY_RISE,
        /** The boom library has no valid design for a boom at its stay rise (the offline solve failed for that key). */
        NO_BOOM_DESIGN,
        /** The tower needs members beyond the catalogue (utilisation over the limit after all fallbacks): too tall
         *  for its booms. */
        OVER_CATALOGUE
    }

    @Override public String toString() { return reason + ": " + message; }
}
