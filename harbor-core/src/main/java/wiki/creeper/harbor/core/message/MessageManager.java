package wiki.creeper.harbor.core.message;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Supplier;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.Tag;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.minimessage.tag.standard.StandardTags;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.content.type.Messages;
import wiki.creeper.harbor.core.api.ActivityFeed;
import wiki.creeper.harbor.core.api.ClickHints;
import wiki.creeper.harbor.core.api.CommandClicks;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.api.QualityStars;
import wiki.creeper.harbor.core.api.RegionCoordinates;

/** messages_ko.yml + MiniMessage. Thread-safe since it only reads the snapshot. */
public final class MessageManager implements MessageService {

    // Resolve only trusted template tags. Inserted components and player text stay untouched.
    static TagResolver commandTags(Function<String, ClickEvent<?>> button) {
        // MiniMessage resolves tags during both preprocessing and rendering.
        var clicks = new java.util.HashMap<String, ClickEvent<?>>();
        return TagResolver.resolver(
                "click",
                (args, ctx) -> {
                    var type = args.peek();
                    if (type == null || !type.value().equalsIgnoreCase("run_command")) {
                        return StandardTags.clickEvent().resolve("click", args, ctx);
                    }
                    args.pop();
                    String command = args.popOr("Missing button command").value();
                    return Tag.styling(clicks.computeIfAbsent(command, button));
                });
    }

    private final Supplier<Messages> messages;
    private final Supplier<TagResolver> globalTags;
    private final Logger log;
    private final Set<String> warnedMissing = ConcurrentHashMap.newKeySet();

    /**
     * @param globalTags tags usable in every message (glyphs etc.)
     */
    public MessageManager(
            Supplier<Messages> messages, Supplier<TagResolver> globalTags, Logger log) {
        this.messages = messages;
        this.globalTags = globalTags;
        this.log = log;
    }

    @Override
    public Component get(String key, TagResolver... resolvers) {
        return messages.get()
                .get(key)
                .map(raw -> render(raw, resolvers))
                .orElseGet(
                        () -> {
                            if (warnedMissing.add(key)) {
                                log.warn("messages_ko.yml에 키가 없습니다: {}", key);
                            }
                            return Component.text(
                                    messages.get().get("display_fallback.message").orElse("…"));
                        });
    }

    private static final String RECEIPT = "<receipt_gray>";
    private static final TextColor LIGHT_GRAY = TextColor.color(0xD3D3D3);

    private Component render(String raw, TagResolver[] resolvers) {
        boolean receipt = raw.startsWith(RECEIPT);
        Component result =
                MiniMessage.miniMessage()
                        .deserialize(
                                ClickHints.template(
                                        QualityStars.template(
                                                receipt ? raw.substring(RECEIPT.length()) : raw)),
                                TagResolver.resolver(
                                        TagResolver.resolver(resolvers),
                                        globalTags.get(),
                                        raw.contains("<click:run_command:")
                                                ? commandTags(CommandClicks::run)
                                                : TagResolver.empty()));
        return receipt ? receiptColor(result) : result;
    }

    // Names may contain nested rarity colors. Preserve their fonts, events and translations.
    private static Component receiptColor(Component part) {
        if (ClickHints.FONT.equals(part.font())) return part;
        Component result = part.color(LIGHT_GRAY);
        if (part.children().isEmpty()) return result;
        return result.children(part.children().stream().map(MessageManager::receiptColor).toList());
    }

    @Override
    public void send(Audience audience, String key, TagResolver... resolvers) {
        Component message = get(key, resolvers);
        if (audience instanceof org.bukkit.entity.Player player
                && switch (key) {
                    case "world.ship.starter",
                            "world.yard.guide",
                            "dungeon.enter.too_far",
                            "dungeon.guide.directions",
                            "gather.guide",
                            "gather.visit",
                            "cast.aircrew.tip" ->
                            true;
                    default -> false;
                })
            message =
                    RegionCoordinates.filter(
                            wiki.creeper.harbor.core.api.Harbor.api(), player, message);
        if (!ActivityFeed.notice(audience, key, message)) audience.sendMessage(message);
    }

    @Override
    public boolean has(String key) {
        return messages.get().get(key).isPresent();
    }

    /** Allows warning again after a reload. */
    public void clearWarnings() {
        warnedMissing.clear();
    }
}
