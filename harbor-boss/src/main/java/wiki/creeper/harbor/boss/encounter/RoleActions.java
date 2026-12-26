package wiki.creeper.harbor.boss.encounter;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.boss.api.BossRole;
import wiki.creeper.harbor.boss.api.EncounterState;
import wiki.creeper.harbor.boss.logic.Fight;
import wiki.creeper.harbor.boss.logic.Qte;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.ItemId;
import wiki.creeper.harbor.common.rig.Vec3;

/**
 * A big moment for every role (proposed): the mechanic loads and fires the deck harpoon gun, the
 * quartermaster throws bait that draws the next aimed attack, and the captain turns the ship
 * broadside so harpoons hit harder. Anchors hoisting and the harpooner's snipe live in {@link
 * HarpoonCombat}. Main thread only.
 */
final class RoleActions {

    /** Default gun spots when the deck names none: bow corners (relative to the slot center). */
    private static final List<Vec3> DEFAULT_GUNS = List.of(new Vec3(-3, 1, -3), new Vec3(3, 1, -3));

    private static final class Gun {
        final Interaction box;
        final ItemDisplay look;
        @Nullable UUID loader;
        long loadUntil = -1;
        boolean loaded;
        long readyAt;

        Gun(Interaction box, ItemDisplay look) {
            this.box = box;
            this.look = look;
        }
    }

    private final Encounter e;
    private final List<Gun> guns = new ArrayList<>();
    private @Nullable Location lure;
    private @Nullable ItemDisplay lureLook;
    private long lureUntil = -1;
    private long broadsideUntil = -1;
    private long broadsideReady;
    private int broadsideSide;

    RoleActions(Encounter e) {
        this.e = e;
    }

    // ------------------------------------------------------------------ Spawn and removal

    void spawn() {
        if (e.def.isWorld()) {
            return;
        }
        List<Vec3> spots = e.def.arena().deck().gun();
        if (spots.isEmpty()) {
            spots = DEFAULT_GUNS;
        }
        for (int i = 0; i < spots.size(); i++) {
            Vec3 local = spots.get(i);
            Location at = e.deck(local);
            Interaction box =
                    e.world.spawn(
                            at,
                            Interaction.class,
                            x -> {
                                x.setPersistent(false);
                                x.setVisibleByDefault(false);
                                x.setInteractionWidth(1.0f);
                                x.setInteractionHeight(1.0f);
                                x.setResponsive(true);
                            });
            ItemDisplay look =
                    e.world.spawn(
                            at.clone().add(0, 0.55, 0),
                            ItemDisplay.class,
                            d -> {
                                d.setPersistent(false);
                                d.setVisibleByDefault(false);
                                d.setItemStack(new ItemStack(Material.CROSSBOW));
                                d.setTransformation(
                                        new Transformation(
                                                new Vector3f(),
                                                new AxisAngle4f(),
                                                new Vector3f(1.4f, 1.4f, 1.4f),
                                                new AxisAngle4f()));
                            });
            for (Player p : e.onlinePlayers()) {
                p.showEntity(e.mgr.plugin(), box);
                p.showEntity(e.mgr.plugin(), look);
            }
            e.mgr.bindClick(box, e, Encounter.ClickKind.GUN, i);
            e.ship.carry(box, at);
            e.ship.carry(look, at.clone().add(0, 0.55, 0));
            guns.add(new Gun(box, look));
        }
    }

    void show(Player p) {
        for (Gun g : guns) {
            p.showEntity(e.mgr.plugin(), g.box);
            p.showEntity(e.mgr.plugin(), g.look);
        }
        ItemDisplay l = lureLook;
        if (l != null) {
            p.showEntity(e.mgr.plugin(), l);
        }
    }

    void remove() {
        for (Gun g : guns) {
            e.mgr.unbindClick(g.box);
            g.box.remove();
            g.look.remove();
        }
        guns.clear();
        dropLure();
    }

    // ------------------------------------------------------------------ Tick

