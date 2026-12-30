package wiki.creeper.harbor.common.content.type;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import wiki.creeper.harbor.common.content.ContentType;
import wiki.creeper.harbor.common.content.ParseContext;
import wiki.creeper.harbor.common.yaml.YamlNode;

/** Ordered, plain-text guides. A missing file or omitted topic disables its first-use hint. */
public record GuideBook(List<Section> sections) {
    public static final ContentType.Single<GuideBook> TYPE =
            new ContentType.Single<>("guides", "guides.yml", false, GuideBook::parse);

    public GuideBook {
        sections = List.copyOf(sections);
    }

    public record Section(String title, List<Entry> entries) {
        public Section {
            entries = List.copyOf(entries);
        }
    }

    public record Page(String title, List<String> aliases, List<String> steps, String tip) {
        public Page {
            aliases = List.copyOf(aliases);
            steps = List.copyOf(steps);
        }
    }

    public record Entry(
            GuideTopic topic, String name, String first, List<String> aliases, List<Page> pages) {
        public Entry {
            aliases = List.copyOf(aliases);
            pages = List.copyOf(pages);
        }

        private Stream<String> keys() {
            return Stream.concat(
                            Stream.concat(Stream.of(topic.id(), name), aliases.stream()),
                            pages.stream().flatMap(p -> p.aliases().stream()))
                    .map(GuideBook::key);
        }

        /**
         * A direct link to an activity always starts at the beginning. A more specific search can
         * take the reader straight to the relevant page.
         */
        public int startPage(String query) {
            String term = key(query);
            for (int i = 1; i < pages.size(); i++) {
                if (pages.get(i).aliases().stream().map(GuideBook::key).anyMatch(term::equals))
                    return i;
            }
            return 0;
        }

        private int rank(String term) {
            if (keys().anyMatch(term::equals)) return 0;
            if (keys().anyMatch(k -> k.startsWith(term))) return 1;
            if (keys().anyMatch(k -> k.contains(term))) return 2;
            return pages.stream()
                            .flatMap(
                                    p ->
                                            Stream.concat(
                                                    Stream.of(p.title(), p.tip()),
                                                    p.steps().stream()))
                            .map(GuideBook::key)
                            .anyMatch(k -> k.contains(term))
                    ? 3
                    : -1;
        }
    }

    private static String key(String input) {
        String term = input.strip().replace(" ", "").toLowerCase(Locale.ROOT);
        return term.startsWith("/") ? term.substring(1) : term;
    }

    private Stream<Entry> entries() {
        return sections.stream().flatMap(s -> s.entries().stream());
    }

    public Optional<Entry> find(GuideTopic topic) {
        return entries().filter(e -> e.topic() == topic).findFirst();
    }

    public Optional<Entry> exact(String query) {
        String term = key(query);
        return entries().filter(e -> e.keys().anyMatch(term::equals)).findFirst();
    }

    public List<Entry> search(String query) {
        String term = key(query);
        if (term.isEmpty()) return List.of();
        record Match(Entry entry, int rank) {}
        return entries()
                .map(e -> new Match(e, e.rank(term)))
                .filter(m -> m.rank() >= 0)
                .sorted(Comparator.comparingInt(Match::rank))
                .map(Match::entry)
                .toList();
    }

    static GuideBook parse(YamlNode root, ParseContext ctx) {
        root.allowOnly(Set.of("sections"));
        var ids = EnumSet.noneOf(GuideTopic.class);
        Set<String> keys = new HashSet<>();
        Set<String> titles = new HashSet<>();
        List<Section> sections = new ArrayList<>();
        for (var section : root.list("sections")) {
            section.allowOnly(Set.of("title", "guides"));
            String title = text(section, section.string("title"), 12);
            if (!titles.add(key(title))) section.error("분야가 중복됩니다: " + title);
            List<Entry> entries = new ArrayList<>();
            for (var guide : section.list("guides")) {
                guide.allowOnly(Set.of("id", "name", "first", "aliases", "pages"));
                String id = guide.string("id");
                var topic = GuideTopic.find(id);
                if (topic.isEmpty() || !ids.add(topic.get())) {
                    guide.error("등록되지 않았거나 중복된 가이드 ID입니다: " + id);
                    continue;
                }
                String name = text(guide, guide.string("name"), 12);
                String first = text(guide, guide.string("first"), 36);
                var aliases = aliases(guide);
                var pages = pages(guide);
                if (pages.isEmpty() || pages.size() > 2) {
                    guide.error("가이드는 1~2쪽으로 작성하세요: " + id);
                    continue;
                }
                var entry = new Entry(topic.get(), name, first, aliases, pages);
                entry.keys()
                        .forEach(
                                k -> {
                                    if (k.isBlank() || !keys.add(k))
                                        guide.error("비어 있거나 중복된 검색 이름입니다: " + k);
                                });
                entries.add(entry);
            }
            if (entries.isEmpty()) section.error("분야마다 가이드가 필요합니다: " + title);
            else sections.add(new Section(title, entries));
        }
        return new GuideBook(sections);
    }

    private static List<String> aliases(YamlNode node) {
        return node.list("aliases").stream().map(a -> text(a, a.asString(), 24)).toList();
    }

    private static List<Page> pages(YamlNode guide) {
        List<Page> pages = new ArrayList<>();
        for (var p : guide.list("pages")) {
            p.allowOnly(Set.of("title", "aliases", "steps", "tip"));
            String title = text(p, p.string("title"), 14);
            var steps = p.list("steps").stream().map(s -> text(s, s.asString(), 48)).toList();
            String tip = text(p, p.string("tip"), 48);
            if (steps.size() < 2 || steps.size() > 3) p.error("한 쪽에 2~3단계를 작성하세요: " + title);
            else pages.add(new Page(title, aliases(p), steps, tip));
        }
        return pages;
    }

    private static String text(YamlNode at, String raw, int max) {
        String value = raw.strip();
        if (value.isEmpty()
                || value.length() > max
                || raw.chars().anyMatch(Character::isISOControl))
            at.error("가이드 문구는 한 줄에 1~" + max + "자로 작성하세요: " + value);
        return value;
    }
}
