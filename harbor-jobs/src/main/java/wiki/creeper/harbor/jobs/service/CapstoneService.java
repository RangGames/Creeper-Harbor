package wiki.creeper.harbor.jobs.service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.config.ServerRole;
import wiki.creeper.harbor.common.content.type.GuideTopic;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.model.JobLine;
import wiki.creeper.harbor.common.model.JobTier;
import wiki.creeper.harbor.common.model.SeasonId;
import wiki.creeper.harbor.core.api.DialogClicks;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborItem;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.core.api.Modifier;
import wiki.creeper.harbor.core.task.Tasks;
import wiki.creeper.harbor.jobs.api.CapstoneState;
import wiki.creeper.harbor.jobs.api.event.CapstoneUsedEvent;
import wiki.creeper.harbor.jobs.api.event.SkillAllocatedEvent;
import wiki.creeper.harbor.jobs.content.JobLineDef;
import wiki.creeper.harbor.jobs.content.SkillNode;
import wiki.creeper.harbor.jobs.data.JobsData;
import wiki.creeper.harbor.jobs.data.JobsRepository;

/**
 * Capstone actives (docs 20 2.4 CapstoneService). The last use time is saved immediately, and on
 * join or server move the remaining time is computed to reapply the item cooldown (prevents
 * clearing the cooldown by rejoining). Area capstones (uncharted waters) apply a modifier to
 * players inside the area every second and remove it when they leave.
 */
public final class CapstoneService implements Listener {

    /**
     * Area effect. Lasts until its expiry even if the user leaves the server. Only the user and
     * their party members inside get it (docs 20 2.8: judged with the Core api PartyService;
     * without a party only the user).
     */
    private record Area(
            UUID owner,
            String source,
            Location center,
            double radius,
            Instant until,
            List<SkillNode.Effect> effects) {}

    private final HarborApi api;
    private final JobsManager jobs;
    private final Tasks tasks;
    private final List<Area> areas = new ArrayList<>();
    private final Map<UUID, Set<String>> insideAreas = new HashMap<>();

    public CapstoneService(HarborApi api, JobsManager jobs, Tasks tasks) {
        this.api = api;
        this.jobs = jobs;
        this.tasks = tasks;
    }

    public void start() {
        var _ = tasks.timer(20, 20, this::tickAreas);
    }

    /** Capstone of the player's line (only if invested). */
    private Optional<JobLineDef.Capstone> owned(HarborPlayer hp) {
        if (hp.jobTier() != JobTier.THIRD) return Optional.empty();
        JobLine line = hp.jobLine().orElse(null);
        return jobs.lineDef(line)
                .map(JobLineDef::capstone)
                .filter(c -> jobs.data(hp).rank(c.node()) > 0);
    }

    public CapstoneState state(UUID uuid) {
        Optional<HarborPlayer> found = api.players().get(uuid);
        if (found.isEmpty()) {
            return new CapstoneState(Optional.empty(), Duration.ZERO, -1);
        }
        HarborPlayer hp = found.get();
        Optional<JobLineDef.Capstone> cap = owned(hp);
        if (cap.isEmpty()) {
            return new CapstoneState(Optional.empty(), Duration.ZERO, -1);
        }
        JobsData data = jobs.data(hp);
        return new CapstoneState(
                Optional.of(cap.get().node()),
                cooldownLeft(data, cap.get(), Instant.now()),
                weeklyLeft(data, cap.get(), CapstoneState.weekKey(api.time())));
    }

    static Duration cooldownLeft(JobsData data, JobLineDef.Capstone cap, Instant now) {
        Instant used = data.capstoneUsedAt();
        if (used == null || cap.cooldownSeconds() <= 0) {
            return Duration.ZERO;
        }
        Duration left = Duration.between(now, used.plusSeconds(cap.cooldownSeconds()));
        return left.isNegative() ? Duration.ZERO : left;
    }

    static int weeklyLeft(JobsData data, JobLineDef.Capstone cap, int week) {
        if (cap.weeklyUses() <= 0) {
            return -1;
        }
        int used = data.capstoneWeek() == week ? data.capstoneWeekUses() : 0;
        return Math.max(0, cap.weeklyUses() - used);
    }

