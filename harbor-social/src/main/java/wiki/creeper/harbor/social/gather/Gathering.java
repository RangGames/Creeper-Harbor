package wiki.creeper.harbor.social.gather;

import io.papermc.paper.command.brigadier.Commands;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.DialogClicks;
import wiki.creeper.harbor.core.api.FlagService;
import wiki.creeper.harbor.core.api.GatheringDrops;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborItem;
import wiki.creeper.harbor.core.api.ItemReceipt;
import wiki.creeper.harbor.core.api.ModuleContext;
import wiki.creeper.harbor.core.api.StarterTools;
import wiki.creeper.harbor.social.Social;
import wiki.creeper.harbor.social.friend.FriendService;
import wiki.creeper.harbor.social.gather.GatherRules.Kind;
import wiki.creeper.harbor.world.api.IsletService;
import wiki.creeper.harbor.world.api.RegionService;
import wiki.creeper.harbor.world.api.event.RegionFirstVisitEvent;

public final class Gathering implements Listener {
    private static final String CLOCK = "gather/tide";
    private static final String TOOL = "gather/rake";
    private static final String RAKE = GatheringDrops.RAKE.id().path();
    private static final String HINT = "gather/hint";
    private static final String SOUP = "gather/clam_soup";
    private final Plugin plugin;
    private final GatherEffects effects = new GatherEffects();
    private final java.util.Set<UUID> islandHarvests = new java.util.HashSet<>();
    private final Map<UUID, Harvest> pending = new HashMap<>();
    private final Social social;
    private final wiki.creeper.harbor.core.api.FleetService fleet;
    private final HarborApi api;
    private final FriendService friends;
    private final boolean quests;
    private final Map<UUID, Shore> shores = new HashMap<>();
    private final Map<UUID, Pick> recent = new HashMap<>();
    private final Map<UUID, Long> retries = new HashMap<>();

    private record Pick(Location location, long when, Kind kind) {}

    private Tide tide;
    private int step;

    public Gathering(
            ModuleContext ctx,
            Social social,
            FriendService friends,
            wiki.creeper.harbor.core.api.FleetService fleet) {
        this.fleet = fleet;
        plugin = ctx.plugin();
        this.social = social;
        this.friends = friends;
        quests = Bukkit.getPluginManager().isPluginEnabled("Harbor-Quest");
        api = social.api();
        String saved = api.flags().serverValue(CLOCK).orElse("");
        tide = Tide.restore(saved, System.currentTimeMillis(), ThreadLocalRandom.current());
        if (!saved.equals(tide.encode())) saveClock();
        ctx.listen(this);
        var _ = ctx.tasks().timer(1L, 2L, this::tick);
    }

    private void saveClock() {
        var _ =
                api.flags()
                        .setServer(CLOCK, tide.encode(), false)
                        .whenComplete(
                                (v, e) -> {
                                    if (e != null)
                                        social.log().warn("Gathering clock save failed", e);
                                });
    }

    private int setting(String path, int fallback) {
        return api.content().snapshot().single(Balance.TYPE).integer("gathering." + path, fallback);
    }

    private void tick() {
        effects.tick();
        long now = System.currentTimeMillis();
        Tide next = tide.advance(now, ThreadLocalRandom.current());
        boolean changed = next.open() != tide.open();
        if (!next.equals(tide)) {
            tide = next;
            saveClock();
            if (tide.warned())
                for (Player p : Bukkit.getOnlinePlayers()) social.send(p, "gather.warn");
        }
        step = (step + 1) % 5;
        int level = setting("sea_y", 28);
        int radius = Math.clamp(setting("radius", 5), 3, 8);
        for (Player p : Bukkit.getOnlinePlayers()) {
            UUID id = p.getUniqueId();
            Harvest harvest = pending.get(id);
            if (harvest != null) advance(p, harvest, level, now);
            if (!changed && Math.floorMod(p.getEntityId(), 5) != step) continue;
            String region = region(p);
            if (region.isEmpty() || p.getGameMode() == GameMode.SPECTATOR) {
                clear(p);
                continue;
            }
            var shore = shores.computeIfAbsent(id, k -> new Shore());
            var a = api.players().get(p).get(Activity.DATA);
            if (shore.show(p, a, region.equals("harbor"), level, tide, now, radius)
                    && !api.flags().hasPlayer(id, TOOL)
                    && now >= retries.getOrDefault(id, 0L)) {
                retries.put(id, now + 15000);
                rake(p);
            }
        }
    }

