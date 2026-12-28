package wiki.creeper.harbor.world.treasure;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import io.papermc.paper.persistence.PersistentDataContainerView;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.ItemId;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.common.ledger.LedgerError;
import wiki.creeper.harbor.common.util.Result;
import wiki.creeper.harbor.core.api.DialogClicks;
import wiki.creeper.harbor.core.api.HandoffBlocker;
import wiki.creeper.harbor.core.api.ItemProtection;
import wiki.creeper.harbor.core.api.MailService;
import wiki.creeper.harbor.core.api.PlayerComponent;
import wiki.creeper.harbor.core.api.WaypointService;
import wiki.creeper.harbor.fishing.api.TreasureDropHook;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.api.RegionService;
import wiki.creeper.harbor.world.api.TreasureHistory;
import wiki.creeper.harbor.world.api.TreasureService;
import wiki.creeper.harbor.world.api.event.TreasureClaimedEvent;
import wiki.creeper.harbor.world.content.RegionExt;
import wiki.creeper.harbor.world.content.TreasureTable;
import wiki.creeper.harbor.world.content.WorldBalance;
import wiki.creeper.harbor.world.region.WorldIndex;

/**
 * Treasure maps (docs 20 8.4 'treasure maps'). When Fishing draws a treasure map as junk, the map
 * is made by the registered {@link TreasureDropHook} (the chance is Fishing's job). The map stores
 * uid, region, location, tier and a point offset by up to 48 blocks in custom_data, and while held
 * it shows direction and distance on the action bar and as a locator bar waypoint (Core
 * WaypointService, Phase 1 verification item). Within 64 blocks it shows the exact position, and
 * using it within 3 blocks opens a personal treasure chest after a 3-second digging animation. The
 * treasure_claim insert (map uid unique), gold payment and all item letters share one transaction.
 * A copied map cannot issue another reward, even after a crash before the first receipt.
 */
