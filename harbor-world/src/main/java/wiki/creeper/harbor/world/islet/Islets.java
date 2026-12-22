package wiki.creeper.harbor.world.islet;

import io.papermc.paper.command.brigadier.Commands;
import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.id.*;
import wiki.creeper.harbor.core.api.*;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.api.*;
import wiki.creeper.harbor.world.bridge.SeasonBridge;
import wiki.creeper.harbor.world.chart.VoyageGuide;
import wiki.creeper.harbor.world.region.RegionManager;

/** Player-side interactions share one main-thread view of the four expiring islands. */
public final class Islets implements IsletService, Listener {
    final WorldKit kit;
    final RegionManager regions;
    final Archipelago sea;
    private final Notebook notebook;
    private final Map<UUID, Long> warnings = new HashMap<>();
    private final ShipService ships;

    public Islets(
            ModuleContext ctx,
            WorldKit kit,
            RegionManager regions,
            ShipService ships,
            VoyageGuide guide) {
        this.kit = kit;
        this.regions = regions;
        this.ships = ships;
        ctx.playerComponent(Logbook.DATA);
        sea = new Archipelago(kit, ships, this::evacuate, this::announce);
        notebook = new Notebook(this, guide);
        ctx.listen(this);
        ctx.listen(sea);
        ctx.listen(new IslandProtection(sea));
        ctx.listen(new IslandFishing(this));
        var _ = kit.tasks().timer(40, 20, this::tick);
    }

    public void register(Commands commands) {
        commands.register(
                Commands.literal("무인도")
                        .executes(
                                c -> {
                                    if (c.getSource().getExecutor() instanceof Player p
                                            && p.hasPermission("harbor.world.chart")) open(p);
                                    return 1;
                                })
                        .then(
                                Commands.literal("상태")
                                        .requires(
                                                s ->
                                                        s.getSender()
                                                                .hasPermission(
                                                                        "harbor.admin.world.event"))
                                        .executes(
                                                c -> {
                                                    return status(c.getSource().getSender(), false);
                                                }))
                        .then(
                                Commands.literal("점검")
                                        .requires(
                                                s ->
                                                        s.getSender()
                                                                .hasPermission(
                                                                        "harbor.admin.world.event"))
                                        .executes(c -> status(c.getSource().getSender(), true)))
                        .build());
    }

    private int status(org.bukkit.command.CommandSender sender, boolean audit) {
        var list = sea.active();
        var msg = kit.api().messages();
        msg.send(
                sender,
                "islet.status",
                Placeholder.unparsed("count", Integer.toString(list.size())));
        for (var a : list) {
            msg.send(
                    sender,
                    "islet.check",
                    Placeholder.component("name", name(a)),
                    Placeholder.unparsed("area", a.area()),
                    Placeholder.unparsed("point", a.x() + ", " + a.z()),
                    Placeholder.unparsed("sites", Integer.toString(sea.plan(a).nodes.size())),
                    Placeholder.unparsed(
                            "minutes", Integer.toString(a.minutes(System.currentTimeMillis()))));
            if (audit)
                sea.verify(
                        a,
                        ok ->
                                msg.send(
                                        sender,
                                        switch (ok) {
                                            case MATCH -> "islet.ok";
                                            case CHANGED -> "islet.failed";
                                            case LOADING -> "islet.unavailable";
                                            case EXPIRED -> "islet.gone";
                                        },
                                        Placeholder.component("name", name(a))));
        }
        return 1;
    }

    @Override
    public void open(Player p) {
        if (ready(p)) notebook.show(p, null);
    }

    int setting(String name, int fallback) {
        return kit.balance().b().integer("islet." + name, fallback);
    }

    boolean ready(Player p) {
        return p.isOnline()
                && !p.isDead()
                && p.getGameMode() != GameMode.SPECTATOR
                && kit.api().players().get(p.getUniqueId()).isPresent()
                && !kit.api().players().frozen(p.getUniqueId());
    }

    Logbook book(Player p) {
        return kit.api().players().get(p).get(Logbook.DATA);
    }

    void save(Player p, Logbook data) {
        var hp = kit.api().players().get(p);
        hp.set(Logbook.DATA, data);
        kit.api().players().saveSoon(p.getUniqueId());
    }

    static ItemId item(String key) {
        return ItemId.parse(
                switch (key) {
                    case "moon" -> "item/bait/moon";
                    case "rod" -> "item/rod/islet";
                    default -> "item/islet/" + key;
                });
    }

