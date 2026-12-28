package wiki.creeper.harbor.fishing.food;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.id.ItemId;
import wiki.creeper.harbor.core.api.ContentNames;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborItem;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.core.api.Modifier;
import wiki.creeper.harbor.core.api.PlayerComponent;
import wiki.creeper.harbor.core.api.StatKey;
import wiki.creeper.harbor.fishing.Locs;
import wiki.creeper.harbor.fishing.content.Effect;
import wiki.creeper.harbor.fishing.content.FishingBalance;
import wiki.creeper.harbor.fishing.content.FoodBuffs;
import wiki.creeper.harbor.fishing.data.FishingData;
import wiki.creeper.harbor.fishing.data.FishingRepository;

/**
 * Food buffs (docs 20 0.1 "food use and modifier registration belong to Fishing"). When a food item
 * (type: food) is fully eaten, the effects from fishing/food.yml are applied as modifiers with the
 * source {@code food:<name>} and an expiry time. Only one applies; eating another food removes the
 * previous buff. Written to fishing_food the moment it is eaten and reapplied for the remaining
 * time after rejoining or moving servers. A feast dish (feast_share) also applies the same buff to
 * nearby party members (party is Core PartyService, implemented by Boss). Main thread only.
 */
public final class FoodManager implements Listener {

    private final HarborApi api;
    private final PlayerComponent<FishingData> component;
    private final Logger log;
    private final java.util.Map<UUID, net.kyori.adventure.bossbar.BossBar> bars =
            new java.util.HashMap<>();
    private final FoodWrites writes = new FoodWrites();

    public FoodManager(HarborApi api, PlayerComponent<FishingData> component, Logger log) {
        this.api = api;
        this.component = component;
        this.log = log;
    }

