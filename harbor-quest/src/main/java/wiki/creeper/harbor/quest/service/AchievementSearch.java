package wiki.creeper.harbor.quest.service;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import wiki.creeper.harbor.quest.content.AchievementDef.Achievement;

/** A page uses a suffix so a fish number or an episode number can be searched on its own. */
record AchievementSearch(String query, String filter, String term, int page) {
    static final String ALL = "전체";
    static final String MISSING = "미달성";
    static final String OWNED = "달성";
    private static final Pattern PAGE = Pattern.compile("(?:^| )([1-9][0-9]{0,5})쪽$");
    private static final Pattern SPACE = Pattern.compile("\\s+");

    private static final Pattern MARKS = Pattern.compile("[\\s「」『』〈〉《》·'’‘]+");
    private static final Pattern EPISODE = Pattern.compile("([0-9]+)/[0-9]+화");

    static AchievementSearch parse(String text) {
        String query = SPACE.matcher(text.strip()).replaceAll(" ");
        var suffix = PAGE.matcher(query);
        int page = 1;
        if (suffix.find()) {
            page = Integer.parseInt(suffix.group(1));
            query = query.substring(0, suffix.start());
        }
        String first = query.split(" ", 2)[0];
        String filter =
                first.equals(ALL) || first.equals(MISSING) || first.equals(OWNED) ? first : "";
        String term = normalize(query.substring(filter.length()));
        return new AchievementSearch(query, filter, term, page);
    }

    static String normalize(String text) {
        String plain = MARKS.matcher(text).replaceAll("").toLowerCase(Locale.ROOT);
        return EPISODE.matcher(plain).replaceAll("$1화");
    }

    boolean overview() {
        return query.isEmpty();
    }

    String keyword() {
        return query.substring(filter.length()).strip();
    }

    AchievementSearch filtered(String next) {
        return parse(next + " " + keyword());
    }

    String command(int target) {
        return "/업적 " + (query.isEmpty() ? "" : query + " ") + target + "쪽";
    }

    List<Achievement> find(AchievementIndex index, Set<String> done) {
        var tab =
                index.tabs.entrySet().stream()
                        .filter(e -> normalize(e.getValue()).equals(term))
                        .map(Map.Entry::getKey)
                        .findFirst();
        List<Achievement> pool =
                tab.map(k -> index.byTab.getOrDefault(k, List.of()))
                        .orElse(index.def.achievements());
        return pool.stream()
                .filter(
                        a -> {
                            boolean earned = done.contains(a.id());
                            if ((filter.equals(MISSING) && earned)
                                    || (filter.equals(OWNED) && !earned)) return false;
                            if (term.isEmpty() || tab.isPresent()) return true;
                            if (a.hidden() && !earned) return false;
                            return index.search.getOrDefault(a.id(), "").contains(term);
                        })
                .toList();
    }
}
