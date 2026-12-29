package wiki.creeper.harbor.social.play;

import static wiki.creeper.harbor.social.Social.text;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.config.ServerRole;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.core.api.HarborItem;
import wiki.creeper.harbor.core.api.ModuleContext;
import wiki.creeper.harbor.core.api.event.FurnitureInteractEvent;
import wiki.creeper.harbor.social.Social;

/** Main-thread service. An offer is only a promise, never a second inventory. */
public final class SharedTable implements Listener {
    private final Social social;
    private final Companions hub;
    private final TableMenus menus;
    private final Map<UUID, Offer> tables = new HashMap<>();
    private final Map<UUID, Long> nextInvite = new HashMap<>();

    private record Offer(
            UUID host,
            Location place,
            int slot,
            ItemStack dish,
            ItemDef def,
            int untouched,
            int radius,
            TableSeats seats) {
        boolean matches(Player player) {
            var inv = player.getInventory();
            var held = inv.getItemInMainHand();
            return slot == inv.getHeldItemSlot()
                    && held.getAmount() == untouched + seats.remaining()
                    && held.isSimilar(dish);
        }
    }

    public SharedTable(Social social, Companions hub) {
        this.social = social;
        this.hub = hub;
        menus = new TableMenus(social, hub, this);
    }

    public void register(ModuleContext ctx) {
        ctx.listen(this);
        var _ =
                ctx.tasks()
                        .timer(
                                20,
                                20,
                                () -> {
                                    long now = System.currentTimeMillis();
                                    for (Offer offer : List.copyOf(tables.values())) {
                                        Player host = Bukkit.getPlayer(offer.host());
                                        if (host == null || !valid(host, offer, now)) {
                                            tables.remove(offer.host(), offer);
                                            if (host != null && ready(host)) tell(host, "closed");
                                        }
                                    }
                                    nextInvite.values().removeIf(at -> at <= now);
                                });
    }

    private Component message(String key, TagResolver... args) {
        return social.api().messages().get("shared_table." + key, args);
    }

    private void tell(Player p, String key, TagResolver... args) {
        p.sendMessage(message(key, args));
    }

    private Component action(String key, String args) {
        return message(key).clickEvent(ClickEvent.runCommand("/동행 식탁 " + args));
    }

    private boolean ready(Player p) {
        return p.isOnline()
                && hub.enabled(p)
                && !p.isDead()
                && p.hasPermission("harbor.social")
                && (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE)
                && !social.api().players().frozen(p.getUniqueId())
                && social.api().players().get(p.getUniqueId()).isPresent();
    }

    private boolean valid(Player host, Offer offer, long now) {
        return ready(host)
                && offer.seats.open(now)
                && host.getWorld().equals(offer.place.getWorld())
                && offer.place.distanceSquared(Objects.requireNonNull(host.getLocation())) <= 9
                && offer.matches(host)
                && social.api()
                        .content()
                        .snapshot()
                        .get(ItemDef.TYPE, offer.def.id().id())
                        .filter(offer.def::equals)
                        .isPresent();
    }

