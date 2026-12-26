package wiki.creeper.harbor.collection.service;

import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;

/** The greedy species argument owns its output option. A literal child would be unreachable. */
record RecordQuery<T>(T fish, boolean chat) {
    static final String CHAT = "채팅";

    static <T> Optional<RecordQuery<T>> parse(String input, Function<String, Optional<T>> resolve) {
        String line = input.strip();
        var exact = resolve.apply(line);
        if (exact.isPresent()) return Optional.of(new RecordQuery<>(exact.get(), false));
        int start = line.lastIndexOf(' ') + 1;
        if (start == 0 || !CHAT.equals(line.substring(start))) return Optional.empty();
        return resolve.apply(line.substring(0, start).stripTrailing())
                .map(fish -> new RecordQuery<>(fish, true));
    }

    /** Suggest only the last token so accepting the completion leaves the species intact. */
    static int optionStart(String input, Predicate<String> known) {
        int start = input.lastIndexOf(' ') + 1;
        if (start == 0 || !CHAT.startsWith(input.substring(start))) return -1;
        if (!input.endsWith(" ") && known.test(input)) return -1;
        return known.test(input.substring(0, start).strip()) ? start : -1;
    }
}
