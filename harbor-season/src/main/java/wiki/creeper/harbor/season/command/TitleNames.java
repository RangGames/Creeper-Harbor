package wiki.creeper.harbor.season.command;

import java.util.Collection;
import java.util.Optional;
import java.util.function.Predicate;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import wiki.creeper.harbor.season.api.TitleId;
import wiki.creeper.harbor.season.content.TitleDef;

final class TitleNames {
    private TitleNames() {}

    static String plain(TitleDef def) {
        return PlainTextComponentSerializer.plainText()
                .serialize(MiniMessage.miniMessage().deserialize(def.name()))
                .strip();
    }

    static Optional<TitleId> resolve(
            String input, Collection<TitleDef> defs, Predicate<TitleId> owned) {
        String name = input.strip();
        if (name.isEmpty()) return Optional.empty();
        // Never choose an arbitrary title when two owned definitions share a label.
        TitleId match = null;
        for (var def : defs) {
            if (owned.test(def.id()) && plain(def).equalsIgnoreCase(name)) {
                if (match != null) return Optional.empty();
                match = def.id();
            }
        }
        // Retain existing command bindings without suggesting internal keys.
        return match != null ? Optional.of(match) : TitleId.tryOf(name).filter(owned);
    }
}
