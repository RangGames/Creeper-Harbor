package wiki.creeper.harbor.social;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Function;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.core.api.DialogMenu;

/** Resolve typed names and codes to stable player identities before asking for a decision. */
public record SocialPrompt(Social social, Player player) {
    private static final String PERMISSION = "harbor.social";

    public boolean available() {
        return player.isOnline()
                && player.hasPermission(PERMISSION)
                && !social.api().players().frozen(player.getUniqueId());
    }

    public DialogMenu menu() {
        return new DialogMenu(social.api(), player, PERMISSION);
    }

    /** Late database reads cannot replace a newer dialog or an inventory the player opened. */
    public <T> void read(CompletableFuture<T> work, Consumer<T> render) {
        var current = social.api().dialogs().reserve(player);
        social.then(
                player,
                work,
                value -> {
                    if (current.getAsBoolean() && available()) render.accept(value);
                });
    }

    /** Commit an explicit action even if the player navigates away, but do not steal focus. */
    public Runnable after(Runnable render) {
        var current = social.api().dialogs().reserve(player);
        return () -> {
            if (current.getAsBoolean() && available()) render.run();
        };
    }

    public void confirm(
            Component title,
            List<Component> body,
            Component yes,
            Runnable accepted,
            Runnable cancelled) {
        menu().add(yes, accepted)
                .add(social.api().messages().get("social.cancel"), cancelled)
                .show(title, body, 2);
    }

    public void name(Component title, Component body, Consumer<PlayerRef> selected, Runnable back) {
        input(title, body, false, this::lookup, selected, back, null);
    }

    public void code(
            Component title,
            Component body,
            Function<String, CompletableFuture<Optional<PlayerRef>>> lookup,
            Consumer<PlayerRef> selected,
            Runnable back) {
        input(title, body, true, lookup, selected, back, null);
    }

    private CompletableFuture<Optional<PlayerRef>> lookup(String name) {
        var local = Bukkit.getPlayerExact(name);
        if (local == null) return social.api().players().find(name);
        return CompletableFuture.completedFuture(
                Optional.of(new PlayerRef(local.getUniqueId(), local.getName())));
    }

    static boolean valid(String value, boolean code) {
        return code ? value.matches("[A-Za-z0-9]{6}") : value.matches("[A-Za-z0-9_]{1,16}");
    }

    private void input(
            Component title,
            Component hint,
            boolean code,
            Function<String, CompletableFuture<Optional<PlayerRef>>> lookup,
            Consumer<PlayerRef> selected,
            Runnable back,
            @Nullable Component error) {
        if (!available()) return;
        var msg = social.api().messages();
        List<Component> body = new ArrayList<>();
        body.add(hint);
        if (error != null) body.add(error);
        social.api()
                .dialogs()
                .afterRegistration()
                .input(
                        player,
                        title,
                        body,
                        msg.get(code ? "social.friend.code_label" : "group.nickname"),
                        "",
                        code ? 6 : 16,
                        false,
                        msg.get("social_menu.search"),
                        msg.get("social.cancel"),
                        value -> {
                            if (!available()) return;
                            if (!valid(value, code)) {
                                input(
                                        title,
                                        hint,
                                        code,
                                        lookup,
                                        selected,
                                        back,
                                        msg.get(
                                                code
                                                        ? "social_menu.code_format"
                                                        : "social_menu.name_format"));
                                return;
                            }
                            read(
                                    lookup.apply(value),
                                    result -> {
                                        if (result.isEmpty()) {
                                            input(
                                                    title,
                                                    hint,
                                                    code,
                                                    lookup,
                                                    selected,
                                                    back,
                                                    code
                                                            ? msg.get(
                                                                    "social.friend.code_unknown",
                                                                    Social.text("code", value))
                                                            : msg.get(
                                                                    "social.unknown_player",
                                                                    Social.name(value)));
                                        } else if (result.get()
                                                .uuid()
                                                .equals(player.getUniqueId())) {
                                            input(
                                                    title,
                                                    hint,
                                                    code,
                                                    lookup,
                                                    selected,
                                                    back,
                                                    msg.get("social_menu.other"));
                                        } else selected.accept(result.get());
                                    });
                        },
                        () -> {
                            if (available()) back.run();
                        });
    }
}
