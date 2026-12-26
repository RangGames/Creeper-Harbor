package wiki.creeper.harbor.boss.dungeon;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.PufferFish;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import wiki.creeper.harbor.boss.content.DungeonDef;
import wiki.creeper.harbor.boss.dungeon.DungeonWorld.PlacedRoom;
import wiki.creeper.harbor.boss.logic.DungeonPlan;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.gui.MenuIcons;

/**
 * Random-dungeon parts of a run (proposed): the branch choice (the party leader picks one of two
 * rooms in a chest menu: the question in the middle of the top row, the two rooms on either side of
 * the middle row, nothing else; the chosen room and the fixed rooms after it are placed then, and
 * the cleared room's gate opens), bonus chests of chest rooms in the middle (they add the room's
 * bonus to the clear reward) and the effects of the day's affixes that act over time (darkness
 * pulses, jellyfish hazards). Main thread only.
 */
final class DungeonPaths {

    /** Seconds to choose a branch before one is picked at random. */
    static final int CHOOSE_SECONDS = 30;

    private static final int JELLYFISH_EVERY = 15;
    private static final int JELLYFISH_MAX = 4;

    private final DungeonManager mgr;
    private final Map<UUID, Menu> choices = new HashMap<>();

    DungeonPaths(DungeonManager mgr) {
        this.mgr = mgr;
    }

    // ------------------------------------------------------------------ branches

    private static DungeonPlan.@org.jspecify.annotations.Nullable Branch nextBranch(
            DungeonRun run) {
        int next = run.room + 1;
        if (next >= run.plan.size() || run.rooms.size() > next) {
            return null;
        }
        return run.plan.get(next) instanceof DungeonPlan.Branch b ? b : null;
    }

    /**
     * After a room in the middle is cleared: if the next position is a branch, starts the choice.
     *
     * @return true while the gate has to wait for the choice
     */
    boolean afterClear(DungeonRun run) {
        DungeonPlan.Branch branch = nextBranch(run);
        if (branch == null) {
            return false;
        }
        run.choosing = true;
        run.chooseLeft = CHOOSE_SECONDS;
        mgr.broadcast(
                run,
                "dungeon.branch.open",
                Placeholder.parsed("first", branch.first().name()),
                Placeholder.parsed("second", branch.second().name()),
                Placeholder.unparsed("seconds", String.valueOf(CHOOSE_SECONDS)));
        Player chooser = chooser(run);
        if (chooser != null) {
            open(chooser, run);
        }
        return true;
    }

    /** Party leader if present in the dungeon, else the first member there. */
    private static @org.jspecify.annotations.Nullable Player chooser(DungeonRun run) {
        List<Player> players = run.players();
        for (Player p : players) {
            if (p.getUniqueId().equals(run.leader)) {
                return p;
            }
        }
        return players.isEmpty() ? null : players.getFirst();
    }

    /** /던전 갈림길: (re)opens the choice for the chooser, or shows it read-only to others. */
    void open(Player player, DungeonRun run) {
        DungeonPlan.Branch branch = nextBranch(run);
        if (!run.choosing || branch == null) {
            mgr.messages().send(player, "dungeon.branch.none");
            return;
        }
        Player chooser = chooser(run);
        boolean canChoose = chooser != null && chooser.getUniqueId().equals(player.getUniqueId());
        var msg = mgr.messages();
        Menu menu =
                new Menu(
                        msg.get(
                                "dungeon.branch.title",
                                Placeholder.unparsed("seconds", String.valueOf(run.chooseLeft))),
                        3);
        // A vote the server opens for the whole party: no menu to go back to
        menu.band(0).band(2).detached();
        List<DungeonDef.Room> options = branch.options();
        int[] slots = {11, 15};
        for (int i = 0; i < options.size(); i++) {
            DungeonDef.Room room = options.get(i);
            List<Component> lore = new ArrayList<>();
            if (!room.tip().isEmpty()) {
                lore.add(MiniMessage.miniMessage().deserialize("<gray>" + room.tip()));
            }
            lore.add(msg.get("dungeon.objective." + room.objective().key()));
            if (room.bonus() > 0) {
                lore.add(
                        msg.get(
                                "dungeon.branch.bonus",
                                Placeholder.unparsed(
                                        "percent",
                                        String.valueOf(Math.round(room.bonus() * 100)))));
            }
            lore.add(Component.empty());
            lore.add(msg.get(canChoose ? "dungeon.branch.click" : "dungeon.branch.wait"));
            int index = i;
            menu.button(
                    slots[i],
                    MenuIcons.of(
                            icon(room), MiniMessage.miniMessage().deserialize(room.name()), lore),
                    canChoose
                            ? e ->
                                    menu.afterClick(
                                            player,
                                            () -> {
                                                if (player.equals(chooser(run))
                                                        && branch.equals(nextBranch(run))) {
                                                    choose(run, index, player.getName());
                                                } else {
                                                    closeChoice(run, player);
                                                }
                                            })
                            : null);
        }
        menu.button(
                4,
                MenuIcons.of(
                        Material.COMPASS,
                        msg.get("dungeon.branch.info"),
                        List.of(msg.get("dungeon.branch.info_tip"))),
                null);
        choices.put(player.getUniqueId(), menu);
        menu.open(player);
    }