    boolean has(Player p, String tool) {
        return kit.hasItem(p, item(tool));
    }

    Component name(Island a) {
        return kit.api().messages().get("islet.theme." + a.theme().key());
    }

    void title(Player p, String id) {
        if (Bukkit.getPluginManager().isPluginEnabled("Harbor-Season"))
            SeasonBridge.grantExplorer(p.getUniqueId(), id);
    }

    private void announce(Island a) {
        for (Player p : Bukkit.getOnlinePlayers())
            if (ready(p) && allowed(p, a))
                kit.send(p, "islet.rumor", Placeholder.component("area", notebook.area(a)));
    }

    boolean allowed(Player p, Island a) {
        return kit.index()
                .get(a.region())
                .filter(e -> regions.status(p, e, true).allowed())
                .isPresent();
    }

    private void tick() {
        sea.tick();
        var active = sea.active();
        long now = System.currentTimeMillis();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!ready(p)) continue;
            Location at = WorldKit.loc(p);
            if (at.getY() < 24 || at.getY() > 48) continue;
            for (Island a : active) {
                if (!a.world().equals(p.getWorld().getUID())
                        || !a.near(at.getX(), at.getZ(), 110)
                        || !allowed(p, a)) continue;
                int minutes = a.minutes(now);
                boolean close =
                        a.near(
                                at.getX(),
                                at.getZ(),
                                has(p, "scope")
                                        ? setting("scope_radius", 48)
                                        : setting("discover_radius", 25));
                if (!book(p).has(a, Logbook.DISCOVER) && close) discover(p, a);
                if (minutes <= setting("warning_minutes", 5)) {
                    long key = a.seed() ^ minutes;
                    if (!Objects.equals(warnings.put(p.getUniqueId(), key), key))
                        kit.send(
                                p,
                                "islet.warning",
                                Placeholder.component("name", name(a)),
                                Placeholder.unparsed("minutes", String.valueOf(minutes)));
                }
                p.spawnParticle(
                        Particle.CAMPFIRE_COSY_SMOKE,
                        a.x() + .5,
                        41,
                        a.z() + .5,
                        5,
                        .3,
                        1,
                        .3,
                        .035);
                if (close) {
                    var data = book(p);
                    var nodes = sea.plan(a).nodes;
                    for (int n = 0; n < nodes.size(); n++) {
                        if (data.has(a, n)) continue;
                        var cell = nodes.get(n);
                        p.spawnParticle(
                                Particle.END_ROD,
                                a.x() + cell.x() + .5,
                                IslandPlan.SEA + cell.y() + 1.25,
                                a.z() + cell.z() + .5,
                                4,
                                .18,
                                .1,
                                .18,
                                .008);
                    }
                }
            }
        }
    }

    void discover(Player p, Island a) {
        var data = book(p);
        if (data.has(a, Logbook.DISCOVER) || !sea.current(a)) return;
        boolean first = sea.discover(a, p.getName());
        data = data.claim(a, Logbook.DISCOVER).add("visit/" + a.theme().key(), 1);
        if (first) {
            data = data.claim(a, Logbook.FINDER).add("first", 1);
            title(p, "islet_scout");
        }
        save(p, data);
        if (data.count("visit/" + a.theme().key()) == 1
                && Arrays.stream(IsletTheme.values())
                        .allMatch(t -> book(p).count("visit/" + t.key()) > 0))
            title(p, "islet_atlas");
        kit.send(
                p,
                first ? "islet.first" : "islet.discovered",
                Placeholder.component("name", name(a)));
        p.playSound(p, Sound.ENTITY_PLAYER_LEVELUP, .5f, 1.4f);
    }

    @EventHandler
    public void quit(PlayerQuitEvent e) {
        warnings.remove(e.getPlayer().getUniqueId());
    }

    private void evacuate(Island a) {
        for (Player p : Bukkit.getOnlinePlayers()) {
            var at = WorldKit.loc(p);
            if (kit.api().players().frozen(p.getUniqueId())
                    || !p.getWorld().getUID().equals(a.world())
                    || !a.near(at.getX(), at.getZ(), 14)
                    || at.getY() < 28
                    || at.getY() > 45
                    || p.isDead()) continue;
            if (ships.aboard(p).isPresent() && at.getY() <= 29.5) continue;
            if (p.isInsideVehicle()) p.leaveVehicle();
            // A surveyed strip of open water within the same four loaded chunks and the same
            // region.
            for (int d : new int[] {15, -15}) {
                var b = p.getWorld().getBlockAt(a.x() + d, IslandPlan.SEA, a.z());
                if (!IslandTerrain.base(b)
                        || !b.getRelative(0, 1, 0).isEmpty()
                        || !b.getRelative(0, 2, 0).isEmpty()) continue;
                if (p.teleport(b.getLocation().add(.5, 1, .5))) break;
            }
            p.setFallDistance(0);
            p.setRemainingAir(p.getMaximumAir());
            p.addPotionEffect(
                    new org.bukkit.potion.PotionEffect(
                            org.bukkit.potion.PotionEffectType.WATER_BREATHING,
                            600,
                            0,
                            false,
                            false));
            kit.send(p, "islet.safe");
        }
    }

    @Override
    public List<Mark> marks(Player p, RegionId region) {
        if (!ready(p)) return List.of();
        return sea.active().stream()
                .filter(a -> a.region().equals(region))
                .map(a -> mark(p, a))
                .toList();
    }

    Mark mark(Player p, Island a) {
        boolean seen = book(p).has(a, Logbook.DISCOVER);
        int offset = seen ? 0 : has(p, "compass") ? 3 : 10;
        return new Mark(
                a.x() + ((a.seed() & 1) == 0 ? offset : -offset),
                a.z() + ((a.seed() & 2) == 0 ? offset : -offset),
                seen);
    }

    private record Site(Island island, int index) {}

    private @Nullable Site site(Block block) {
        for (Island a : sea.active()) {
            if (!block.getWorld().getUID().equals(a.world())
                    || !a.theme().node.equals(block.getType().name())) continue;
            int index =
                    sea.plan(a)
                            .nodes
                            .indexOf(
                                    new IslandPlan.Cell(
                                            block.getX() - a.x(),
                                            block.getY() - IslandPlan.SEA,
                                            block.getZ() - a.z()));
            if (index >= 0) return new Site(a, index);
        }
        return null;
    }

    @Override
    public boolean contains(Block b) {
        return site(b) != null;
    }

    @Override
    public boolean canGather(Player p, Block b) {
        Site s = site(b);
        if (s == null
                || !ready(p)
                || !b.getWorld().equals(p.getWorld())
                || b.getLocation().add(.5, .5, .5).distanceSquared(WorldKit.loc(p)) > 36
                || !allowed(p, s.island)) return false;
        if (book(p).has(s.island, s.index)) {
            kit.send(p, "islet.taken");
            return false;
        }
        var rake = GatheringDrops.RAKE;
        if (!kit.itemId(p.getInventory().getItemInMainHand()).filter(rake::equals).isPresent()) {
            kit.send(p, "islet.rake");
            return false;
        }
        return StarterTools.ready(kit.api(), p, rake);
    }

    @Override
    public Optional<ItemStack> harvest(Player p, Block b) {
        if (!canGather(p, b)) return Optional.empty();
        Site s = site(b);
        if (s == null) return Optional.empty();
        var a = s.island;
        discover(p, a);
        var data = book(p);
        var key = (s.index & 1) == 0 ? a.theme().first : a.theme().second;
        boolean bonus = data.has(a, Logbook.FINDER) && !data.has(a, Logbook.FIRST);
        int count = 1 + (bonus ? 1 : 0) + (has(p, "rake") ? 1 : 0) + (has(p, "charm") ? 1 : 0);
        var stack = give(p, key, count);
        if (stack.isEmpty()) return stack;
        if (bonus) data = data.claim(a, Logbook.FIRST);
        StarterTools.wear(kit.api(), p, GatheringDrops.RAKE);
        save(p, data.claim(a, s.index).add(key, count));
        return stack;
    }

    Optional<ItemStack> give(Player p, String key, int count) {
        var stack = kit.createItem(item(key).id(), count);
        if (stack.isEmpty()) {
            kit.send(p, "islet.unavailable");
            return stack;
        }
        var item = stack.get();
        int room = 0;
        for (var s : p.getInventory().getStorageContents()) {
            if (s == null || s.isEmpty()) room += item.getMaxStackSize();
            else if (s.isSimilar(item)) room += s.getMaxStackSize() - s.getAmount();
        }
        if (room < count) {
            kit.send(p, "gather.full");
            return Optional.empty();
        }
        if (!ItemReceipt.insert(kit.api().messages(), p, item.clone()).isEmpty())
            return Optional.empty();
        return stack;
    }
}
