package wiki.creeper.harbor.quest.service;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.content.type.GuideTopic;
import wiki.creeper.harbor.common.content.type.Messages;
import wiki.creeper.harbor.core.api.DialogMenu;
import wiki.creeper.harbor.core.api.RegionCoordinates;

/** One explicit /여정 visit. Notifications never open or modify a page. */
final class JourneyPage {
    private final Journey journey;
    final Player player;
    final Route route;
    private final List<Component> body = new ArrayList<>();
    private final List<Button> buttons = new ArrayList<>();

    private record Button(Component label, Component tip, Runnable action) {}

    /** Return to the same list page. Paging itself does not push another screen onto the trail. */
    record Route(String path, List<String> trail) {
        Route(String path) {
            this(path, List.of());
        }

        Route child(String destination) {
            if (destination.isEmpty() || path.isEmpty()) return new Route(destination);
            if (destination.equals(path)) return this;
            if (path.startsWith("도감 ") && destination.startsWith("도감 "))
                return replace(destination);
            int previous = trail.indexOf(destination);
            if (previous >= 0)
                return new Route(destination, List.copyOf(trail.subList(0, previous)));
            List<String> next = new ArrayList<>(trail);
            next.add(path);
            return new Route(destination, List.copyOf(next));
        }

        Route replace(String destination) {
            return new Route(destination, trail);
        }

        Route back() {
            return trail.isEmpty() ? new Route("") : child(trail.getLast());
        }
    }

    JourneyPage(Journey journey, Player player, Route route) {
        this.journey = journey;
        this.player = player;
        this.route = route;
    }

    Component ui(String key) {
        return journey.engine.api.messages().get("journey_ui." + key);
    }

    private Component visible(Component text) {
        return RegionCoordinates.filter(journey.engine.api, player, text);
    }

    void line(Component text) {
        body.add(visible(text));
    }

    void text(String key, Object... values) {
        String template =
                journey.engine.snapshot().single(Messages.TYPE).get("journey." + key).orElse("");
        if (!template.contains("<click:")) {
            line(journey.line(key, values));
            return;
        }
        var parsed = JourneyLinks.read(template, Journey.values(values));
        if (!parsed.body().equals(Component.empty())) line(parsed.body());
        for (var link : parsed.links()) {
            String command = link.command();
            Component label = link.label();
            Component tip = Component.text("/" + command);
            if (command.equals("여정 알림")) {
                boolean quiet = journey.quiet(player);
                tip = label.appendNewline().append(tip);
                label = ui(quiet ? "enable" : "disable");
            }
            button(label, tip, () -> dispatch(command));
        }
    }

    void button(Component label, Component tip, Runnable action) {
        buttons.add(new Button(visible(label), visible(tip), action));
    }

    void link(Component label, Component tip, String path) {
        button(label, tip, () -> journey.open(player, route.child(path)));
    }

    private void dispatch(String command) {
        if (!journey.canOpen(player)) return;
        if (command.equals("여정") || command.startsWith("여정 ")) {
            journey.open(player, route.child(command.substring("여정".length()).strip()));
        } else if (command.equals("출항")) {
            journey.engine.api.proxy().requestDepart(player.getUniqueId());
        } else if (command.equals("로비")) {
            var _ = journey.engine.api.proxy().requestLobby(player.getUniqueId(), "journey");
        } else {
            player.performCommand(command);
        }
    }

    void pages(String prefix, int page, int pages) {
        if (pages > 1 && !prefix.startsWith("도감 ")) line(journey.line("page", page, pages));
        if (page > 1) turn("prev", prefix, page - 1);
        if (page < pages) turn("next", prefix, page + 1);
    }

    private void turn(String key, String prefix, int target) {
        button(
                journey.line(key),
                Component.text(prefix + " " + target),
                () -> journey.open(player, route.replace(prefix + " " + target)));
    }

    /** Reserve before the query; completing a slow read must not interrupt another screen. */
    <T> void load(CompletableFuture<T> result, Consumer<T> fill) {
        var engine = journey.engine;
        var reserved = engine.api.dialogs().reserve(player);
        var _ =
                result.whenCompleteAsync(
                        (value, failure) -> {
                            if (failure != null) engine.log.warn("여정 정보 조회 실패", failure);
                            if (!reserved.getAsBoolean() || !journey.canOpen(player)) return;
                            if (failure == null) fill.accept(value);
                            else line(ui("unavailable"));
                            show();
                        },
                        engine.tasks.main());
    }

    void show() {
        Component title =
                journey.engine
                        .api
                        .messages()
                        .get(
                                "journey_ui.topic",
                                Placeholder.unparsed("name", route.path().split(" ", 2)[0]));
        show(title, 2);
    }

    void show(Component title, int columns) {
        if (!journey.canOpen(player)) return;
        if (!route.trail().isEmpty()) {
            button(
                    ui("return"),
                    Component.text("/여정 " + route.trail().getLast()),
                    () -> journey.open(player, route.back()));
        }
        if (!route.path().isEmpty()) {
            button(
                    journey.line("back"),
                    journey.line("title"),
                    () -> journey.open(player, new Route("")));
        }
        var menu =
                new DialogMenu(journey.engine.api, player, Journey.PERMISSION)
                        .guide(GuideTopic.JOURNEY);
        for (Button button : buttons) {
            var label = JourneyLinks.fit(button.label(), columns);
            var tooltip =
                    label.equals(button.label())
                            ? button.tip()
                            : button.label().appendNewline().append(button.tip());
            menu.add(label, tooltip, button.action());
        }
        menu.show(title, body, columns);
    }
}