    void closeChoice(DungeonRun run, Player player) {
        if (!run.members.containsKey(player.getUniqueId())) {
            return;
        }
        Menu menu = choices.remove(player.getUniqueId());
        if (menu != null && menu.showing(player)) {
            player.closeInventory();
        }
    }

    void closeChoices(DungeonRun run) {
        run.choosing = false;
        for (Player player : run.players()) {
            closeChoice(run, player);
        }
        run.members.keySet().forEach(choices::remove);
    }

    private static Material icon(DungeonDef.Room room) {
        Material m = room.icon().isEmpty() ? null : Material.matchMaterial(room.icon());
        if (m != null && m.isItem()) {
            return m;
        }
        return switch (room.objective()) {
            case EXPLORE -> Material.COMPASS;
            case GLYPHS -> Material.CHISELED_STONE_BRICKS;
            case RINGS -> Material.HEART_OF_THE_SEA;
            case GUARDIANS -> Material.TRIDENT;
            case ELITE -> Material.PRISMARINE_SHARD;
            case TREASURE -> Material.CHEST;
            case BOSS -> Material.NAUTILUS_SHELL;
        };
    }

    /** Places the chosen room and the fixed rooms after it, then opens the cleared room's gate. */
    void choose(DungeonRun run, int index, String by) {
        DungeonPlan.Branch branch = nextBranch(run);
        if (!run.choosing || branch == null || run.state != DungeonRun.State.RUNNING) {
            return;
        }
        closeChoices(run);
        DungeonDef.Room chosen = branch.options().get(index);
        List<DungeonDef.Room> place = new ArrayList<>();
        place.add(chosen);
        for (int i = run.room + 2; i < run.plan.size(); i++) {
            if (!(run.plan.get(i) instanceof DungeonPlan.Fixed f)) {
                break;
            }
            place.add(f.room());
        }
        run.buildingBranch = true;
        var _ =
                mgr.world
                        .assembler
                        .place(
                                place,
                                run.world,
                                mgr.layout(),
                                run.cell,
                                DungeonWorld.nextX(run.rooms),
                                () -> run.state == DungeonRun.State.RUNNING && run.buildingBranch)
                        .whenCompleteAsync(
                                (rooms, err) -> {
                                    run.buildingBranch = false;
                                    if (run.state != DungeonRun.State.RUNNING) {
                                        if (rooms != null) mgr.world.assembler.release(rooms);
                                        return;
                                    }
                                    if (err != null || rooms == null) {
                                        mgr.log.error(
                                                "던전 갈림길 방 배치 실패 {}: {}",
                                                chosen.structure(),
                                                String.valueOf(err));
                                        mgr.abortRoom(run);
                                        return;
                                    }
                                    run.rooms.addAll(rooms);
                                    mgr.world.clearEntities(rooms);
                                    mgr.broadcast(
                                            run,
                                            "dungeon.branch.chosen",
                                            Placeholder.unparsed("player", by),
                                            Placeholder.parsed("room", chosen.name()));
                                    mgr.rooms.openGate(run, run.current());
                                },
                                mgr.tasks.main());
    }

    // ------------------------------------------------------------------ bonus chests

    /** A bonus chest in the middle of the run: adds the room's bonus once, then disappears. */
    void bonusChest(DungeonRun run, Player opener, Location chest) {
        Double bonus = run.claimBonus(chest);
        if (bonus == null) {
            return;
        }
        chest.getBlock().setType(Material.WATER, false);
        run.world.spawnParticle(Particle.GLOW, DungeonRooms.center(chest), 40, 0.6, 0.6, 0.6, 0);
        run.world.playSound(chest, Sound.ENTITY_PLAYER_LEVELUP, SoundCategory.BLOCKS, 1.5f, 1.3f);
        mgr.broadcast(
                run,
                "dungeon.room.bonus_opened",
                Placeholder.unparsed("player", opener.getName()),
                Placeholder.unparsed("percent", String.valueOf(Math.round(bonus * 100))),
                Placeholder.unparsed(
                        "total",
                        String.valueOf(
                                Math.round(
                                        (DungeonPlan.rewardMultiplier(run.affixes, run.bonus) - 1)
                                                * 100))));
    }

