package com.breadandbayonets.ai;

import com.breadandbayonets.core.MarchMode;
import com.breadandbayonets.core.Side;

import java.util.*;

/**
 * The scenario bias of the AI, and nothing more: for each known column an axis
 * of nodes it would like to move along, a role, an echelon lag and how bold it
 * is about food and battle. This is deliberately in the AI, not the engine —
 * the engine knows no axes, no objectives and no dates for anybody, and a
 * human player is free to do something else entirely. The same
 * {@link AiPlayer} code plays both sides from these parameters; an unknown
 * column simply garrisons where it stands.
 *
 * <p>The axes are the historical lines of operation, used as a preference:
 * the Swedish main body down the coast road and then inland to Lappo, Sandels
 * light through Pulkkila and Idensalmi to Kuopio, Fieandt to Perho/Lintulaks;
 * the Russian northern corps delaying down the same coast road toward its
 * magazines, Barclay back toward Idensalmi, the 14th Division regiments north
 * from Tammerfors, Vlastov through Karstula. Caution differs by column, not by
 * nation: Tuchkov's corps had retreat orders and a magazine it could not
 * reach, so it gives ground to a clearly larger reported force, while a
 * garrison or Barclay's fresh corps does not. Sandels carries a smaller food
 * reserve and accepts worse odds, which is the one personality judgement here.
 */
public final class AiPlans {
    private AiPlans() {}

    public enum Role { ADVANCE, DELAY, SCREEN, GARRISON }

    /**
     * @param axis nodes in order (for DELAY/SCREEN: the fallback line, toward base)
     * @param lag echelon lag in axis nodes behind the group's vanguard
     * @param reserveFoodDays food wanted in the train beyond the march itself
     * @param attackRatio friendly mass wanted per reported defender
     * @param standRatio reported enemy per local friendly at which a delaying
     *                   column gives ground instead of being beaten in place
     * @param restFatigue fatigue at which a column halts to rest if it can eat
     */
    public record Plan(String group, Role role, List<String> axis, int lag, MarchMode mode,
                       double reserveFoodDays, double attackRatio, double standRatio,
                       double restFatigue) {
        public Plan { axis = List.copyOf(axis); }
    }

    private static Plan advance(String g, List<String> axis, int lag) {
        return new Plan(g, Role.ADVANCE, axis, lag, MarchMode.NORMAL, 1.2, 1.20, 1.4, 66);
    }
    private static Plan light(String g, List<String> axis, double reserve, double attack) {
        return new Plan(g, Role.ADVANCE, axis, 0, MarchMode.LIGHT, reserve, attack, 1.4, 72);
    }
    private static Plan delay(String g, List<String> axis, double stand) {
        return new Plan(g, Role.DELAY, axis, 0, MarchMode.NORMAL, 1.2, 1.45, stand, 80);
    }
    private static Plan screen(String g, List<String> axis) {
        return new Plan(g, Role.SCREEN, axis, 0, MarchMode.LIGHT, 0.8, 1.6, 0.9, 84);
    }
    private static Plan garrison(String g, String node) {
        return new Plan(g, Role.GARRISON, List.of(node), 0, MarchMode.NORMAL, 1.2, 1.45, 99, 80);
    }

    public static Map<String, Plan> forSide(Side side) {
        Map<String, Plan> m = new LinkedHashMap<>();
        if (side == Side.SWEDISH) {
            List<String> coast = List.of("siikajoki", "brahestad", "kalajoki", "gamlakarleby",
                    "jakobstad", "nykarleby", "lappo", "kuortane");
            // One brigade to a district where possible: the echelon is supply,
            // not ceremony. Massing against a reported enemy overrides it.
            m.put("brigade2_dobeln", advance("coast", coast, 0));
            m.put("brigade4_cronstedt", advance("coast", coast, 1));
            m.put("brigade3_gripenberg", advance("coast", coast, 2));
            m.put("brigade1_palmfelt", advance("coast", coast, 3));
            m.put("hq_klingspor", advance("coast", coast, 2));
            m.put("brigade5_sandels", light("sandels",
                    List.of("siikajoki", "pulkkila", "idensalmi", "kuopio"), 0.7, 1.00));
            m.put("uleaborg_garrison", garrison("garrison", "uleaborg"));
            m.put("fieandt", light("fieandt",
                    List.of("kalajoki", "gamlakarleby", "perho", "lintulaks"), 0.8, 1.20));
            m.put("bergenstrahle", new Plan("vasa", Role.ADVANCE, List.of("vasa", "lillkyro"),
                    0, MarchMode.NORMAL, 1.0, 1.30, 1.4, 80));
        } else {
            List<String> fallback = List.of("brahestad", "kalajoki", "gamlakarleby", "jakobstad",
                    "nykarleby", "lappo", "kuortane", "alavo", "virdois", "ruovesi", "tammerfors");
            // Retreat orders, drivers mutinous, no magazine in reach at
            // Brahestad: the northern corps preserves itself.
            m.put("tuchkov_main", delay("north", fallback, 1.00));
            m.put("rajevskij", delay("north", fallback, 1.00));
            m.put("kulnev", new Plan("north", Role.DELAY, fallback, 0, MarchMode.LIGHT,
                    0.8, 1.20, 1.00, 84));
            m.put("obuhov", delay("savolax", List.of("pulkkila", "idensalmi", "kuopio"), 1.6));
            m.put("kuopio_garrison", garrison("garrison", "kuopio"));
            m.put("perho_post", screen("posts", List.of("perho", "lintulaks", "karstula", "saarijarvi")));
            m.put("gamlakarleby_guard", screen("posts", fallback.subList(2, fallback.size())));
            m.put("nykarleby_picket", screen("posts", fallback.subList(4, fallback.size())));
            m.put("vasa_post", screen("posts", List.of("vasa", "lillkyro", "ilmola", "kauhajoki", "tavastkyro", "tammerfors")));
            m.put("narpes_post", screen("posts", List.of("narpes", "lappfjard", "bjorneborg")));
            m.put("orlov_denisov", new Plan("coastwatch", Role.DELAY,
                    List.of("lappfjard", "bjorneborg"), 0, MarchMode.LIGHT, 0.8, 1.45, 1.1, 84));
            m.put("bjorneborg_garrison", garrison("garrison", "bjorneborg"));
            m.put("tammerfors_garrison", garrison("garrison", "tammerfors"));
            m.put("barclay", new Plan("barclay", Role.ADVANCE,
                    List.of("kuopio", "idensalmi", "pulkkila"), 0, MarchMode.NORMAL, 1.2, 1.20, 1.5, 80));
            List<String> north = List.of("tammerfors", "ruovesi", "virdois", "alavo", "kuortane", "lappo");
            m.put("petrovsk", advance("tammerfors", north, 0));
            m.put("pernau", advance("tammerfors", north, 1));
            m.put("vlastov", advance("vlastov",
                    List.of("saarijarvi", "karstula", "lintulaks", "perho"), 0));
        }
        return m;
    }
}