    private FoodBuffs buffs() {
        return api.content().snapshot().single(FoodBuffs.TYPE);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onConsume(PlayerItemConsumeEvent event) {
        Optional<ItemId> item =
                api.items()
                        .read(event.getItem())
                        .filter(i -> i instanceof HarborItem.Plain)
                        .map(i -> ((HarborItem.Plain) i).id());
        if (item.isEmpty()) {
            return;
        }
        boolean food =
                api.content()
                        .snapshot()
                        .get(ItemDef.TYPE, item.get().id())
                        .map(d -> d.type() == ItemDef.Type.FOOD)
                        .orElse(false);
        if (!food) {
            return;
        }
        // Include dishes without a stat effect. A shared buff is never a meal.
        wiki.creeper.harbor.core.api.InstanceProgress.OBJECTIVES.append(
                api, event.getPlayer(), item.get().id());
        Optional<FoodBuffs.Buff> buff = buffs().of(item.get());
        if (buff.isEmpty()) {
            return;
        }
        Player player = event.getPlayer();
        int stars =
                event.getItem()
                        .getPersistentDataContainer()
                        .getOrDefault(
                                java.util.Objects.requireNonNull(
                                        org.bukkit.NamespacedKey.fromString("harbor:meal_stars")),
                                org.bukkit.persistence.PersistentDataType.INTEGER,
                                3);
        FoodBuffs.Buff meal = FoodRule.quality(buff.get(), stars);
        apply(player, meal, stat(player.getUniqueId(), "food_buff_duration"), false);
        if (buff.get().shareable() && stat(player.getUniqueId(), "feast_share") > 0) {
            share(player, meal);
        }
    }

    /**
     * Feast dish: the same buff for nearby party members in the same world (duration based on the
     * eater).
     */
    private void share(Player eater, FoodBuffs.Buff buff) {
        double radius =
                new FishingBalance(api.content().snapshot().single(Balance.TYPE)).feastRadius();
        double bonus = stat(eater.getUniqueId(), "food_buff_duration");
        // Feast rank 2: shared buff duration +50% ("10. Skill tree" produce 3, proposed as an add)
        if (stat(eater.getUniqueId(), "feast_share") >= 2) {
            bonus +=
                    new FishingBalance(api.content().snapshot().single(Balance.TYPE))
                            .feastShareBonus();
        }
        Location at = Locs.of(eater);
        List<UUID> members =
                api.parties().map(p -> p.membersOf(eater.getUniqueId())).orElse(List.of());
        for (UUID member : members) {
            if (member.equals(eater.getUniqueId())) {
                continue;
            }
            Player other = Bukkit.getPlayer(member);
            if (other == null
                    || api.players().frozen(member)
                    || active(other) != null
                    || !other.getWorld().equals(eater.getWorld())
                    || Locs.of(other).distanceSquared(at) > radius * radius) {
                continue;
            }
            apply(other, buff, bonus, true);
        }
    }

    /** Applies the buff (removes the previous one). */
    public void apply(Player player, FoodBuffs.Buff buff, double durationBonus, boolean shared) {
        UUID uuid = player.getUniqueId();
        HarborPlayer hp = api.players().get(player);
        FishingData data = hp.get(component);
        Instant now = Instant.now();
        FoodRule.Replacement r = FoodRule.replace(data.food(), buff, now, durationBonus);
        String remove = r.removeSource();
        if (remove != null) {
            api.modifiers().removeSource(uuid, remove);
        }
        register(uuid, buff, r.next());
        hp.set(component, data.withFood(r.next()));
        // The buff goes straight to the DB, so also save the inventory without the eaten food soon
        // (if the server dies, the food comes back and the buff remains)
        api.players().saveSoon(uuid);
        persist(uuid, r.next());
        long minutes = Math.max(1, Duration.between(now, r.next().expiresAt()).toMinutes());
        String name = itemName(buff.item());
        api.messages()
                .send(
                        player,
                        shared
                                ? "fishing.food.shared"
                                : remove != null ? "fishing.food.replaced" : "fishing.food.applied",
                        Placeholder.unparsed("name", name),
                        Placeholder.unparsed("minutes", String.valueOf(minutes)));
    }

    private void register(UUID uuid, FoodBuffs.Buff buff, ActiveFood active) {
        String source = active.source();
        for (Effect effect : buff.effects()) {
            api.modifiers()
                    .add(
                            uuid,
                            new Modifier(
                                    effect.stat(),
                                    effect.op(),
                                    effect.value(),
                                    source,
                                    active.expiresAt()));
        }
    }

    /** Join (including server moves): reapplies the buff if time remains. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        Optional<HarborPlayer> hp = api.players().get(player.getUniqueId());
        if (hp.isEmpty()) {
            return;
        }
        FishingData data = hp.get().get(component);
        ActiveFood food = data.food();
        if (food == null) {
            return;
        }
        if (!food.isActive(Instant.now())) {
            hp.get().set(component, data.withFood(null));
            return;
        }
        buffs().of(food.item()).ifPresent(buff -> register(player.getUniqueId(), buff, food));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        removeTimer(event.getPlayer());
        Optional<HarborPlayer> hp = api.players().get(event.getPlayer().getUniqueId());
        hp.map(h -> h.get(component).food())
                .ifPresent(
                        food ->
                                api.modifiers()
                                        .removeSource(
                                                event.getPlayer().getUniqueId(), food.source()));
    }

    /**
     * Applies the buff of a food item as if the player ate it (API, not shared with the party).
     * False if the item has no buff in fishing/food.yml.
     */
    public boolean apply(Player player, ItemId item) {
        Optional<FoodBuffs.Buff> buff = buffs().of(item);
        if (buff.isEmpty()) {
            return false;
        }
        apply(player, buff.get(), stat(player.getUniqueId(), "food_buff_duration"), false);
        return true;
    }

    /** Removes the active buff: modifiers, player data and the fishing_food row (API). */
    public boolean clear(Player player) {
        UUID uuid = player.getUniqueId();
        HarborPlayer hp = api.players().get(player);
        FishingData data = hp.get(component);
        ActiveFood food = data.food();
        if (food == null) {
            return false;
        }
        api.modifiers().removeSource(uuid, food.source());
        hp.set(component, data.withFood(null));
        persist(uuid, null);
        return food.isActive(Instant.now());
    }

    /** The currently active food buff (admin command). */
    public @Nullable ActiveFood active(Player player) {
        ActiveFood food = api.players().get(player).get(component).food();
        return food != null && food.isActive(Instant.now()) ? food : null;
    }

    private void persist(UUID uuid, @Nullable ActiveFood food) {
        var database = api.database();
        var saved =
                writes.append(
                        uuid,
                        () -> database.asyncVoid(c -> FishingRepository.saveFood(c, uuid, food)));
        api.players().holdSession(uuid, saved);
        var ignored =
                saved.exceptionally(
                        error -> {
                            log.warn("요리 버프 저장 실패 ({}): {}", uuid, String.valueOf(error));
                            return null;
                        });
    }

    private void removeTimer(Player p) {
        var bar = bars.remove(p.getUniqueId());
        if (bar != null) api.ui().hideBossBar(p, bar);
    }

    public void clearTimers() {
        for (Player p : org.bukkit.Bukkit.getOnlinePlayers()) removeTimer(p);
        bars.clear();
    }

    public void refreshTimers() {
        var now = Instant.now();
        for (Player p : org.bukkit.Bukkit.getOnlinePlayers()) {
            var id = p.getUniqueId();
            var f = api.players().get(id).map(h -> h.get(component).food()).orElse(null);
            if (f == null || !f.isActive(now)) {
                removeTimer(p);
                continue;
            }
            long left = (Duration.between(now, f.expiresAt()).toMillis() + 999) / 1000;
            var title =
                    net.kyori.adventure.text.Component.text(
                            "요리 · "
                                    + itemName(f.item())
                                    + "  "
                                    + String.format(
                                            java.util.Locale.ROOT,
                                            "%02d:%02d",
                                            left / 60,
                                            left % 60));
            var bar = bars.get(id);
            if (bar == null)
                bars.put(
                        id,
                        api.ui()
                                .showBossBar(
                                        p,
                                        title,
                                        1f,
                                        net.kyori.adventure.bossbar.BossBar.Color.GREEN));
            else bar.name(title);
        }
    }

    private String itemName(ItemId item) {
        return api.content()
                .snapshot()
                .get(ItemDef.TYPE, item.id())
                .map(ItemDef::name)
                .orElseGet(() -> ContentNames.plain(item.id()));
    }

    private double stat(UUID uuid, String key) {
        return api.modifiers().value(uuid, StatKey.of(key));
    }
}
