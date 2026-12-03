package wiki.creeper.harbor.npc.editor;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.util.Result;
import wiki.creeper.harbor.common.util.ValidationErrors;
import wiki.creeper.harbor.common.yaml.EntryYaml;
import wiki.creeper.harbor.core.api.ContentService;
import wiki.creeper.harbor.core.task.Tasks;
import wiki.creeper.harbor.npc.content.NpcDef;

/**
 * File writes for in-game NPC placement (plugins/Harbor/content/npcs.yml · npcs/*.yml, proposed).
 * Same flow as the quest editor's EditorStore: saves run one at a time on a virtual thread; each
 * save finds the file holding the entry, replaces only that entry block, reloads only the npc type,
 * and restores the original text if the reload is refused (the snapshot stays as is). Results come
 * back on the main thread.
 *
 * <p>New NPCs go to {@value #PLACED_FILE}, which is not default content, so DefaultContent never
 * touches it. Editing an NPC that lives in the default npcs.yml makes that file "edited on the
 * server" (kept, not overwritten by new defaults). Copying changes to the repository's content/ is
 * done by a person.
 */
public final class NpcStore {

    /** File for NPCs created in game (relative to the content folder). */
    public static final String PLACED_FILE = "npcs/placed.yml";

    /** Key order to write (the remaining keys follow in their original order). */
    static final List<String> ORDER =
            List.of(
                    "id",
                    "name",
                    "title",
                    "role",
                    "server",
                    "location",
                    "skin",
                    "pose",
                    "dialog",
                    "dialog_style",
                    "shop",
                    "look_radius",
                    "interact_radius",
                    "spawn_flag",
                    "hide_flag",
                    "greet",
                    "name_variants",
                    "gifts",
                    "gift_lines",
                    "affinity_levels",
                    "schedule");

    public enum Status {
        OK,
        /** No entry with that ID (edit · remove). */
        NOT_FOUND,
        /** The ID already exists (create · copy). */
        EXISTS,
        /** The change refused itself (message key in detail). */
        REFUSED,
        /** The reload found errors; the file was restored (errors in detail). */
        INVALID
    }

    /**
     * @param file file the entry is in (relative to the content folder)
     * @param detail message key for REFUSED, error text for INVALID
     */
    public record Outcome(Status status, String file, String detail) {
        public boolean ok() {
            return status == Status.OK;
        }
    }

    /** Thrown by a change to refuse it; the message is a message key. */
    public static final class Refused extends RuntimeException {
        private static final long serialVersionUID = 1L;

        public Refused(String messageKey) {
            super(messageKey, null, false, false);
        }
    }

    private final ContentService content;
    private final Tasks tasks;
    private CompletableFuture<?> chain = CompletableFuture.completedFuture(null);

    public NpcStore(ContentService content, Tasks tasks) {
        this.content = content;
        this.tasks = tasks;
    }

    /**
     * Changes an existing entry. The change gets a mutable copy of the entry and runs on a virtual
     * thread (no server API).
     */
    public CompletableFuture<Outcome> edit(String id, UnaryOperator<Map<String, Object>> change) {
        return write(id, null, change);
    }

    /** Adds a new entry to {@value #PLACED_FILE}. */
    public CompletableFuture<Outcome> create(String id, Map<String, Object> entry) {
        Map<String, Object> copy = new LinkedHashMap<>(entry);
        return write(id, PLACED_FILE, ignored -> copy);
    }

    /**
     * Copies an entry under a new ID into {@value #PLACED_FILE}.
     *
     * @param change applied to the copy (new ID · location)
     */
    public CompletableFuture<Outcome> copy(
            String from, String to, UnaryOperator<Map<String, Object>> change) {
        return enqueue(
                () -> {
                    List<Path> files = files();
                    if (locate(files, to).isPresent()) {
                        return new Outcome(Status.EXISTS, "", "");
                    }
                    Optional<Path> source = locate(files, from);
                    if (source.isEmpty()) {
                        return new Outcome(Status.NOT_FOUND, "", "");
                    }
                    Map<String, Object> entry =
                            EntryYaml.read(read(source.get()), from).orElseThrow();
                    Map<String, Object> changed = change.apply(new LinkedHashMap<>(entry));
                    return apply(resolve(PLACED_FILE), to, changed);
                });
    }

    /** Removes an entry. */
    public CompletableFuture<Outcome> remove(String id) {
        return enqueue(
                () -> {
                    Optional<Path> file = locate(files(), id);
                    if (file.isEmpty()) {
                        return new Outcome(Status.NOT_FOUND, "", "");
                    }
                    String old = read(file.get());
                    return change(file.get(), old, EntryYaml.remove(old, id));
                });
    }

    /** Text the entry would be saved as (chat preview). */
    public static String preview(Map<String, Object> entry) {
        return EntryYaml.emit(entry, ORDER);
    }