    private boolean canJoin(Player host, Player guest, Offer offer, long now) {
        return offer.seats.available(guest.getUniqueId(), now)
                && ready(guest)
                && hub.allowed(host, guest, offer.radius)
                && guest.getWorld().equals(offer.place.getWorld())
                && offer.place.distanceSquared(Objects.requireNonNull(guest.getLocation()))
                        <= offer.radius * offer.radius;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void clicked(FurnitureInteractEvent event) {
        if (!event.pickup()
                && switch (event.furniture().path()) {
                    case "furniture/table", "furniture/barrel_table" -> true;
                    default -> false;
                }
                && ready(event.player())) command(event.player(), new String[0]);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void held(PlayerItemHeldEvent event) {
        if (event.getNewSlot() != event.getPreviousSlot()
                && tables.remove(event.getPlayer().getUniqueId()) != null)
            tell(event.getPlayer(), "closed");
    }

    boolean available(Player p) {
        return hub.access(p)
                && ready(p)
                && social.api().infra().role() == ServerRole.MAIN
                && Bukkit.getPluginManager().isPluginEnabled("Harbor-Fishing");
    }

    /** The UI needs no access to the live inventory, world or mutable seat reservation. */
    record Seat(String name, String dish, int remaining, long seconds, String ticket) {
        private static Seat of(Player owner, Offer offer, long now) {
            return new Seat(
                    owner.getName(),
                    offer.def.name(),
                    offer.seats.remaining(),
                    offer.seats.seconds(now),
                    offer.seats.ticket());
        }
    }

    @Nullable Seat current(Player owner, long now) {
        var offer = tables.get(owner.getUniqueId());
        return offer != null && valid(owner, offer, now) ? Seat.of(owner, offer, now) : null;
    }

    List<Seat> visible(Player p, long now) {
        var nearby = new ArrayList<Seat>();
        for (Offer offer : tables.values()) {
            Player host = Bukkit.getPlayer(offer.host());
            if (host != null && valid(host, offer, now) && canJoin(host, p, offer, now))
                nearby.add(Seat.of(host, offer, now));
        }
        nearby.sort(Comparator.comparing(Seat::name, String.CASE_INSENSITIVE_ORDER));
        return nearby;
    }

    public void command(Player p, String[] args) {
        if (!available(p)) {
            menus.notice(p, message("busy"));
            return;
        }
        long now = System.currentTimeMillis();
        if (args.length == 0 || (args.length == 1 && args[0].equals("목록"))) {
            menus.open(p, 0);
        } else if (args[0].equals("초대") && args.length == 2) {
            menus.offerTo(p, args[1]);
        } else if (args[0].equals("열기") && args.length <= 2) {
            open(p, args.length == 2 ? args[1] : null, now);
        } else if (args[0].equals("닫기") && args.length <= 2) {
            var offer = tables.get(p.getUniqueId());
            if (offer == null) menus.notice(p, message("inactive"));
            else if (args.length == 2 && !offer.seats.matches(args[1]))
                menus.notice(p, message("missing"));
            else {
                tables.remove(p.getUniqueId(), offer);
                menus.notice(p, message("closed"));
            }
        } else if ((args[0].equals("먹기") && (args.length == 2 || args.length == 3))
                || (args[0].equals("확인") && args.length == 3)) {
            Player host = Bukkit.getPlayerExact(args[1]);
            Offer offer = host == null ? null : tables.get(host.getUniqueId());
            if (host == null
                    || offer == null
                    || !valid(host, offer, now)
                    || !canJoin(host, p, offer, now)
                    || (args.length == 3 && !offer.seats.matches(args[2]))) {
                menus.notice(p, message("missing"));
                return;
            }
            if (args.length == 2 || args[0].equals("확인"))
                menus.confirmMeal(p, Seat.of(host, offer, now), 0);
            else serve(host, p, offer, now);
        } else tell(p, "usage");
    }

    private @Nullable ItemDef food(Player host) {
        var held = host.getInventory().getItemInMainHand();
        if (held.isEmpty()
                || !(social.api().items().read(held).orElse(null) instanceof HarborItem.Plain item))
            return null;
        return social.api()
                .content()
                .snapshot()
                .get(ItemDef.TYPE, item.id().id())
                .filter(def -> def.type() == ItemDef.Type.FOOD && def.components().food() != null)
                .orElse(null);
    }

    record Dish(int slot, ItemStack stack, ItemDef def, int portions, int radius, int seconds) {}

    @Nullable Dish preview(Player host) {
        var def = food(host);
        if (def == null || host.hasActiveItem()) return null;
        var cfg = social.api().content().snapshot().single(Balance.TYPE);
        int radius = Math.clamp(cfg.integer("shared_table.radius", 6), 1, 16);
        int seconds = Math.clamp(cfg.integer("shared_table.duration_seconds", 90), 10, 300);
        var inv = host.getInventory();
        var stack = inv.getItemInMainHand().clone();
        int portions =
                Math.min(
                        stack.getAmount(),
                        Math.clamp(cfg.integer("shared_table.guests", 5), 1, 16));
        return new Dish(inv.getHeldItemSlot(), stack, def, portions, radius, seconds);
    }

    boolean mayInvite(Player host, Player other, int radius) {
        return ready(other) && hub.allowed(host, other, radius);
    }

    private void open(Player host, @Nullable String target, long now) {
        UUID id = host.getUniqueId();
        if (tables.containsKey(id)) {
            menus.notice(host, message("full"));
            return;
        }
        long delay = nextInvite.getOrDefault(id, 0L) - now;
        if (delay > 0) {
            menus.notice(host, message("delay", text("seconds", 1 + (delay - 1) / 1000)));
            return;
        }
        var dish = preview(host);
        if (dish == null) {
            menus.notice(host, message("invalid"));
            return;
        }
        var cfg = social.api().content().snapshot().single(Balance.TYPE);
        int cooldown = Math.clamp(cfg.integer("shared_table.invite_cooldown_seconds", 20), 5, 120);
        int seconds = dish.seconds;
        int radius = dish.radius;
        ItemStack stack = dish.stack;
        ItemDef def = dish.def;
        Player invited = target == null ? null : Bukkit.getPlayerExact(target);
        if (target != null && (invited == null || !mayInvite(host, invited, radius))) {
            menus.notice(host, message("unavailable", text("radius", radius)));
            return;
        }
        var seats =
                new TableSeats(
                        id,
                        invited == null ? null : invited.getUniqueId(),
                        now + seconds * 1000L,
                        dish.portions);
        var offer =
                new Offer(
                        id,
                        Objects.requireNonNull(host.getLocation()),
                        dish.slot,
                        stack.asOne(),
                        def,
                        stack.getAmount() - seats.remaining(),
                        radius,
                        seats);
        tables.put(id, offer);
        nextInvite.put(id, now + cooldown * 1000L);
        tell(
                host,
                "opened",
                text("dish", def.name()),
                text("count", seats.remaining()),
                text("seconds", seconds),
                text("radius", radius));
        menus.open(host, 0);
        for (Player guest : Bukkit.getOnlinePlayers()) {
            if (canJoin(host, guest, offer, now)) invite(host, guest, offer);
        }
    }

    private void invite(Player host, Player guest, Offer offer) {
        guest.sendMessage(
                message(
                                "invite",
                                text("name", host.getName()),
                                text("dish", offer.def.name()),
                                text("count", offer.seats.remaining()))
                        .append(
                                action(
                                        "eat",
                                        "확인 " + host.getName() + " " + offer.seats.ticket())));
    }

    private void serve(Player host, Player guest, Offer offer, long now) {
        UUID id = guest.getUniqueId();
        if (host.hasActiveItem() || guest.hasActiveItem() || !offer.seats.begin(id, now)) {
            menus.notice(guest, message("cancelled"));
            return;
        }
        boolean consumed = false;
        boolean reserved = false;
        try {
            // Reserve a single real portion before dispatch. The normal consumption listeners
            // honor cancellation, meal quality, party rules, objectives and buff replacement.
            var inv = host.getInventory();
            var stack = inv.getItemInMainHand().clone();
            inv.setItem(
                    offer.slot,
                    stack.getAmount() == 1 ? null : stack.asQuantity(stack.getAmount() - 1));
            reserved = true;
            var event = new PlayerItemConsumeEvent(guest, offer.dish.clone(), EquipmentSlot.HAND);
            if (!event.callEvent()) {
                menus.notice(guest, message("cancelled"));
                return;
            }
            consumed = true;
            var food = Objects.requireNonNull(offer.def.components().food());
            int hunger = Math.min(20, guest.getFoodLevel() + food.nutrition());
            guest.setFoodLevel(hunger);
            guest.setSaturation(
                    Math.min(hunger, guest.getSaturation() + (float) food.saturation()));
            String remainder = offer.def.components().useRemainder();
            if (remainder != null) {
                Material material = Material.matchMaterial(remainder);
                if (material != null) returnPortion(host, offer, new ItemStack(material));
            }
            social.api().players().saveSoon(host.getUniqueId());
            social.api().players().saveSoon(id);
            tell(host, "served", text("name", guest.getName()), text("dish", offer.def.name()));
            hub.credit(host, guest, "식사", offer.def.name());
            menus.notice(
                    guest,
                    message("eaten", text("name", host.getName()), text("dish", offer.def.name())));
        } finally {
            offer.seats.finish(id, consumed);
            if (reserved && !consumed) returnPortion(host, offer, offer.dish.clone());
            if (offer.seats.remaining() == 0) tables.remove(offer.host, offer);
        }
    }

    private void returnPortion(Player host, Offer offer, ItemStack stack) {
        var inv = host.getInventory();
        ItemStack held = inv.getItem(offer.slot);
        if (held == null || held.isEmpty()) inv.setItem(offer.slot, stack);
        else if (held.isSimilar(stack) && held.getAmount() < held.getMaxStackSize())
            inv.setItem(offer.slot, held.asQuantity(held.getAmount() + 1));
        else
            for (ItemStack overflow : inv.addItem(stack).values())
                host.getWorld()
                        .dropItemNaturally(Objects.requireNonNull(host.getLocation()), overflow);
    }

    public void quit(UUID player) {
        tables.remove(player);
        tables.values().removeIf(offer -> offer.seats.invited(player));
    }

    public void close() {
        tables.clear();
        nextInvite.clear();
    }
}
