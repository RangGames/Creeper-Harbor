package wiki.creeper.harbor.core.message;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.LongSupplier;

/** One answer per screen, including confirm/cancel siblings. Main thread only. */
final class DialogReplies {
    static final Duration LIFETIME = Duration.ofMinutes(5);

    record Ticket(UUID owner, long number, long started) {}

    private record Pending(Ticket ticket, BiConsumer<Integer, String> reply) {}

    private final LongSupplier clock;
    private final Map<UUID, Pending> current = new HashMap<>();
    private long sequence;

    DialogReplies() {
        this(System::nanoTime);
    }

    DialogReplies(LongSupplier clock) {
        this.clock = clock;
    }

    Ticket begin(UUID owner) {
        return begin(owner, (_, _) -> {});
    }

    Ticket begin(UUID owner, BiConsumer<Integer, String> answer) {
        Ticket ticket = new Ticket(owner, ++sequence, clock.getAsLong());
        current.put(owner, new Pending(ticket, answer));
        return ticket;
    }

    private boolean expired(Ticket ticket) {
        return clock.getAsLong() - ticket.started() >= LIFETIME.toNanos();
    }

    boolean active(Ticket ticket) {
        Pending pending = current.get(ticket.owner());
        return pending != null && pending.ticket().equals(ticket) && !expired(ticket);
    }

    boolean answer(Ticket ticket, UUID sender, int option, String input) {
        if (!ticket.owner().equals(sender) || !active(ticket)) return false;
        var pending = current.remove(sender);
        if (pending == null) return false;
        pending.reply().accept(option, input);
        return true;
    }

    void prune() {
        current.values().removeIf(pending -> expired(pending.ticket()));
    }

    void forget(UUID owner) {
        current.remove(owner);
    }
}