public final class TreasureManager
        implements TreasureService, TreasureDropHook, Listener, TreasureHistory {

    public static final PlayerComponent<Totals> HISTORY =
            new PlayerComponent<>(
                    "treasure_history",
                    (connection, player, season) ->
                            TreasureJournal.totals(connection, player, season.value()),
                    (connection, player, season, totals) -> {});

    private static final HarborId MAP_ITEM = HarborId.parse("item/tool/treasure_map");

    private record MapData(
            UUID uid, RegionId region, String site, String tier, double fx, double fz) {}

    private static final String WAYPOINT_OWNER = "treasure";

    private final WorldKit kit;
    private final RegionService regions;
    private final TreasureSettlements settlements = new TreasureSettlements();
    private final Set<UUID> digging = new HashSet<>();
    private final TreasureFx fx;

    private final FloatingBarrels barrels;

    public TreasureManager(WorldKit kit, RegionService regions) {
        this.regions = regions;
        barrels = new FloatingBarrels(kit, regions);
        this.kit = kit;
        this.fx = new TreasureFx(kit);
    }

    @Override
    public Totals atLogin(UUID player) {
        return kit.api().players().get(player).map(hp -> hp.get(HISTORY)).orElse(Totals.EMPTY);
    }

    public HandoffBlocker handoffBlocker() {
        return (player, destination) -> settlements.check(player.getUniqueId());
    }

    @Override
    public CompletableFuture<Long> latestDig(UUID player) {
        int season = kit.season();
        return kit.api().database().async(c -> TreasureJournal.latest(c, player, season));
    }

    public void start() {
        var _ = kit.tasks().timer(20, 20, this::hints);
        var _ = kit.tasks().timer(20, FloatingBarrels.STEP, barrels::tick);
    }

    public void shutdown() {
        barrels.clear();
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBarrelAt(PlayerInteractAtEntityEvent event) {
        onBarrel(event);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBarrel(PlayerInteractEntityEvent event) {
        var barrel = barrels.find(event.getRightClicked());
        if (barrel == null) return;
        event.setCancelled(true);
        if (event.getHand() == EquipmentSlot.HAND) collect(event.getPlayer(), barrel, false);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void reel(org.bukkit.event.player.PlayerFishEvent e) {
        switch (e.getState()) {
            case REEL_IN, CAUGHT_ENTITY -> {
                var b = barrels.hooked(e.getPlayer(), e.getHook());
                if (b != null) collect(e.getPlayer(), b, true);
            }
            default -> {}
        }
    }

    private void collect(Player player, FloatingBarrels.Barrel barrel, boolean rod) {
        UUID id = player.getUniqueId();
        if (digging.contains(id) || !active(player) || !barrels.reserve(player, barrel, rod))
            return;
        digging.add(id);
        claim(
                player,
                new MapData(
                        barrel.uid(),
                        barrel.region(),
                        "floating_barrel",
                        "floating",
                        barrel.at().getX(),
                        barrel.at().getZ()),
                barrel.at());
    }

    private TreasureTable table() {
        return kit.api().content().snapshot().single(TreasureTable.TYPE);
    }

    // ------------------------------------------------------------------ creation

    @Override
    public void onTreasureMap(Player player, Location bobber, RegionId region) {
        createMap(player, region)
                .ifPresent(
                        map -> {
                            kit.give(player, map);
                            kit.journey(player, "map");
                            kit.send(player, "world.treasure.found");
                        });
    }

    @Override
    public Optional<ItemStack> createMap(Player player, RegionId region) {
        return create(player, region, null);
    }

    @Override
    public Optional<ItemStack> createMap(Player player, RegionId region, String tier) {
        return create(player, region, tier);
    }

    private Optional<ItemStack> create(Player player, RegionId regionId, @Nullable String tierId) {
        Optional<WorldIndex.Entry> region = kit.index().get(regionId);
        Optional<ItemDef> def = kit.api().content().snapshot().get(ItemDef.TYPE, MAP_ITEM);
        if (region.isEmpty() || def.isEmpty() || region.get().ext().treasureSites().isEmpty()) {
            return Optional.empty();
        }
        ThreadLocalRandom random = ThreadLocalRandom.current();
        TreasureTable table = table();
        Optional<TreasureTable.Tier> tier =
                tierId == null ? table.pickTier(regionId, random) : table.tier(tierId, regionId);
        if (tier.isEmpty()) {
            return Optional.empty();
        }
        List<RegionExt.TreasureSite> sites = region.get().ext().treasureSites();
        RegionExt.TreasureSite site = sites.get(random.nextInt(sites.size()));
        double fuzz = kit.balance().treasureFuzz();
        double angle = random.nextDouble() * Math.PI * 2;
        double dist = random.nextDouble() * fuzz;
        double fx = site.at().x() + Math.cos(angle) * dist;
        double fz = site.at().z() + Math.sin(angle) * dist;
        ItemStack map = kit.api().items().create(def.get(), 1);
        UUID uid = UUID.randomUUID();
        map.editPersistentDataContainer(
                pdc -> {
                    pdc.set(kit.key("map_uid"), PersistentDataType.STRING, uid.toString());
                    pdc.set(kit.key("map_region"), PersistentDataType.STRING, regionId.toString());
                    pdc.set(kit.key("map_site"), PersistentDataType.STRING, site.id());
                    pdc.set(kit.key("map_tier"), PersistentDataType.STRING, tier.get().id());
                    pdc.set(kit.key("map_fx"), PersistentDataType.DOUBLE, fx);
                    pdc.set(kit.key("map_fz"), PersistentDataType.DOUBLE, fz);
                    // First finder (for auditing; maps may be traded)
                    pdc.set(
                            kit.key("map_finder"),
                            PersistentDataType.STRING,
                            player.getUniqueId().toString());
                });
        List<Component> lore = new ArrayList<>();
        ItemLore old = map.getData(DataComponentTypes.LORE);
        if (old != null) {
            lore.addAll(old.lines());
        }
        // Maps are transferable. Resolve coordinates for the current holder, never the item.
        lore.add(
                Component.text(region.get().def().name()).decoration(TextDecoration.ITALIC, false));
        map.setData(DataComponentTypes.LORE, ItemLore.lore(lore));
        return Optional.of(map);
    }

    @Override
    public boolean isTreasureMap(ItemStack stack) {
        return read(stack).isPresent();
    }

    // Legacy maps kept the original owner's hint in lore. Match only that generated line.
    private void removeLegacyHint(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty() || !stack.hasData(DataComponentTypes.LORE)) return;
        var data = read(stack).orElse(null);
        if (data == null) return;
        var region = kit.index().get(data.region()).orElse(null);
        ItemLore old = stack.getData(DataComponentTypes.LORE);
        if (region == null || old == null || old.lines().isEmpty()) return;
        var lines = new ArrayList<>(old.lines());
        var plain =
                net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText();
        var legacy =
                kit.api()
                        .messages()
                        .get(
                                "world.treasure.lore",
                                Placeholder.parsed("region", region.def().name()),
                                Placeholder.unparsed("x", Long.toString(Math.round(data.fx()))),
                                Placeholder.unparsed("z", Long.toString(Math.round(data.fz()))));
        if (!plain.serialize(lines.getLast()).equals(plain.serialize(legacy))) return;
        lines.set(
                lines.size() - 1,
                Component.text(region.def().name()).decoration(TextDecoration.ITALIC, false));
        stack.setData(DataComponentTypes.LORE, ItemLore.lore(lines));
    }

    @EventHandler
    public void onMapJoin(org.bukkit.event.player.PlayerJoinEvent event) {
        for (var stack : event.getPlayer().getInventory().getContents()) removeLegacyHint(stack);
    }

    @EventHandler(ignoreCancelled = true)
    public void onMapPickup(org.bukkit.event.entity.EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player) removeLegacyHint(event.getItem().getItemStack());
    }

    @EventHandler(ignoreCancelled = true)
    public void onMapOpen(org.bukkit.event.inventory.InventoryOpenEvent event) {
        if (event.getInventory().getHolder(false) instanceof org.bukkit.block.Container
                || event.getInventory().getType()
                        == org.bukkit.event.inventory.InventoryType.ENDER_CHEST) {
            for (var stack : event.getInventory().getContents()) removeLegacyHint(stack);
        }
    }

    private Optional<MapData> read(@Nullable ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return Optional.empty();
        }
        PersistentDataContainerView pdc = stack.getPersistentDataContainer();
        String uid = pdc.get(kit.key("map_uid"), PersistentDataType.STRING);
        String region = pdc.get(kit.key("map_region"), PersistentDataType.STRING);
        String site = pdc.get(kit.key("map_site"), PersistentDataType.STRING);
        String tier = pdc.get(kit.key("map_tier"), PersistentDataType.STRING);
        Double fx = pdc.get(kit.key("map_fx"), PersistentDataType.DOUBLE);
        Double fz = pdc.get(kit.key("map_fz"), PersistentDataType.DOUBLE);
        if (uid == null
                || region == null
                || site == null
                || tier == null
                || fx == null
                || fz == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(
                    new MapData(UUID.fromString(uid), RegionId.parse(region), site, tier, fx, fz));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private Optional<Location> siteLocation(MapData data) {
        var region = kit.index().get(data.region()).orElse(null);
        if (region == null) return Optional.empty();
        var w = kit.bukkitWorld(region.def().world());
        if (w == null) return Optional.empty();
        for (var site : region.ext().treasureSites()) {
            if (site.id().equals(data.site())) {
                var point = site.at();
                return Optional.of(
                        TreasurePoint.resolve(
                                new Location(w, point.x() + 0.5, point.y(), point.z() + 0.5)));
            }
        }
        return Optional.empty();
    }

    // ------------------------------------------------------------------ guidance

    private void hints() {
        WorldBalance b = kit.balance();
        fx.prune();
        for (Player player : Bukkit.getOnlinePlayers()) {
            Optional<MapData> data =
                    read(player.getInventory().getItemInMainHand())
                            .or(() -> read(player.getInventory().getItemInOffHand()));
            if (data.isEmpty() || digging.contains(player.getUniqueId())) {
                kit.api().waypoints().clear(player, WAYPOINT_OWNER);
                continue;
            }
            Optional<Location> site = siteLocation(data.get());
            Location at = WorldKit.loc(player);
            if (site.isEmpty() || !java.util.Objects.equals(site.get().getWorld(), at.getWorld())) {
                kit.api().waypoints().clear(player, WAYPOINT_OWNER);
                kit.actionBar(player, "world.treasure.other_world");
                continue;
            }
            double exact = at.distance(site.get());
            boolean precise = exact <= b.treasureExactWithin();
            double tx = precise ? site.get().getX() : data.get().fx();
            double tz = precise ? site.get().getZ() : data.get().fz();
            double dx = tx - at.getX();
            double dz = tz - at.getZ();
            int distance = TreasurePoint.distance(precise, exact, dx, dz);
            String depth =
                    TreasurePoint.hint(
                            at.distanceSquared(site.get()),
                            b.treasureClaimRadius(),
                            site.get().getY() - at.getY());
            waypoint(player, new Location(at.getWorld(), tx, site.get().getY(), tz));
            var hint =
                    kit.api()
                            .messages()
                            .get(
                                    precise ? "world.treasure.near" : "world.treasure.far",
                                    Placeholder.unparsed("distance", String.valueOf(distance)),
                                    Placeholder.unparsed("depth", depth),
                                    Placeholder.unparsed("arrow", arrow(at.getYaw(), dx, dz)));
            if (regions.hasVisited(player.getUniqueId(), data.get().region())) {
                hint =
                        hint.appendSpace()
                                .append(
                                        kit.api()
                                                .messages()
                                                .get(
                                                        "world.atlas.approx",
                                                        Placeholder.unparsed(
                                                                "x", Long.toString(Math.round(tx))),
                                                        Placeholder.unparsed(
                                                                "z",
                                                                Long.toString(Math.round(tz)))));
            }
            kit.api().ui().actionBar(player, hint);
            if (precise && !fx.mark(player, "treasure", site.get(), TreasureFx.TREASURE, 20)) {
                player.spawnParticle(
                        Particle.END_ROD,
                        site.get().clone().add(0, 1.5, 0),
                        4,
                        0.2,
                        0.6,
                        0.2,
                        0.01);
            }
        }
    }

    /**
     * Locator bar waypoint toward the point the map shows (the fuzzed point until close, then the
     * exact site), next to the action bar arrow.
     */
    private void waypoint(Player player, Location target) {
        Balance balance = kit.api().content().snapshot().single(Balance.TYPE);
        kit.api()
                .waypoints()
                .set(
                        player,
                        WAYPOINT_OWNER,
                        List.of(
                                new WaypointService.Target(
                                        "map",
                                        target,
                                        balance.string("waypoint.colors.treasure").orElse(null),
                                        balance.string("waypoint.styles.treasure").orElse(null),
                                        balance.number("waypoint.treasure_range", 2048)
                                                * (1 + kit.stat(player, "waypoint_range", 0)))));
    }

    /** Arrow relative to the facing direction. */
    static String arrow(float yaw, double dx, double dz) {
        double target = Math.toDegrees(Math.atan2(-dx, dz));
        double diff = ((target - yaw) % 360 + 540) % 360 - 180;
        String[] arrows = {"↑", "↗", "→", "↘", "↓", "↙", "←", "↖"};
        int index = (int) Math.round(diff / 45.0);
        return arrows[Math.floorMod(index, 8)];
    }

    // ------------------------------------------------------------------ claiming

    private static final String MAIL_SOURCE = "treasure";

    @EventHandler(priority = EventPriority.HIGH)
    public void onUse(PlayerInteractEvent event) {
        if (DialogClicks.consumed(event)) return;
        if (event.getHand() == null
                || (event.getAction() != Action.RIGHT_CLICK_AIR
                        && event.getAction() != Action.RIGHT_CLICK_BLOCK)) {
            return;
        }
        Player player = event.getPlayer();
        Optional<MapData> data = read(event.getItem());
        if (data.isEmpty()) {
            return;
        }
        event.setCancelled(true);
        if (!active(player)) return;
        if (ItemProtection.locked(event.getItem())) {
            kit.send(player, "world.treasure.dig_cancel");
            return;
        }
        Optional<Location> site = siteLocation(data.get());
        Location at = WorldKit.loc(player);
        double radius = kit.balance().treasureClaimRadius();
        if (site.isEmpty()
                || !java.util.Objects.equals(site.get().getWorld(), at.getWorld())
                || !TreasurePoint.inReach(at.distanceSquared(site.get()), radius)) {
            kit.send(player, "world.treasure.not_here");
            return;
        }
        if (!digging.add(player.getUniqueId())) {
            return;
        }
        dig(player, data.get(), site.get(), at, kit.balance().treasureDigTicks(), 0);
    }

    /** Digging animation (1-second steps instead of a Sequence; cancelled on movement). */
    private void dig(
            Player player, MapData data, Location site, Location start, int total, int done) {
        if (!active(player)
                || !player.getWorld().equals(start.getWorld())
                || WorldKit.loc(player).distanceSquared(start) > 2.25) {
            digging.remove(player.getUniqueId());
            if (player.isOnline()) {
                kit.send(player, "world.treasure.dig_cancel");
            }
            return;
        }
        if (done >= total) {
            // A map can be locked or traded while the animation is playing.
            if (mapSlot(player, data.uid()) < 0) {
                digging.remove(player.getUniqueId());
                kit.send(player, "world.treasure.dig_cancel");
                return;
            }
            claim(player, data, site);
            return;
        }
        player.spawnParticle(
                Particle.BLOCK, site, 20, 0.4, 0.2, 0.4, Material.SAND.createBlockData());
        player.playSound(site, Sound.ITEM_SHOVEL_FLATTEN, 1f, 0.8f);
        fx.dig(player, site, done / (double) Math.max(total, 1));
        var _ = kit.tasks().later(10, () -> dig(player, data, site, start, total, done + 10));
    }

    @SuppressWarnings("ReferenceEquality")
    private boolean active(Player player) {
        return player.isOnline()
                && !kit.api().players().frozen(player.getUniqueId())
                && !player.isDead()
                && player == Bukkit.getPlayer(player.getUniqueId());
    }

    private void claim(Player player, MapData data, Location site) {
        UUID uuid = player.getUniqueId();
        TreasureTable table = table();
        Optional<TreasureTable.Tier> tier = table.tier(data.tier(), data.region());
        Optional<MailService> mailbox = kit.api().mail();
        if (tier.isEmpty() || mailbox.isEmpty()) {
            digging.remove(uuid);
            barrels.finish(data.uid(), false);
            if (active(player)) kit.send(player, "world.treasure.failed");
            return;
        }
        MailService mail = mailbox.get();
        TreasureTable.Roll roll =
                table.roll(tier.get(), data.region(), ThreadLocalRandom.current());
        List<TreasureJournal.Letter> letters;
        CompletableFuture<Result<List<Long>, LedgerError>> work;
        try {
            // Serialize on the main thread, before any payment. Retries reuse the same roll.
            letters = prepare(mail, uuid, data, roll);
            work =
                    TreasureJournal.claim(
                            kit,
                            data.uid(),
                            uuid,
                            data.region().toString(),
                            data.site(),
                            data.tier(),
                            roll.gold(),
                            letters);
        } catch (RuntimeException error) {
            digging.remove(uuid);
            barrels.finish(data.uid(), false);
            kit.log().error("보물 보상 준비 실패: {}", data.uid(), error);
            kit.send(player, "world.treasure.failed");
            return;
        }
        // Hold the entire chain before a quit can start. A mailed claim counts as a dig too.
        var settled =
                work.exceptionally(
                                error -> {
                                    kit.log().error("보물 청구 실패: {}", data.uid(), error);
                                    return Result.err(LedgerError.DATABASE);
                                })
                        .thenComposeAsync(
                                result -> {
                                    digging.remove(uuid);
                                    boolean duplicate =
                                            result
                                                            instanceof
                                                            Result.Err<List<Long>, LedgerError>(
                                                                    LedgerError error)
                                                    && error == LedgerError.DUPLICATE;
                                    boolean floating = data.site().equals("floating_barrel");
                                    if (floating)
                                        barrels.finish(data.uid(), result.isOk() || duplicate);
                                    if (!result.isOk()) {
                                        if (active(player)) {
                                            if (duplicate && !floating)
                                                removeMap(player, data.uid());
                                            kit.send(
                                                    player,
                                                    duplicate
                                                            ? "world.treasure.already"
                                                            : "world.treasure.failed");
                                        }
                                        return CompletableFuture.<Void>completedFuture(null);
                                    }
                                    var progress =
                                            TreasureJournal.record(
                                                    kit.api().flags(),
                                                    uuid,
                                                    true,
                                                    data.site(),
                                                    data.tier());
                                    var delivery = finish(player, data, site, roll, mail, letters);
                                    return CompletableFuture.allOf(progress, delivery);
                                },
                                kit.tasks().main());
        settlements.track(uuid, settled);
        kit.api().players().holdSession(uuid, settled);
        var _ =
                settled.exceptionally(
                        error -> {
                            kit.log().error("보물 정산 또는 발굴 기록 저장 실패: {}", data.uid(), error);
                            return null;
                        });
    }

    private CompletableFuture<Void> finish(
            Player player,
            MapData data,
            Location site,
            TreasureTable.Roll roll,
            MailService mail,
            List<TreasureJournal.Letter> letters) {
        UUID owner = player.getUniqueId();
        if (!active(player)) {
            // The saved map is spent. Do not dispatch inventory listeners into a frozen session.
            mail.notifyArrived(owner);
            return CompletableFuture.completedFuture(null);
        }
        boolean floating = data.site().equals("floating_barrel");
        if (!floating) removeMap(player, data.uid());
        var receipts =
                TreasureJournal.deliver(
                                letters, ref -> mail.autoClaimItem(player, MAIL_SOURCE, ref))
                        .handleAsync(
                                (all, error) -> {
                                    if (error != null) {
                                        kit.log()
                                                .warn(
                                                        "보물 자동 수령 실패, 우편함에 보관: {}",
                                                        data.uid(),
                                                        error);
                                    }
                                    if (!Boolean.TRUE.equals(all)) mail.notifyArrived(owner);
                                    return (Void) null;
                                },
                                kit.tasks().main());
        if (floating) {
            player.playSound(site, Sound.BLOCK_BARREL_OPEN, 1f, 1f);
            player.spawnParticle(Particle.SPLASH, site, 24, 0.4, 0.2, 0.4, 0.12);
            fx.claim(player, site);
        } else fx.showChest(player, site);
        kit.send(
                player,
                floating ? "world.treasure.barrel" : "world.treasure.claimed",
                Placeholder.unparsed("reward", String.valueOf(roll.gold())));
        Bukkit.getPluginManager()
                .callEvent(
                        new TreasureClaimedEvent(
                                player,
                                data.region(),
                                data.site(),
                                data.tier(),
                                roll.gold(),
                                roll.hint()));
        return receipts;
    }

    private static ItemStack salvage(boolean floating) {
        return ItemStack.of(
                floating ? org.bukkit.Material.OAK_PLANKS : org.bukkit.Material.IRON_NUGGET, 3);
    }

    private List<TreasureJournal.Letter> prepare(
            MailService mail, UUID owner, MapData data, TreasureTable.Roll roll) {
        List<TreasureJournal.Letter> letters = new ArrayList<>();
        for (Map.Entry<ItemId, Integer> entry : roll.items().entrySet()) {
            ItemStack stack =
                    kit.createItem(entry.getKey().id(), entry.getValue())
                            .orElseThrow(
                                    () ->
                                            new IllegalStateException(
                                                    "Unknown reward " + entry.getKey()));
            String ref = "treasure:" + data.uid() + ":" + letters.size();
            letters.add(
                    new TreasureJournal.Letter(
                            ref, mail.sendItemInTx(owner, stack, MAIL_SOURCE, ref)));
        }
        String ref = "salvage:" + data.uid();
        var extra = salvage(data.site().equals("floating_barrel"));
        letters.add(
                new TreasureJournal.Letter(ref, mail.sendItemInTx(owner, extra, MAIL_SOURCE, ref)));
        return List.copyOf(letters);
    }

    private int mapSlot(Player player, UUID uid) {
        ItemStack[] contents = player.getInventory().getContents();
        for (int i = 0; i < contents.length; i++) {
            Optional<MapData> d = read(contents[i]);
            if (d.isPresent() && d.get().uid().equals(uid) && !ItemProtection.locked(contents[i])) {
                return i;
            }
        }
        return -1;
    }

    private void removeMap(Player player, UUID uid) {
        int slot = mapSlot(player, uid);
        if (slot < 0) return;
        ItemStack stack = player.getInventory().getItem(slot);
        if (stack == null) return;
        stack.setAmount(stack.getAmount() - 1);
        player.getInventory().setItem(slot, stack.getAmount() <= 0 ? null : stack);
        kit.api().players().saveSoon(player.getUniqueId());
    }
}