    /** Standalone weekly use. Paid deals use JobsService.postWeeklyUse for atomic settlement. */
    public CompletableFuture<Boolean> consumeWeeklyUse(UUID uuid) {
        Optional<HarborPlayer> found = api.players().get(uuid);
        if (found.isEmpty()) {
            return CompletableFuture.completedFuture(false);
        }
        HarborPlayer hp = found.get();
        Optional<JobLineDef.Capstone> cap = owned(hp);
        if (cap.isEmpty()
                || weeklyLeft(jobs.data(hp), cap.get(), CapstoneState.weekKey(api.time())) <= 0) {
            return CompletableFuture.completedFuture(false);
        }
        return persistUse(hp, cap.get(), false);
    }

    private CompletableFuture<Boolean> persistUse(
            HarborPlayer hp, JobLineDef.Capstone cap, boolean clear) {
        UUID uuid = hp.uuid();
        if (api.players().frozen(uuid) || !jobs.busy().add(uuid)) {
            return CompletableFuture.completedFuture(false);
        }
        int week = CapstoneState.weekKey(api.time());
        Instant now = Instant.now();
        JobsData next = nextUse(jobs.data(hp), now, week, cap.weeklyUses() > 0, clear);
        SeasonId season = hp.season();
        var write = api.database().asyncVoid(c -> JobsRepository.saveUse(c, uuid, season, next));
        api.players().holdSession(uuid, write);
        return write.handleAsync(
                (ignored, error) -> {
                    jobs.busy().remove(uuid);
                    if (error != null) {
                        jobs.log().error("궁극기 기록 저장 실패: {}", uuid, error);
                        return false;
                    }
                    if (!hp.equals(api.players().get(uuid).orElse(null))) return true;
                    hp.set(
                            JobsManager.COMPONENT,
                            nextUse(jobs.data(hp), now, week, cap.weeklyUses() > 0, clear));
                    if (!clear)
                        Bukkit.getPluginManager()
                                .callEvent(new CapstoneUsedEvent(uuid, cap.node()));
                    return true;
                },
                tasks.main());
    }

    static JobsData nextUse(JobsData data, Instant now, int week, boolean weekly, boolean clear) {
        if (clear) return data.withCapstoneCleared();
        if (!weekly) return data.withCapstoneUse(now, data.capstoneWeek(), data.capstoneWeekUses());
        int uses = data.capstoneWeek() == week ? data.capstoneWeekUses() : 0;
        return data.withCapstoneUse(now, week, uses + 1);
    }

    @EventHandler
    public void learned(SkillAllocatedEvent event) {
        Player player = Bukkit.getPlayer(event.player());
        if (player == null || event.rank() != 1) return;
        var cap =
                owned(api.players().get(player))
                        .filter(c -> c.node().equals(event.node()))
                        .orElse(null);
        if (cap == null) return;
        if (cap.item() != null
                && player.getInventory().firstEmpty() >= 0
                && !hasItem(player, cap)) {
            jobs.content()
                    .get(ItemDef.TYPE, cap.item().id())
                    .ifPresent(
                            def -> {
                                player.getInventory().addItem(api.items().create(def, 1));
                                api.players().saveSoon(event.player());
                            });
        }
        describe(player);
    }

    private boolean hasItem(Player player, JobLineDef.Capstone cap) {
        for (ItemStack stack : player.getInventory().getContents()) {
            if (stack != null
                    && api.items().read(stack).orElse(null) instanceof HarborItem.Plain plain
                    && plain.id().equals(cap.item())) return true;
        }
        return false;
    }

    public void describe(Player player) {
        player.sendMessage(summary(player));
        api.guide(player, GuideTopic.CAPSTONE);
    }

    @EventHandler
    public void used(CapstoneUsedEvent event) {
        var player = Bukkit.getPlayer(event.player());
        if (player != null) api.guide(player, GuideTopic.CAPSTONE);
    }

    public Component summary(Player player) {
        HarborPlayer hp = api.players().get(player);
        var cap = owned(hp).orElse(null);
        if (cap == null) {
            long invested =
                    jobs.pointsIn(
                            jobs.data(hp),
                            n ->
                                    n.kind() == SkillNode.Kind.LINE_THIRD
                                            && n.line() == hp.jobLine().orElse(null));
            return api.messages()
                    .get(
                            "jobs.capstone.requirements",
                            Placeholder.unparsed("paid", String.valueOf(invested)),
                            Placeholder.unparsed(
                                    "required", String.valueOf(jobs.balance().capstoneRequires())));
        }
        if (cap.weeklyUses() > 0) {
            return api.messages()
                    .get(
                            "jobs.capstone.weekly",
                            Placeholder.unparsed(
                                    "left", String.valueOf(state(hp.uuid()).weeklyUsesLeft())));
        } else if (cap.item() == null) {
            return api.messages().get("jobs.capstone.passive");
        } else {
            var node = jobs.nodes().get(cap.node());
            if (node == null) return api.messages().get("jobs.invest.unknown_node");
            return api.messages()
                    .get(
                            "jobs.capstone.status",
                            Placeholder.unparsed("name", node.name()),
                            Placeholder.unparsed(
                                    "duration", String.valueOf(cap.durationSeconds() / 60)),
                            Placeholder.unparsed(
                                    "cooldown", String.valueOf(cap.cooldownSeconds() / 60)),
                            Placeholder.unparsed(
                                    "left",
                                    String.valueOf(minutes(state(hp.uuid()).cooldownLeft()))));
        }
    }