    // ------------------------------------------------------------------ internals

    /**
     * @param newFile file for a new entry; null = the entry must exist
     */
    private CompletableFuture<Outcome> write(
            String id, @Nullable String newFile, UnaryOperator<Map<String, Object>> change) {
        return enqueue(
                () -> {
                    Optional<Path> found = locate(files(), id);
                    if (newFile != null) {
                        if (found.isPresent()) {
                            return new Outcome(Status.EXISTS, rel(found.get()), "");
                        }
                        return apply(resolve(newFile), id, change.apply(new LinkedHashMap<>()));
                    }
                    if (found.isEmpty()) {
                        return new Outcome(Status.NOT_FOUND, "", "");
                    }
                    Map<String, Object> entry = EntryYaml.read(read(found.get()), id).orElseThrow();
                    return apply(found.get(), id, change.apply(new LinkedHashMap<>(entry)));
                });
    }

    private Outcome apply(Path file, String id, Map<String, Object> entry) {
        String old = Files.exists(file) ? read(file) : null;
        String text = EntryYaml.replace(old == null ? "" : old, id, preview(entry));
        return change(file, old, text);
    }

    /**
     * Writes, reloads the npc type, and restores on errors. Runs on the store's virtual thread, so
     * it waits for the reload.
     *
     * @param old original text (null = the file did not exist)
     */
    private Outcome change(Path file, @Nullable String old, String text) {
        writeText(file, text);
        try {
            Result<ContentSnapshot, ValidationErrors> result =
                    content.reload(Set.of(NpcDef.TYPE.name()), true).join();
            if (result instanceof Result.Err<ContentSnapshot, ValidationErrors> err) {
                restore(file, old);
                return new Outcome(Status.INVALID, rel(file), err.error().format());
            }
        } catch (RuntimeException e) {
            // never leave broken text on disk, even if the reload threw
            restore(file, old);
            throw e;
        }
        return new Outcome(Status.OK, rel(file), "");
    }

    private synchronized CompletableFuture<Outcome> enqueue(
            java.util.function.Supplier<Outcome> job) {
        CompletableFuture<Outcome> next =
                chain.handle((r, e) -> null)
                        .thenCompose(ignored -> tasks.supplyAsync(job))
                        .exceptionally(
                                e -> {
                                    Throwable cause = rootCause(e);
                                    if (cause instanceof Refused refused) {
                                        return new Outcome(
                                                Status.REFUSED,
                                                "",
                                                String.valueOf(refused.getMessage()));
                                    }
                                    return new Outcome(
                                            Status.INVALID, "", String.valueOf(cause.getMessage()));
                                })
                        .thenApplyAsync(r -> r, tasks.main());
        chain = next;
        return next;
    }

    private Path root() {
        return content.root().normalize();
    }

    private Path resolve(String file) {
        Path path = root().resolve(file).normalize();
        if (!path.startsWith(root())) {
            throw new IllegalArgumentException("content 폴더 밖 파일: " + file);
        }
        return path;
    }

    private String rel(Path file) {
        return root().relativize(file).toString().replace('\\', '/');
    }

    /** npcs.yml then npcs/*.yml (the content type's file patterns). */
    private List<Path> files() {
        List<Path> out = new ArrayList<>();
        Path main = root().resolve("npcs.yml");
        if (Files.isRegularFile(main)) {
            out.add(main);
        }
        Path dir = root().resolve("npcs");
        if (Files.isDirectory(dir)) {
            try (Stream<Path> s = Files.list(dir)) {
                s.filter(p -> p.getFileName().toString().endsWith(".yml"))
                        .sorted()
                        .forEach(out::add);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return out;
    }

    private static Optional<Path> locate(List<Path> files, String id) {
        for (Path file : files) {
            if (EntryYaml.contains(read(file), id)) {
                return Optional.of(file);
            }
        }
        return Optional.empty();
    }

    /**
     * Rolls back a failed save. A file that did not exist before is deleted (an empty file would be
     * an "empty file" error that blocks every later npc reload).
     */
    private static void restore(Path path, @Nullable String old) {
        if (old != null) {
            writeText(path, old);
            return;
        }
        try {
            Files.deleteIfExists(path);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Throwable rootCause(Throwable e) {
        Throwable t = e;
        for (int i = 0; i < 8; i++) {
            Throwable cause = t.getCause();
            if (cause == null) {
                break;
            }
            t = cause;
        }
        return t;
    }

    private static String read(Path path) {
        try {
            return Files.readString(path, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void writeText(Path path, String text) {
        try {
            Files.createDirectories(path.getParent());
            Path tmp = path.resolveSibling(path.getFileName() + ".editing");
            Files.writeString(tmp, text, StandardCharsets.UTF_8);
            Files.move(
                    tmp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
