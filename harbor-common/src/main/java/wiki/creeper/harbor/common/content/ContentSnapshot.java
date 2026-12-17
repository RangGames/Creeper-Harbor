package wiki.creeper.harbor.common.content;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.id.HarborId;

/**
 * Immutable snapshot of all content. A reload builds a new snapshot and swaps a single reference,
 * so readers can use it without locking.
 */
public final class ContentSnapshot {

    private static final ContentSnapshot EMPTY = new ContentSnapshot(Map.of(), Map.of());

    private final Map<String, Map<HarborId, Object>> entries;
    private final Map<String, Object> singles;
    private final Map<String, Map<HarborId, Object>> sourceEntries;

    /**
     * References collected per type during parsing. Kept so that a partial reload can recheck
     * references of types that were not re-read.
     */
    private final Map<String, List<ParseContext.Reference>> references;

    ContentSnapshot(Map<String, Map<HarborId, Object>> entries, Map<String, Object> singles) {
        this(entries, singles, Map.of());
    }

    ContentSnapshot(
            Map<String, Map<HarborId, Object>> entries,
            Map<String, Object> singles,
            Map<String, List<ParseContext.Reference>> references) {
        Map<String, Map<HarborId, Object>> copy = new HashMap<>();
        entries.forEach((k, v) -> copy.put(k, Collections.unmodifiableMap(v)));
        this.entries = Collections.unmodifiableMap(copy);
        this.sourceEntries = this.entries;
        this.singles = Map.copyOf(singles);
        Map<String, List<ParseContext.Reference>> refs = new HashMap<>();
        references.forEach((k, v) -> refs.put(k, List.copyOf(v)));
        this.references = Collections.unmodifiableMap(refs);
    }

    private ContentSnapshot(ContentSnapshot source, Map<String, Map<HarborId, Object>> visible) {
        sourceEntries = source.sourceEntries;
        entries = Map.copyOf(visible);
        singles = source.singles;
        references = source.references;
    }

    // Validate all definitions, but publish only released species and their playable content.
    // Keep the original maps for reference validation and reversible partial reloads.
    ContentSnapshot published() {
        if (!(singles.get(Balance.TYPE.name()) instanceof Balance balance)) {
            return this;
        }
        int limit = balance.integer("fishing.public_max_no", Integer.MAX_VALUE);
        Set<HarborId> hidden = new HashSet<>();
        all(FishDef.TYPE)
                .forEach(
                        (id, fish) -> {
                            if (fish.no() > limit) hidden.add(id);
                        });
        if (hidden.isEmpty()) return this;
        Map<String, Map<HarborId, Object>> visible = new HashMap<>(entries);
        exclude(visible, FishDef.TYPE.name(), hidden);
        references.forEach(
                (type, refs) -> {
                    Set<HarborId> dependent = new HashSet<>();
                    for (ParseContext.Reference ref : refs) {
                        HarborId owner = ref.owner();
                        if (owner != null
                                && ref.targetType().equals(FishDef.TYPE.name())
                                && hidden.contains(ref.id())) {
                            dependent.add(owner);
                        }
                    }
                    if (!dependent.isEmpty()) exclude(visible, type, dependent);
                });
        return new ContentSnapshot(this, visible);
    }

    private static void exclude(
            Map<String, Map<HarborId, Object>> visible, String type, Set<HarborId> ids) {
        Map<HarborId, Object> kept = new TreeMap<>(visible.getOrDefault(type, Map.of()));
        kept.keySet().removeAll(ids);
        visible.put(type, Collections.unmodifiableMap(kept));
    }

    public static ContentSnapshot empty() {
        return EMPTY;
    }

    /**
     * Restore an already earned trap item without putting its species back in the playable catalog.
     */
    public Optional<FishDef> savedCatch(wiki.creeper.harbor.common.id.FishId fish) {
        Object value = sourceEntries.getOrDefault(FishDef.TYPE.name(), Map.of()).get(fish.id());
        return value instanceof FishDef def ? Optional.of(def) : Optional.empty();
    }

    /** All entries of a type (by ID). */
    @SuppressWarnings("unchecked")
    public <T> Map<HarborId, T> all(ContentType.Entries<T> type) {
        return (Map<HarborId, T>) (Map<HarborId, ?>) entries.getOrDefault(type.name(), Map.of());
    }

    public <T> Optional<T> get(ContentType.Entries<T> type, HarborId id) {
        return Optional.ofNullable(all(type).get(id));
    }

    /** Value of a single-file type. IllegalStateException if the type is not registered. */
    @SuppressWarnings("unchecked")
    public <T> T single(ContentType.Single<T> type) {
        @Nullable Object value = singles.get(type.name());
        if (value == null) {
            throw new IllegalStateException("콘텐츠 형식 '" + type.name() + "'가 로드되지 않았습니다");
        }
        return (T) value;
    }

    public boolean has(String typeName, HarborId id) {
        Map<HarborId, Object> map = entries.get(typeName);
        return map != null && map.containsKey(id);
    }

    /**
     * One entry by type name (for callers that do not know the type class: resolving names from
     * external event IDs, etc.).
     */
    public Optional<Object> entry(String typeName, HarborId id) {
        Map<HarborId, Object> map = entries.get(typeName);
        return map == null ? Optional.empty() : Optional.ofNullable(map.get(id));
    }

    public Set<HarborId> ids(String typeName) {
        Map<HarborId, Object> map = entries.get(typeName);
        return map == null ? Set.of() : map.keySet();
    }

    /** Type names contained in this snapshot. */
    public Set<String> typeNames() {
        Set<String> names = new TreeSet<>(entries.keySet());
        names.addAll(singles.keySet());
        return names;
    }

    Map<String, Map<HarborId, Object>> rawEntries() {
        return sourceEntries;
    }

    Map<String, Object> rawSingles() {
        return singles;
    }

    Map<String, List<ParseContext.Reference>> rawReferences() {
        return references;
    }

    /** Entry count per type (for status display). */
    public Map<String, Integer> counts() {
        Map<String, Integer> counts = new TreeMap<>();
        entries.forEach((k, v) -> counts.put(k, v.size()));
        singles.keySet().forEach(k -> counts.put(k, 1));
        return counts;
    }
}