    void tick(long now) {
        for (Gun g : guns) {
            UUID loader = g.loader;
            if (loader == null) {
                continue;
            }
            Player p = Bukkit.getPlayer(loader);
            Member m = e.members.get(loader);
            double range = e.bb.tuning().gunRange();
            if (p == null
                    || m == null
                    || !m.canAct(now)
                    || !p.getWorld().equals(g.box.getWorld())
                    || BossItems.loc(p).distanceSquared(BossItems.loc(g.box)) > range * range) {
                g.loader = null;
                g.loadUntil = -1;
                if (p != null) {
                    e.mgr.api().ui().actionBar(p, e.msg("boss.gun.load_broken"));
                }
                continue;
            }
            if (now >= g.loadUntil) {
                g.loader = null;
                g.loaded = true;
                vanilla(BossItems.loc(g.box), org.bukkit.Sound.ITEM_CROSSBOW_LOADING_END);
                e.mgr.api().ui().actionBar(p, e.msg("boss.gun.loaded"));
            } else if ((g.loadUntil - now) % 5 == 0) {
                int total = e.bb.tuning().gunLoadTicks();
                int done = (int) (total - (g.loadUntil - now));
                e.mgr.api()
                        .ui()
                        .actionBar(
                                p,
                                e.msg(
                                        "boss.gun.loading",
                                        Placeholder.unparsed(
                                                "percent",
                                                String.valueOf(100 * done / Math.max(1, total)))));
            }
        }
        if (lureUntil >= 0 && now >= lureUntil) {
            dropLure();
        }
        Location l = lure;
        if (l != null && now % 4 == 0) {
            l.getWorld().spawnParticle(Particle.BUBBLE_POP, l, 4, 0.3, 0.1, 0.3, 0.01);
        }
        if (broadsideUntil >= 0 && now >= broadsideUntil) {
            broadsideUntil = -1;
            if (e.def.arena().moving()) {
                e.ship.turn(-broadsideSide * 20.0, 20);
            }
            e.broadcast("boss.roles.broadside_end");
        }
    }

    // ------------------------------------------------------------------ Harpoon gun (mechanic)

    void gunClick(Player p, Member m, int index) {
        if (index < 0 || index >= guns.size()) {
            return;
        }
        Gun g = guns.get(index);
        long now = e.mgr.now();
        EncounterState s = e.fight.state();
        if (s != EncounterState.HOOK && s != EncounterState.COUNTER) {
            e.send(m.uuid, "boss.gun.not_now");
            return;
        }
        boolean mechanicHere =
                e.members.values().stream()
                        .anyMatch(o -> o.present() && o.role == BossRole.MECHANIC);
        if (m.role != BossRole.MECHANIC && mechanicHere) {
            e.send(m.uuid, "boss.gun.mechanic_only");
            return;
        }
        if (g.loaded) {
            fire(m, g, now);
            return;
        }
        if (g.loader != null) {
            e.send(m.uuid, "boss.gun.busy");
            return;
        }
        if (now < g.readyAt) {
            e.send(
                    m.uuid,
                    "boss.gun.cooldown",
                    Placeholder.unparsed("seconds", String.valueOf((g.readyAt - now + 19) / 20)));
            return;
        }
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (!e.mgr.items().isRepairKit(hand)) {
            e.send(m.uuid, "boss.gun.need_kit");
            return;
        }
        hand.setAmount(hand.getAmount() - 1);
        p.getInventory().setItemInMainHand(hand.getAmount() <= 0 ? null : hand);
        g.loader = m.uuid;
        g.loadUntil = now + e.bb.tuning().gunLoadTicks();
        vanilla(BossItems.loc(g.box), org.bukkit.Sound.ITEM_CROSSBOW_LOADING_START);
        m.activity(now);
    }

    private void fire(Member m, Gun g, long now) {
        var t = e.bb.tuning();
        g.loaded = false;
        g.readyAt = now + t.gunCooldownTicks();
        Location from = BossItems.loc(g.look);
        Location to = e.bossRig.location().add(0, 0.5, 0);
        trail(from, to);
        vanilla(from, org.bukkit.Sound.ITEM_CROSSBOW_SHOOT);
        double amount = e.fight.maxHp() * t.gunDamage();
        if (e.combat.weakExposed()) {
            amount *= 2;
        }
        List<Fight.Transition> out = new ArrayList<>();
        double dealt;
        if (e.fight.state() == EncounterState.HOOK) {
            dealt = e.fight.chip(amount, t.hookHpFloor());
            e.fight.assistHook(0.15, out);
        } else {
            dealt = e.fight.damage(amount, out);
            e.combat.addPosture(t.postureGun(), now);
        }
        m.damage += dealt;
        m.activity(now);
        e.fx.hud.hit(m.uuid, dealt);
        e.fx.feedback.bigImpact(to, 0.8);
        e.broadcast(
                "boss.gun.fired",
                Placeholder.unparsed("player", m.name),
                Placeholder.unparsed("damage", String.valueOf(Math.round(dealt))));
        e.handle(out);
    }

    static void vanilla(Location at, org.bukkit.Sound sound) {
        at.getWorld().playSound(at, sound, 1.0f, 1.0f);
    }

    private void trail(Location from, Location to) {
        Vector d = to.toVector().subtract(from.toVector());
        double len = d.length();
        if (len < 1e-3) {
            return;
        }
        d.multiply(1 / len);
        for (double s = 0; s < len; s += 0.5) {
            Location at = from.clone().add(d.clone().multiply(s));
            from.getWorld().spawnParticle(Particle.CRIT, at, 2, 0.02, 0.02, 0.02, 0);
        }
    }

    // ------------------------------------------------------------------ Bait (quartermaster)

