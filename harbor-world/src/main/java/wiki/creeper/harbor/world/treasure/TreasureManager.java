package wiki.creeper.harbor.world.treasure;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import io.papermc.paper.persistence.PersistentDataContainerView;
import java.sql.PreparedStatement;
import java.sql.SQLIntegrityConstraintViolationException;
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
import wiki.creeper.harbor.common.db.SqlConsumer;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.ItemId;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.common.ledger.LedgerEntry;
import wiki.creeper.harbor.common.ledger.LedgerError;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.common.util.Result;
import wiki.creeper.harbor.core.api.DialogClicks;
import wiki.creeper.harbor.core.api.MailService;
import wiki.creeper.harbor.core.api.WaypointService;
import wiki.creeper.harbor.fishing.api.TreasureDropHook;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.api.RegionService;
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
 * treasure_claim insert (map uid unique) and the gold payment (TREASURE, reference ID = uid) are
 * one transaction, so copied maps give no reward.
 */
public final class TreasureManager implements TreasureService, TreasureDropHook, Listener {

    private static final HarborId MAP_ITEM = HarborId.parse("item/tool/treasure_map");

    private record MapData(
            UUID uid, RegionId region, String site, String tier, double fx, double fz) {}

    private static final String WAYPOINT_OWNER = "treasure";

    private final WorldKit kit;
    private final Set<UUID> digging = new HashSet<>();
    private final TreasureFx fx;

    private final FloatingBarrels barrels;