    private String region(Player p) {
        return api.service(RegionService.class)
                .flatMap(r -> r.regionAt(Objects.requireNonNull(p.getLocation())))
                .filter(r -> r.world().equals("harbor_main"))
                .map(r -> r.id().id().name())
                .orElse("");
    }

    private void clear(Player p) {
        var id = p.getUniqueId();
        cancel(id);
        effects.clear(id);
        Shore s = shores.remove(id);
        if (s != null) s.clear(p);
        recent.remove(id);
        retries.remove(id);
    }

    public void stop() {
        Bukkit.getOnlinePlayers().forEach(this::clear);
        effects.close();
    }

    @EventHandler
    public void quit(PlayerQuitEvent e) {
        clear(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void teleport(PlayerTeleportEvent e) {
        clear(e.getPlayer());
    }

    @EventHandler
    public void enter(wiki.creeper.harbor.world.api.event.RegionEnterEvent e) {
        fleet.entered(e.getPlayer().getUniqueId(), e.region().toString());
    }

    @EventHandler
    public void visit(RegionFirstVisitEvent e) {
        Activity.record(api, e.getPlayer().getUniqueId(), 0, 0, 1, 0);
        fleet.earn(e.getPlayer().getUniqueId(), "탐험", 1);
    }

    private void mark(Player p, String flag) {
        var _ =
                api.flags()
                        .setPlayer(p.getUniqueId(), FlagService.Scope.PERM, flag)
                        .whenComplete(
                                (v, e) -> {
                                    if (e != null)
                                        social.log().warn("Gathering progress save failed", e);
                                });
    }

    public static void hint(Player p, Social social) {
        social.send(p, "gather.hint");
        if (!social.api().flags().hasPlayer(p.getUniqueId(), HINT)) {
            var _ = social.api().flags().setPlayer(p.getUniqueId(), FlagService.Scope.PERM, HINT);
        }
    }

    private ItemStack item(String name) {
        if (name.equals("potato") || name.equals("brown_mushroom")) {
            var ingredient =
                    ItemStack.of(name.equals("potato") ? Material.POTATO : Material.BROWN_MUSHROOM);
            wiki.creeper.harbor.core.item.UsageTags.ingredient(ingredient);
            return ingredient;
        }
        String path = name.equals(RAKE) ? RAKE : GatherRules.target(name);
        return api.items()
                .create(
                        api.content()
                                .snapshot()
                                .get(ItemDef.TYPE, HarborId.parse(path))
                                .orElseThrow(),
                        1);
    }

    private boolean tool(@Nullable ItemStack stack) {
        return stack != null
                && !stack.isEmpty()
                && api.items().read(stack).orElse(null) instanceof HarborItem.Plain plain
                && plain.id().equals(GatheringDrops.RAKE);
    }

    private void rake(Player p) {
        if (api.players().frozen(p.getUniqueId())) return;
        if (StarterTools.owned(api, p).contains(GatheringDrops.RAKE)) {
            if (!api.flags().hasPlayer(p.getUniqueId(), TOOL)) mark(p, TOOL);
            else social.send(p, "gather.has_tool");
            return;
        }
        if (!p.getInventory().addItem(item(RAKE)).isEmpty()) {
            social.send(p, "gather.full");
            return;
        }
        if (!api.flags().hasPlayer(p.getUniqueId(), TOOL)) mark(p, TOOL);
        api.players().saveSoon(p.getUniqueId());
        social.send(p, "gather.tool");
    }

    public void register(Commands commands) {
        commands.register(
                Commands.literal("채집")
                        .requires(
                                s ->
                                        s.getExecutor() instanceof Player
                                                && s.getSender().hasPermission("harbor.social"))
                        .executes(
                                ctx -> {
                                    if (ctx.getSource().getExecutor() instanceof Player p) {
                                        social.send(p, "gather.guide");
                                        social.send(
                                                p,
                                                tide.open() ? "gather.low" : "gather.high",
                                                Social.text(
                                                        "minutes",
                                                        Math.max(
                                                                1,
                                                                (tide.end()
                                                                                - System
                                                                                        .currentTimeMillis()
                                                                                + 59999)
                                                                        / 60000)));
                                    }
                                    return 1;
                                })
                        .build());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void pick(PlayerInteractEvent e) {
        if (DialogClicks.consumed(e)) return;
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getHand() != EquipmentSlot.HAND) return;
        Player p = e.getPlayer();
        UUID id = p.getUniqueId();
        if (api.players().frozen(id)) return;
        var b = e.getClickedBlock();
        if (b == null || p.isDead() || p.getGameMode() == GameMode.SPECTATOR) return;
        var islands = api.service(IsletService.class).orElse(null);
        if (islands != null && islands.contains(b)) {
            e.setCancelled(true);
            if (pending.containsKey(id) || !islands.canGather(p, b)) return;
            islandHarvests.add(id);
            Harvest active = Harvest.begin(plugin, p, b, Kind.LEAF, duration(id));
            pending.put(id, active);
            GatherEffects.stroke(p, active, 0);
            return;
        }
        Shore shore = shores.get(id);
        if (shore == null) return;
        String region = region(p);
        if (region.isEmpty()) return;
        Kind kind = shore.at(p, b, region.equals("harbor"), setting("sea_y", 28));
        if (kind == null) return;
        long now = System.currentTimeMillis();
        boolean low = tide.open() && now < tide.end();
        if (kind == Kind.FLAT && !low) return;
        var hp = api.players().get(p);
        Activity a = hp.get(Activity.DATA);
        String key = Shore.key(b, kind);
        if (!a.ready(key, now)) return;
        e.setCancelled(true);
        if (pending.containsKey(id)) return;
        if (!GatherRules.allowed(kind, tool(p.getInventory().getItemInMainHand()), low)) {
            social.send(p, "gather.need");
            return;
        }
        if (!StarterTools.ready(api, p, GatheringDrops.RAKE)) return;
        Harvest active = Harvest.begin(plugin, p, b, kind, duration(id));
        pending.put(id, active);
        GatherEffects.stroke(p, active, 0);
    }

    private int duration(UUID id) {
        return GatherRules.duration(
                setting("duration_ticks", 60),
                api.modifiers()
                        .value(id, wiki.creeper.harbor.core.api.StatKey.of("harvest_ticks_saved")));
    }

    private void cancel(UUID id) {
        islandHarvests.remove(id);
        Harvest active = pending.remove(id);
        if (active != null) active.timer().remove();
    }

    private void advance(Player p, Harvest active, int level, long now) {
        UUID id = p.getUniqueId();
        if (islandHarvests.contains(id)) {
            var service = api.service(IsletService.class).orElse(null);
            if (service == null
                    || p.isDead()
                    || p.getGameMode() == GameMode.SPECTATOR
                    || api.players().frozen(id)
                    || !active.nearby(p)
                    || !service.canGather(p, active.site())) {
                cancel(id);
                return;
            }
            if (!active.complete(p)) return;
            cancel(id);
            service.harvest(p, active.site())
                    .ifPresent(
                            prize -> {
                                var hp = api.players().get(p);
                                hp.set(
                                        Activity.DATA,
                                        hp.get(Activity.DATA)
                                                .harvest(
                                                        Shore.key(active.site(), Kind.LEAF),
                                                        now,
                                                        now + 1000));
                                fleet.earn(id, "채집", 1);
                                Bukkit.getPluginManager()
                                        .callEvent(
                                                new wiki.creeper.harbor.core.api.event
                                                        .HarvestCompletedEvent(p));
                                if (quests) GatherSignals.islet(api, p, prize);
                                cooperate(p, Kind.LEAF, now);
                                api.players().saveSoon(id);
                                effects.success(plugin, p, active, prize, true);
                            });
            return;
        }
        Kind kind = active.kind();
        boolean flat = kind == Kind.FLAT;
        Shore shore = shores.get(id);
        if (shore == null
                || p.isDead()
                || p.getGameMode() == GameMode.SPECTATOR
                || api.players().frozen(id)
                || !active.nearby(p)
                || !GatherRules.allowed(
                        kind,
                        tool(p.getInventory().getItemInMainHand()),
                        tide.open() && now < tide.end())) {
            cancel(id);
            return;
        }
        if (!StarterTools.ready(api, p, GatheringDrops.RAKE)) {
            cancel(id);
            return;
        }
        String region = region(p);
        if (region.isEmpty()
                || shore.at(p, active.site(), region.equals("harbor"), level) != kind) {
            cancel(id);
            return;
        }
        if (!active.complete(p)) return;
        cancel(id);
        var hp = api.players().get(p);
        Activity a = hp.get(Activity.DATA);
        String key = Shore.key(active.site(), kind);
        if (!a.ready(key, now)) return;
        String reward =
                kind.roll(
                        ThreadLocalRandom.current().nextInt(100),
                        Math.clamp(setting("rare_percent", 15), 1, 95));
        ItemStack prize = item(reward);
        if (!p.getInventory().addItem(prize.clone()).isEmpty()) {
            social.send(p, "gather.full");
            return;
        }
        StarterTools.wear(api, p, GatheringDrops.RAKE);
        hp.set(Activity.DATA, a.harvest(key, now, flat ? tide.end() : now + 300000L));
        fleet.earn(p.getUniqueId(), "채집", 1);
        org.bukkit.Bukkit.getPluginManager()
                .callEvent(new wiki.creeper.harbor.core.api.event.HarvestCompletedEvent(p));
        if (flat) {
            int sample = Math.floorMod(key.hashCode() + Long.hashCode(tide.end()), 6);
            String flag = "shore_sample/s" + sample;
            if (!api.flags().hasPlayer(id, flag)) {
                mark(p, flag);
                p.sendMessage(
                        net.kyori.adventure.text.Component.text(
                                "이슬 » 새 표본을 그려 뒀어요! /오늘 → 주간 특별전",
                                net.kyori.adventure.text.format.NamedTextColor.AQUA));
            }
        }
        social.send(
                p,
                "gather.got",
                net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.component(
                        "name", api.messages().get("gather.loot." + reward)));
        if (reward.equals("clam")
                && api.flags().hasPlayer(id, HINT)
                && !api.flags().hasPlayer(id, SOUP)) {
            mark(p, SOUP);
            social.send(p, "gather.learn");
        }
        api.players().saveSoon(id);
        if (quests) GatherSignals.picked(api, p, reward);
        var random = ThreadLocalRandom.current();
        if (GatherRules.extraVegetable(
                kind, random.nextInt(100), setting("vegetable_percent", 50))) {
            var vegetables = GatherRules.VEGETABLES;
            giveExtra(p, vegetables.get(random.nextInt(vegetables.size())), "gather.got");
        }
        cooperate(p, kind, now);
        effects.success(plugin, p, active, prize, reward.equals(kind.rare));
    }

    private void cooperate(Player p, Kind kind, long now) {
        UUID id = p.getUniqueId();
        Location here = Objects.requireNonNull(p.getLocation());
        for (UUID other : friends.friendsOf(id)) {
            Pick last = recent.get(other);
            if (last == null
                    || !Objects.equals(here.getWorld(), last.location().getWorld())
                    || !GatherRules.together(
                            now - last.when(), here.distanceSquared(last.location()))) continue;
            Player q = Bukkit.getPlayer(other);
            if (q == null
                    || api.players().frozen(other)
                    || !q.getWorld().equals(p.getWorld())
                    || here.distanceSquared(q.getLocation()) > 25) continue;
            recent.remove(other);
            recent.remove(id);
            var _ =
                    friends.store()
                            .addPoints(id, other, 1)
                            .whenComplete(
                                    (v, e) -> {
                                        if (e != null)
                                            social.log()
                                                    .warn("Gathering friendship save failed", e);
                                    });
            bonus(p, kind);
            bonus(q, last.kind());
            api.players().saveSoon(other);
            if (quests) GatherSignals.pair(api, p, q);
            return;
        }
        recent.put(id, new Pick(here, now, kind));
    }

    private void bonus(Player p, Kind kind) {
        social.send(p, "gather.pair");
        if (ThreadLocalRandom.current().nextInt(100)
                >= Math.clamp(setting("bonus_percent", 10), 0, 100)) return;
        giveExtra(p, kind.rare, "gather.bonus");
    }

    private void extraActivity(Player p, String reward) {
        if (quests && GatherRules.VEGETABLES.contains(reward))
            wiki.creeper.harbor.social.QuestActivities.signal(api, p, "vegetable/" + reward);
    }

    private void giveExtra(Player p, String reward, String message) {
        ItemStack stack = item(reward);
        if (!p.getInventory().addItem(stack).isEmpty()) {
            api.mail()
                    .ifPresentOrElse(
                            mail ->
                                    social.then(
                                            p,
                                            mail.sendItem(
                                                    p.getUniqueId(), item(reward), "gather", null),
                                            v -> {
                                                extraActivity(p, reward);
                                                ItemReceipt.show(
                                                        api.messages(),
                                                        p,
                                                        "receipt.mail",
                                                        api.messages().get("gather.loot." + reward),
                                                        1);
                                            }),
                            () -> {
                                p.getWorld()
                                        .dropItemNaturally(p.getLocation(), item(reward))
                                        .setOwner(p.getUniqueId());
                                extraActivity(p, reward);
                                ItemReceipt.show(
                                        api.messages(),
                                        p,
                                        "receipt.ground",
                                        api.messages().get("gather.loot." + reward),
                                        1);
                            });
        } else {
            extraActivity(p, reward);
            social.send(
                    p,
                    message,
                    net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.component(
                            "name", api.messages().get("gather.loot." + reward)));
        }
    }
}
