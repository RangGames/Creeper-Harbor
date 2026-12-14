package wiki.creeper.harbor.social;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.gui.MenuIcons;

/** Menu icons and small text formats of Harbor-Social. */
public final class Icons {

    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("yyyy.MM.dd").withZone(ZoneId.of("Asia/Seoul"));
    private static final DateTimeFormatter CLOCK =
            DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.of("Asia/Seoul"));

    private Icons() {}

    public static ItemStack of(Material material, Component name, List<Component> lore) {
        return MenuIcons.of(material, name, lore);
    }

    public static ItemStack head(UUID owner, Component name, List<Component> lore) {
        ItemStack stack = MenuIcons.of(Material.PLAYER_HEAD, name, lore);
        stack.setData(
                DataComponentTypes.PROFILE,
                ResolvableProfile.resolvableProfile().uuid(owner).build());
        return stack;
    }

    /** The same icon showing a count as its stack size (1..64, e.g. unread messages). */
    public static ItemStack counted(ItemStack stack, int count) {
        if (count > 1) {
            stack.setData(DataComponentTypes.MAX_STACK_SIZE, 99);
            stack.setAmount(Math.min(count, 99));
        }
        return stack;
    }

    public static String date(Instant at) {
        return DATE.format(at);
    }

    public static String clock(Instant at) {
        return CLOCK.format(at);
    }

    /** Play time: hours and minutes (messages social.time.*). */
    public static Component hours(MessageService msg, long seconds) {
        long h = seconds / 3600;
        long m = seconds % 3600 / 60;
        return h > 0
                ? msg.get("social.time.hours", Social.text("h", h), Social.text("m", m))
                : msg.get("social.time.minutes", Social.text("m", m));
    }

    /** How long ago (messages social.time.*). */
    public static Component ago(MessageService msg, Instant at) {
        Duration d = Duration.between(at, Instant.now());
        if (d.toMinutes() < 1) {
            return msg.get("social.time.just_now");
        }
        if (d.toHours() < 1) {
            return msg.get("social.time.minutes_ago", Social.text("n", d.toMinutes()));
        }
        if (d.toDays() < 1) {
            return msg.get("social.time.hours_ago", Social.text("n", d.toHours()));
        }
        return msg.get("social.time.days_ago", Social.text("n", d.toDays()));
    }
}