    public TreasureManager(WorldKit kit, RegionService regions) {
        barrels = new FloatingBarrels(kit, regions);
        this.kit = kit;
        this.fx = new TreasureFx(kit);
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
        if (digging.contains(id)
                || kit.api().players().frozen(id)
                || !barrels.reserve(player, barrel, rod)) return;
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
        lore.add(
                kit.api()
                        .messages()
                        .get(
                                "world.treasure.lore",
                                Placeholder.parsed("region", region.get().def().name()),
                                Placeholder.unparsed("x", String.valueOf(Math.round(fx))),
                                Placeholder.unparsed("z", String.valueOf(Math.round(fz))))
                        .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE));
        map.setData(DataComponentTypes.LORE, ItemLore.lore(lore));
        return Optional.of(map);
    }

    @Override
    public boolean isTreasureMap(ItemStack stack) {
        return read(stack).isPresent();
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
            kit.actionBar(
                    player,
                    precise ? "world.treasure.near" : "world.treasure.far",
                    Placeholder.unparsed("distance", String.valueOf(distance)),
                    Placeholder.unparsed("depth", depth),
                    Placeholder.unparsed("arrow", arrow(at.getYaw(), dx, dz)));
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
        if (!player.isOnline()
                || !player.getWorld().equals(start.getWorld())
                || WorldKit.loc(player).distanceSquared(start) > 2.25) {
            digging.remove(player.getUniqueId());
            if (player.isOnline()) {
                kit.send(player, "world.treasure.dig_cancel");
            }
            return;
        }
        if (done >= total) {
            claim(player, data, site);
            return;
        }
        player.spawnParticle(
                Particle.BLOCK, site, 20, 0.4, 0.2, 0.4, Material.SAND.createBlockData());
        player.playSound(site, Sound.ITEM_SHOVEL_FLATTEN, 1f, 0.8f);
        fx.dig(player, site, done / (double) Math.max(total, 1));
        var _ = kit.tasks().later(10, () -> dig(player, data, site, start, total, done + 10));
    }

    private void claim(Player player, MapData data, Location site) {
        UUID uuid = player.getUniqueId();
        TreasureTable table = table();
        Optional<TreasureTable.Tier> tier = table.tier(data.tier(), data.region());
        if (tier.isEmpty()) {
            digging.remove(uuid);
            barrels.finish(data.uid(), false);
            kit.send(player, "world.treasure.failed");
            return;
        }
        TreasureTable.Roll roll =
                table.roll(tier.get(), data.region(), ThreadLocalRandom.current());
        int season = kit.season();
        String ref = data.uid().toString();
        SqlConsumer insert =
                c -> {
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "INSERT INTO treasure_claim (map_uid, uuid, season, region_id, site_id, tier, gold) VALUES (?, ?, ?, ?, ?, ?, ?)")) {
                        ps.setObject(1, data.uid());
                        ps.setObject(2, uuid);
                        ps.setInt(3, season);
                        ps.setString(4, data.region().toString());
                        ps.setString(5, data.site());
                        ps.setString(6, data.tier());
                        ps.setLong(7, roll.gold());
                        ps.executeUpdate();
                    } catch (SQLIntegrityConstraintViolationException e) {
                        throw new wiki.creeper.harbor.common.ledger.LedgerException(
                                LedgerError.DUPLICATE, "이미 수령한 지도");
                    }
                };
        // With 0 gold there is no ledger entry, so atomic() cannot be used (an empty list throws).
        // Write only the claim record
        CompletableFuture<Result<List<Long>, LedgerError>> work =
                roll.gold() > 0
                        ? kit.api()
                                .currency()
                                .atomic(
                                        List.of(
                                                new LedgerEntry(
                                                        uuid,
                                                        Currency.GOLD,
                                                        roll.gold(),
                                                        LedgerReason.TREASURE,
                                                        ref)),
                                        insert)
                        : kit.api()
                                .database()
                                .asyncVoid(insert)
                                .handleAsync(
                                        (v, e) -> {
                                            if (e == null) {
                                                return Result.<List<Long>, LedgerError>ok(
                                                        List.of());
                                            }
                                            Throwable cause =
                                                    e.getCause() == null ? e : e.getCause();
                                            return Result.<List<Long>, LedgerError>err(
                                                    cause
                                                                    instanceof
                                                                    wiki.creeper.harbor.common
                                                                                    .ledger
                                                                                    .LedgerException
                                                                            le
                                                            ? le.error()
                                                            : LedgerError.DATABASE);
                                        },
                                        kit.tasks().main());
        var _ = work.thenAccept(result -> finish(player, data, site, roll, result));
    }

    private void finish(
            Player player,
            MapData data,
            Location site,
            TreasureTable.Roll roll,
            Result<List<Long>, LedgerError> result) {
        digging.remove(player.getUniqueId());
        boolean duplicate =
                result instanceof Result.Err<List<Long>, LedgerError>(LedgerError error)
                        && error == LedgerError.DUPLICATE;
        boolean floating = data.site().equals("floating_barrel");
        if (floating) barrels.finish(data.uid(), result.isOk() || duplicate);
        if (!player.isOnline() || kit.api().players().frozen(player.getUniqueId())) {
            // The claim record is committed, but the player left or is moving servers in the
            // meantime: item
            // rewards are sent by mail (gold was already paid). The map stays in the inventory, but
            // using
            // it again is treated as an already claimed map
            if (result.isOk()) {
                mailRewards(player.getUniqueId(), data, roll);
                kit.api()
                        .mail()
                        .ifPresent(
                                mail -> {
                                    var _ =
                                            mail.sendItem(
                                                    player.getUniqueId(),
                                                    salvage(floating),
                                                    "treasure",
                                                    "salvage:" + data.uid());
                                });
            }
            return;
        }
        if (!result.isOk() && !duplicate) {
            kit.send(player, "world.treasure.failed");
            return;
        }
        if (!floating) removeMap(player, data.uid());
        if (duplicate) {
            kit.send(player, "world.treasure.already");
            return;
        }
        kit.give(player, salvage(floating));
        for (Map.Entry<ItemId, Integer> e : roll.items().entrySet()) {
            kit.createItem(e.getKey().id(), e.getValue())
                    .ifPresent(stack -> kit.give(player, stack));
        }
        // The claim record is committed: save the inventory, now without the map and with the
        // rewards,
        // soon too (with gold it is also saved by the currency event)
        kit.api().players().saveSoon(player.getUniqueId());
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
    }

    /**
     * Mails treasure item rewards to someone who is not online (the reference ID is the same per
     * map, so calling it again sends only once).
     */
    private static ItemStack salvage(boolean floating) {
        return ItemStack.of(
                floating ? org.bukkit.Material.OAK_PLANKS : org.bukkit.Material.IRON_NUGGET, 3);
    }

    private void mailRewards(UUID uuid, MapData data, TreasureTable.Roll roll) {
        Optional<MailService> mail = kit.api().mail();
        int i = 0;
        for (Map.Entry<ItemId, Integer> e : roll.items().entrySet()) {
            Optional<ItemStack> stack = kit.createItem(e.getKey().id(), e.getValue());
            if (stack.isEmpty()) {
                continue;
            }
            String ref = "treasure:" + data.uid() + ":" + i++;
            if (mail.isEmpty()) {
                kit.log().error("우편함이 없어 보물 보상을 줄 수 없습니다 (관리자 복구 필요): {} {}", uuid, stack.get());
                continue;
            }
            var _ =
                    mail.get()
                            .sendItem(uuid, stack.get(), "treasure", ref)
                            .exceptionally(
                                    ex -> {
                                        kit.log()
                                                .error(
                                                        "보물 보상 우편 실패 (관리자 복구 필요): {} {}",
                                                        uuid,
                                                        ref,
                                                        ex);
                                        return null;
                                    });
        }
    }

    private void removeMap(Player player, UUID uid) {
        ItemStack[] contents = player.getInventory().getContents();
        for (int i = 0; i < contents.length; i++) {
            Optional<MapData> d = read(contents[i]);
            if (d.isPresent() && d.get().uid().equals(uid)) {
                ItemStack stack = contents[i];
                if (stack != null) {
                    stack.setAmount(stack.getAmount() - 1);
                    player.getInventory().setItem(i, stack.getAmount() <= 0 ? null : stack);
                }
                return;
            }
        }
    }
}