    static long minutes(Duration left) {
        return (left.toMillis() + 59999) / 60000;
    }

    public void use(Player player) {
        var cap = owned(api.players().get(player)).orElse(null);
        if (cap == null || cap.item() == null) {
            describe(player);
            return;
        }
        activate(player, cap);
    }

    @EventHandler
    public void onUse(PlayerInteractEvent event) {
        if (DialogClicks.consumed(event)) return;
        if (event.getAction() != Action.RIGHT_CLICK_AIR
                && event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        ItemStack item = event.getItem();
        if (item == null) {
            return;
        }
        Optional<HarborItem> read = api.items().read(item);
        if (read.isEmpty() || !(read.get() instanceof HarborItem.Plain plain)) {
            return;
        }
        Optional<JobLineDef> def =
                jobs.content().all(JobLineDef.TYPE).values().stream()
                        .filter(
                                d -> {
                                    JobLineDef.Capstone c = d.capstone();
                                    return c != null && plain.id().equals(c.item());
                                })
                        .findFirst();
        if (def.isEmpty()) {
            return;
        }
        event.setCancelled(true);
        Player player = event.getPlayer();
        HarborPlayer hp = api.players().get(player);
        JobLineDef.Capstone cap = def.get().capstone();
        if (cap == null) {
            return;
        }
        if (hp.jobLine().orElse(null) != def.get().line()) {
            api.messages().send(player, "jobs.capstone.wrong_line");
            return;
        }
        activate(player, cap);
    }

    private void activate(Player player, JobLineDef.Capstone cap) {
        HarborPlayer hp = api.players().get(player);
        if (api.infra().role() == ServerRole.LOBBY) {
            api.messages().send(player, "jobs.capstone.lobby");
            return;
        }
        if (owned(hp).filter(cap::equals).isEmpty()) {
            api.messages().send(player, "jobs.capstone.locked");
            return;
        }
        if (player.isDead()
                || player.getGameMode() == org.bukkit.GameMode.SPECTATOR
                || jobs.busy().contains(hp.uuid())
                || api.players().frozen(hp.uuid())) {
            api.messages().send(player, "jobs.invest.busy");
            return;
        }
        Duration left = cooldownLeft(jobs.data(hp), cap, Instant.now());
        if (left.isPositive()) {
            api.messages()
                    .send(
                            player,
                            "jobs.capstone.cooldown",
                            Placeholder.unparsed("minutes", String.valueOf(minutes(left))));
            return;
        }
        SkillNode node = jobs.nodes().get(cap.node());
        if (node == null || !node.isActive()) return;
        Location center = Objects.requireNonNull(player.getLocation());
        var _ =
                persistUse(hp, cap, false)
                        .thenAccept(
                                ok -> {
                                    if (!ok) {
                                        api.messages().send(player, "jobs.capstone.failed");
                                        return;
                                    }
                                    if (cap.radius() > 0) {
                                        areas.add(
                                                new Area(
                                                        hp.uuid(),
                                                        source(cap) + ":" + UUID.randomUUID(),
                                                        center,
                                                        cap.radius(),
                                                        Instant.now()
                                                                .plusSeconds(cap.durationSeconds()),
                                                        node.effects()));
                                        tickAreas();
                                    } else if (player.isOnline()) {
                                        sync(hp);
                                    }
                                    if (player.isOnline()) {
                                        applyCooldown(
                                                player,
                                                cap,
                                                Duration.ofSeconds(cap.cooldownSeconds()));
                                        api.messages().send(player, "jobs.capstone.used");
                                    }
                                });
    }

    private static String source(JobLineDef.Capstone cap) {
        return "capstone:" + cap.node().id().path();
    }

    /** Restore a personal buff only for its remaining lifetime, never restart the timer. */
    void sync(HarborPlayer hp) {
        var current = owned(hp).orElse(null);
        UUID uuid = hp.uuid();
        if (areas.removeIf(
                a -> a.owner().equals(uuid) && (current == null || current.radius() == 0)))
            tickAreas();
        for (var def : jobs.content().all(JobLineDef.TYPE).values()) {
            var cap = def.capstone();
            if (cap == null || cap.item() == null || cap.radius() > 0) continue;
            String id = source(cap);
            api.modifiers().removeSource(uuid, id);
            Instant used = jobs.data(hp).capstoneUsedAt();
            if (!cap.equals(current) || used == null) continue;
            Instant until = used.plusSeconds(cap.durationSeconds());
            var node = jobs.nodes().get(cap.node());
            if (node == null || !until.isAfter(Instant.now())) continue;
            for (var effect : node.effects()) {
                api.modifiers()
                        .add(
                                uuid,
                                new Modifier(
                                        effect.stat(),
                                        effect.op(),
                                        effect.valuePerRank(),
                                        id,
                                        until));
            }
        }
    }

    /** Reapplies the remaining cooldown to items on join or server move. */
    public void restoreCooldown(Player player) {
        HarborPlayer hp = api.players().get(player);
        owned(hp)
                .ifPresent(
                        cap -> {
                            Duration left = cooldownLeft(jobs.data(hp), cap, Instant.now());
                            if (!left.isZero()) {
                                applyCooldown(player, cap, left);
                            }
                        });
    }

    public CompletableFuture<Boolean> clearCooldown(UUID uuid) {
        var hp = api.players().get(uuid).orElse(null);
        if (hp == null) return CompletableFuture.completedFuture(false);
        var cap = owned(hp).orElse(null);
        if (cap == null || cap.cooldownSeconds() == 0)
            return CompletableFuture.completedFuture(false);
        return persistUse(hp, cap, true)
                .thenApply(
                        ok -> {
                            if (ok && hp.equals(api.players().get(uuid).orElse(null))) {
                                sync(hp);
                                if (areas.removeIf(a -> a.owner().equals(uuid))) tickAreas();
                                Player player = Bukkit.getPlayer(uuid);
                                if (player != null) applyCooldown(player, cap, Duration.ZERO);
                            }
                            return ok;
                        });
    }

    private void applyCooldown(Player player, JobLineDef.Capstone cap, Duration left) {
        Material material = material(cap);
        if (material != null && (left.isZero() || hasItem(player, cap))) {
            player.setCooldown(material, (int) Math.min(Integer.MAX_VALUE, left.toSeconds() * 20));
        }
    }

    private @Nullable Material material(JobLineDef.Capstone cap) {
        if (cap.item() == null) {
            return null;
        }
        return jobs.content()
                .get(ItemDef.TYPE, cap.item().id())
                .map(d -> Material.matchMaterial(d.baseItem()))
                .orElse(null);
    }

    /** The user or a member of the user's party (party changes apply on the next second). */
    private boolean party(UUID owner, UUID player) {
        return owner.equals(player)
                || api.parties().map(p -> p.sameParty(owner, player)).orElse(false);
    }

    /**
     * Every second: applies the modifier to players inside the area, and removes it when they leave
     * or it expires.
     */
    private void tickAreas() {
        Instant now = Instant.now();
        areas.removeIf(a -> !now.isBefore(a.until()));
        Map<UUID, Set<String>> nowInside = new HashMap<>();
        for (Area area : areas) {
            for (Player player : area.center().getWorld().getPlayers()) {
                if (!party(area.owner(), player.getUniqueId())) {
                    continue;
                }
                if (Objects.requireNonNull(player.getLocation()).distanceSquared(area.center())
                        <= area.radius() * area.radius()) {
                    nowInside
                            .computeIfAbsent(player.getUniqueId(), k -> new HashSet<>())
                            .add(area.source());
                    if (!insideAreas
                            .getOrDefault(player.getUniqueId(), Set.of())
                            .contains(area.source())) {
                        for (SkillNode.Effect effect : area.effects()) {
                            api.modifiers()
                                    .add(
                                            player.getUniqueId(),
                                            new Modifier(
                                                    effect.stat(),
                                                    effect.op(),
                                                    effect.valuePerRank(),
                                                    area.source(),
                                                    area.until()));
                        }
                    }
                }
            }
        }
        insideAreas.forEach(
                (uuid, before) ->
                        before.stream()
                                .filter(
                                        source ->
                                                !nowInside
                                                        .getOrDefault(uuid, Set.of())
                                                        .contains(source))
                                .forEach(source -> api.modifiers().removeSource(uuid, source)));
        insideAreas.clear();
        insideAreas.putAll(nowInside);
    }
}