    /** Whether this item is the lure bait. */
    boolean isLureItem(ItemId id) {
        return id.id().equals(HarborId.parse(e.bb.tuning().lureItem()));
    }

    /** Right-click with the bait: throws it where the player looks. */
    boolean throwLure(Player p) {
        Member m = e.members.get(p.getUniqueId());
        long now = e.mgr.now();
        if (m == null
                || e.fight.state() != EncounterState.COUNTER
                || !m.canAct(now)
                || !e.inArena(BossItems.loc(p))) {
            return false;
        }
        boolean qmHere =
                e.members.values().stream()
                        .anyMatch(o -> o.present() && o.role == BossRole.QUARTERMASTER);
        if (m.role != BossRole.QUARTERMASTER && qmHere) {
            e.send(m.uuid, "boss.lure.quartermaster_only");
            return true;
        }
        if (now < m.actionReadyAt) {
            e.send(
                    m.uuid,
                    "boss.lure.cooldown",
                    Placeholder.unparsed(
                            "seconds", String.valueOf((m.actionReadyAt - now + 19) / 20)));
            return true;
        }
        var t = e.bb.tuning();
        Location eye = p.getEyeLocation();
        RayTraceResult hit = p.rayTraceBlocks(t.lureRange());
        Location at =
                hit != null
                        ? hit.getHitPosition().toLocation(p.getWorld())
                        : eye.clone().add(eye.getDirection().multiply(t.lureRange()));
        at.setY(e.deckSpawn().getY());
        if (!e.inArena(at)) {
            e.send(m.uuid, "boss.lure.too_far");
            return true;
        }
        ItemStack hand = p.getInventory().getItemInMainHand();
        hand.setAmount(hand.getAmount() - 1);
        p.getInventory().setItemInMainHand(hand.getAmount() <= 0 ? null : hand);
        dropLure();
        lure = at;
        lureUntil = now + t.lureTicks();
        m.actionReadyAt = now + t.lureCooldownTicks();
        m.activity(now);
        ItemStack look = hand.clone();
        look.setAmount(1);
        lureLook =
                e.world.spawn(
                        at.clone().add(0, 0.3, 0),
                        ItemDisplay.class,
                        d -> {
                            d.setPersistent(false);
                            d.setVisibleByDefault(false);
                            d.setItemStack(look);
                        });
        ItemDisplay l = lureLook;
        if (l != null) {
            for (Player v : e.onlinePlayers()) {
                v.showEntity(e.mgr.plugin(), l);
            }
        }
        vanilla(at, org.bukkit.Sound.ENTITY_FISHING_BOBBER_SPLASH);
        e.broadcast("boss.lure.thrown", Placeholder.unparsed("player", m.name));
        return true;
    }

    /** The next aimed attack goes for the bait instead of a player (null when there is none). */
    @Nullable Location takeLure(long now) {
        Location l = lure;
        if (l == null || now >= lureUntil) {
            return null;
        }
        Location out = l.clone();
        dropLure();
        e.broadcast("boss.lure.taken");
        return out;
    }

    private void dropLure() {
        lure = null;
        lureUntil = -1;
        ItemDisplay l = lureLook;
        lureLook = null;
        if (l != null) {
            l.remove();
        }
    }

    // ------------------------------------------------------------------ Broadside (captain)

    /** The captain at the helm steers with no charge coming: turn the ship broadside. */
    void steer(Player p, Member m, Set<Qte.Key> pressed) {
        long now = e.mgr.now();
        if (e.fight.state() != EncounterState.COUNTER || e.patterns.chargeUp()) {
            return;
        }
        int side = pressed.contains(Qte.Key.LEFT) ? -1 : pressed.contains(Qte.Key.RIGHT) ? 1 : 0;
        if (side == 0 || broadsideUntil >= 0) {
            return;
        }
        if (now < broadsideReady) {
            e.mgr.api()
                    .ui()
                    .actionBar(
                            p,
                            e.msg(
                                    "boss.roles.broadside_cooldown",
                                    Placeholder.unparsed(
                                            "seconds",
                                            String.valueOf((broadsideReady - now + 19) / 20))));
            return;
        }
        var t = e.bb.tuning();
        broadsideUntil = now + t.broadsideTicks();
        broadsideReady = now + t.broadsideCooldownTicks();
        broadsideSide = side;
        m.evasion += 0.5;
        m.activity(now);
        if (e.def.arena().moving()) {
            e.ship.turn(side * 20.0, 20);
        }
        e.broadcast(
                "boss.roles.broadside",
                Placeholder.unparsed("player", m.name),
                Placeholder.unparsed(
                        "percent", String.valueOf(Math.round((t.broadsideMult() - 1) * 100))));
    }

    /** Harpoon damage multiplier from role actions (broadside). */
    double damageMult() {
        return broadsideUntil >= 0 ? e.bb.tuning().broadsideMult() : 1.0;
    }
}
