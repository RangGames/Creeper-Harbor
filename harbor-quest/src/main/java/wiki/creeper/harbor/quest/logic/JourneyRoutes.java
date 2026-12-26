package wiki.creeper.harbor.quest.logic;

import java.util.List;
import java.util.Set;

/** Classify the first four voyages, excluding plaza, minigames and later waters. */
public final class JourneyRoutes {
    private JourneyRoutes() {}

    private static final Set<String> BAY =
            Set.of(
                    "bawi_red_crab",
                    "bawi_gather",
                    "harbor_tackle_errand",
                    "cook_intro",
                    "artisan_intro",
                    "post_intro",
                    "auctioneer_intro",
                    "navigator_intro",
                    "dockkeeper_intro",
                    "shore_intro",
                    "trapper_intro",
                    "aircrew_intro");
    public static final List<String> INCOME =
            List.of(
                    "lesson_3_01_shell",
                    "lesson_3_02_board",
                    "lesson_3_03_supper",
                    "lesson_3_04_market",
                    "lesson_3_05_auction",
                    "lesson_3_06_flight",
                    "lesson_3_07_gauge",
                    "lesson_3_12_manifest",
                    "lesson_3_10_tier");

    public static int chapter(String name) {
        if (name.equals("lesson_1_11_party")) return 0;
        if (name.startsWith("lesson_") && name.length() > 9 && name.charAt(8) == '_') {
            int n = Character.digit(name.charAt(7), 10);
            return n >= 1 && n <= 4 ? n : 0;
        }
        if (name.startsWith("tale_harbor_") || BAY.contains(name)) return 1;
        if (name.startsWith("tale_swamp_")
                || name.startsWith("moss_")
                || name.equals("swamp_journal")) return 2;
        if (name.startsWith("tale_coral_isles_") || name.startsWith("coral_")) return 3;
        if (name.startsWith("tale_cinder_")
                || name.startsWith("tale_lava_lake_")
                || name.equals("lava_lake_journal")) return 4;
        return switch (name) {
            case "journey_skills",
                    "journey_breath",
                    "journey_forge",
                    "journey_chart",
                    "journey_yard",
                    "journey_school",
                    "journey_calendar",
                    "journey_crew",
                    "journey_title",
                    "journey_neighbors" ->
                    1;
            case "journey_marsh",
                    "journey_parts",
                    "journey_islet",
                    "journey_flight",
                    "journey_trap",
                    "journey_trade",
                    "journey_treasure" ->
                    2;
            case "journey_outer",
                    "journey_orders",
                    "journey_wreck",
                    "journey_specialty",
                    "journey_gallery" ->
                    3;
            case "journey_basalt", "journey_plot", "journey_flame" -> 4;
            default -> 0;
        };
    }

    public static List<String> stops(String region) {
        return switch (region) {
            case "swamp" ->
                    List.of(
                            "moss_pilot_intro",
                            "moss_cook_intro",
                            "journey_marsh",
                            "tale_swamp_001",
                            "tale_swamp_011",
                            "moss_tackle_intro",
                            "moss_trade_intro",
                            "moss_guide_intro");
            case "coral_isles" ->
                    List.of(
                            "coral_pilot_intro",
                            "coral_tackle_intro",
                            "journey_outer",
                            "tale_coral_isles_001",
                            "tale_coral_isles_011",
                            "coral_cook_intro",
                            "coral_auction_intro");
            case "lava_lake" ->
                    List.of(
                            "tale_cinder_001",
                            "lesson_4_12_knot",
                            "lesson_4_11_lamp",
                            "tale_cinder_004",
                            "journey_basalt",
                            "lesson_4_13_scoop",
                            "lesson_4_14_heel");
            default ->
                    List.of(
                            "journey_skills",
                            "journey_breath",
                            "tale_harbor_001",
                            "tale_harbor_011",
                            "journey_forge",
                            "lesson_1_07_wood",
                            "journey_chart");
        };
    }

    public static int page(String raw, int pages) {
        if (raw.length() > 5 || !raw.matches("[0-9]+")) return 1;
        return Math.clamp(Integer.parseInt(raw), 1, Math.max(1, pages));
    }
}