    // ------------------------------------------------------------------ announcements

    /** On arrival: how many rooms and branches the run has, and today's affixes. */
    void announce(DungeonRun run, Player p) {
        mgr.api
                .messages()
                .send(
                        p,
                        "dungeon.start.plan",
                        Placeholder.unparsed("rooms", String.valueOf(run.roomCount())),
                        Placeholder.unparsed(
                                "branches",
                                String.valueOf(
                                        run.plan.stream()
                                                .filter(
                                                        s ->
                                                                s
                                                                        instanceof
                                                                        wiki.creeper.harbor.boss
                                                                                .logic.DungeonPlan
                                                                                .Branch)
                                                .count())));
        for (DungeonDef.Affix a : run.affixes) {
            mgr.api
                    .messages()
                    .send(
                            p,
                            "dungeon.affix.line",
                            Placeholder.parsed("name", a.name()),
                            Placeholder.unparsed("tip", a.tip()),
                            Placeholder.unparsed(
                                    "reward", String.valueOf(Math.round(a.reward() * 100))));
        }
    }

    /** Today's affixes of the dungeon (for /던전 정보). */
    void affixLine(org.bukkit.command.CommandSender to, DungeonDef def) {
        List<DungeonDef.Affix> today =
                wiki.creeper.harbor.boss.logic.DungeonPlan.today(def, mgr.api.time().gameDay());
        if (today.isEmpty()) {
            return;
        }
        mgr.api.messages().send(to, "dungeon.affix.today");
        for (DungeonDef.Affix a : today) {
            mgr.api
                    .messages()
                    .send(
                            to,
                            "dungeon.affix.line",
                            Placeholder.parsed("name", a.name()),
                            Placeholder.unparsed("tip", a.tip()),
                            Placeholder.unparsed(
                                    "reward", String.valueOf(Math.round(a.reward() * 100))));
        }
    }

    // ------------------------------------------------------------------ per second

    void second(DungeonRun run) {
        if (run.choosing && --run.chooseLeft <= 0) {
            choose(
                    run,
                    run.random.nextInt(2),
                    net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
                            .plainText()
                            .serialize(mgr.messages().get("dungeon.branch.random")));
        } else if (run.choosing && run.chooseLeft % 10 == 0) {
            mgr.actionbar(
                    run,
                    "dungeon.branch.countdown",
                    Placeholder.unparsed("seconds", String.valueOf(run.chooseLeft)));
        }
        if (run.state != DungeonRun.State.RUNNING) {
            return;
        }
        if (run.affix("darkness")) {
            for (Player p : run.players()) {
                p.addPotionEffect(
                        new PotionEffect(PotionEffectType.DARKNESS, 60, 0, true, false, false));
            }
        }
        if (run.affix("jellyfish")) {
            jellyfish(run);
        }
    }

    /** jellyfish affix: a pufferfish drifts toward a random member now and then. */
    private void jellyfish(DungeonRun run) {
        run.hazards.removeIf(
                u -> {
                    Entity e = run.world.getEntity(u);
                    return e == null || !e.isValid() || e.isDead();
                });
        if (++run.hazardTimer < JELLYFISH_EVERY || run.hazards.size() >= JELLYFISH_MAX) {
            return;
        }
        run.hazardTimer = 0;
        List<Player> players = run.players();
        if (players.isEmpty()) {
            return;
        }
        Player target = players.get(run.random.nextInt(players.size()));
        PlacedRoom room = run.current();
        Location at =
                wiki.creeper.harbor.boss.encounter.BossItems.loc(target)
                        .add(run.random.nextInt(7) - 3, 1, run.random.nextInt(7) - 3);
        if (!room.box().contains(at.toVector()) || !at.getBlock().isLiquid()) {
            return;
        }
        PufferFish fish =
                run.world.spawn(
                        at,
                        PufferFish.class,
                        f -> {
                            f.getPersistentDataContainer()
                                    .set(
                                            DungeonManager.RUN_KEY,
                                            PersistentDataType.STRING,
                                            run.id.toString());
                            f.setPuffState(2);
                            f.customName(mgr.messages().get("dungeon.mob.jellyfish"));
                        });
        UUID id = fish.getUniqueId();
        run.hazards.add(id);
        var _ =
                mgr.tasks.later(
                        20L * 40,
                        () -> {
                            Entity e = run.world.getEntity(id);
                            if (e != null) {
                                e.remove();
                            }
                            run.hazards.remove(id);
                        });
    }
}
