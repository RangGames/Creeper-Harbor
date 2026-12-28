package wiki.creeper.harbor.world.sea;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.WeatherType;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.core.api.HarborSounds;
import wiki.creeper.harbor.core.api.Modifier;
import wiki.creeper.harbor.core.api.StatKey;
import wiki.creeper.harbor.fishing.api.FishingService;
import wiki.creeper.harbor.fishing.api.SeaEventMessage;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.api.ActiveSeaEvent;
import wiki.creeper.harbor.world.api.SeaEventService;
import wiki.creeper.harbor.world.api.SeaEventType;
import wiki.creeper.harbor.world.api.event.SeaEventEndEvent;
import wiki.creeper.harbor.world.api.event.SeaEventStartEvent;
import wiki.creeper.harbor.world.api.event.SeaEventWarnEvent;
import wiki.creeper.harbor.world.content.SeaEventDef;
import wiki.creeper.harbor.world.region.RegionManager;
import wiki.creeper.harbor.world.region.WorldIndex;

/**
 * Per-server state and effects of sea events (docs 20 8.4 'sea event scheduler' steps 2–4). Every
 * server receives the WARN · START · END sent by the scheduler (one server) over harbor:event and
 * holds the same state, applying effects only to regions on this server.
 *
 * <ul>
 *   <li>WARN: announcement text (earlier by exploration tier 3 'read the tides' event_forewarn_s),
 *       lightning on the horizon
 *   <li>START: global modifier (source event:&lt;name&gt;, expires at the end time),
 *       SeaEventStartEvent, starts storms, ghost ships and tournaments
 *   <li>END: removes modifiers, restores personal weather, clears pirates, SeaEventEndEvent
 * </ul>
 *
 * After a restart, in-progress events are re-registered from sea_event_log, and an event ends by
 * itself once its end time passes even if END never arrives. Main thread only.
 */
public final class SeaEventManager implements SeaEventService, Listener {

    private final WorldKit kit;
    private final RegionManager regions;
    private final Map<String, ActiveSeaEvent> events = new LinkedHashMap<>();
    private final Map<String, Set<UUID>> warned = new HashMap<>();
    private final Map<String, Set<UUID>> informed = new HashMap<>();
    private final Map<String, Instant> cancelled = new HashMap<>();
    private final SeaGuide guide;
    private int checks;
    private final Set<UUID> stormy = new HashSet<>();

    /** Looping sound while in storm waters (event.storm_loop, '15. sound' chapter 2). */
    private final Map<UUID, HarborSounds.Loop> stormLoops = new HashMap<>();

    private final Map<String, Integer> stormTicks = new HashMap<>();
    private @Nullable GhostShipController ghosts;
    private @Nullable TournamentManager tournaments;

    /** Shader presentation (warning on the horizon, storm, ghost ship…). */
    private final SeaFx fx;

    public SeaEventManager(WorldKit kit, RegionManager regions) {
        this.kit = kit;
        guide = new SeaGuide(kit);
        this.regions = regions;
        this.fx = new SeaFx(kit, regions, this);
    }

    public void controllers(GhostShipController ghost, TournamentManager tournament) {
        this.ghosts = ghost;
        this.tournaments = tournament;
        ghost.fx(fx);
    }

    public void start() {
        fx.start();
        kit.api()
                .bus()
                .subscribe(
                        SeaEventSignal.CHANNEL,
                        envelope -> {
                            var _ = kit.tasks().sync(() -> apply(envelope.payload(), true));
                        });
        var _ = kit.tasks().timer(20, 20, this::tick);
        var _ =
                kit.api()
                        .database()
                        .async(SeaEventRepository::open)
                        .thenAcceptAsync(
                                rows -> {
                                    Instant now = Instant.now();
                                    for (SeaEventRepository.Row r : rows) {
                                        if (!now.isBefore(r.endsAt())) {
                                            continue;
                                        }
                                        String state =
                                                r.state().equals("ACTIVE")
                                                        ? SeaEventSignal.START
                                                        : SeaEventSignal.WARN;
                                        apply(
                                                new SeaEventSignal(
                                                        r.runId(),
                                                        r.eventId(),
                                                        state,
                                                        r.region(),
                                                        r.warnAt(),
                                                        r.startedAt(),
                                                        r.endsAt()),
                                                false);
                                    }
                                },
                                kit.tasks().main())
                        .exceptionally(
                                e -> {
                                    kit.log().warn("해상 이벤트 복구 실패: {}", String.valueOf(e));
                                    return null;
                                });
    }

    public void shutdown() {
        fx.shutdown();
        for (ActiveSeaEvent e : List.copyOf(events.values())) {
            cleanup(e);
        }
        stormLoops.values().forEach(HarborSounds.Loop::stop);
        stormLoops.clear();
        events.clear();
    }

    // ------------------------------------------------------------------ signal handling

    /**
     * Applies a signal. The result is the same even if the same signal arrives twice (sent by us +
     * Redis echo).
     */
    public void apply(SeaEventSignal signal, boolean announce) {
        Optional<HarborId> id = HarborId.tryParse(signal.eventId());
        Optional<SeaEventDef> def =
                id.flatMap(h -> kit.api().content().snapshot().get(SeaEventDef.TYPE, h));
        if (def.isEmpty()) {
            return;
        }
        RegionId region = null;
        String raw = signal.region();
        if (raw != null && !raw.isBlank()) {
            try {
                region = RegionId.parse(raw);
            } catch (IllegalArgumentException e) {
                return;
            }
        }
        ActiveSeaEvent current = events.get(signal.runId());
        if (signal.state().equals(SeaEventSignal.CANCEL))
            cancelled.putIfAbsent(
                    signal.runId(),
                    current == null ? Instant.now().plusSeconds(120) : current.endsAt());
        if ((signal.state().equals(SeaEventSignal.START)
                        || signal.state().equals(SeaEventSignal.WARN))
                && (cancelled.containsKey(signal.runId())
                        || !Instant.now().isBefore(signal.endsAt()))) return;
        switch (signal.state()) {
            case SeaEventSignal.WARN -> {
                if (current != null) {
                    return;
                }
                ActiveSeaEvent e = view(signal, def.get(), region, ActiveSeaEvent.Phase.WARN);
                events.put(signal.runId(), e);
                Bukkit.getPluginManager().callEvent(new SeaEventWarnEvent(e));
            }
            case SeaEventSignal.START -> {
                if (current != null && current.phase() == ActiveSeaEvent.Phase.ACTIVE) {
                    return;
                }
                ActiveSeaEvent e = view(signal, def.get(), region, ActiveSeaEvent.Phase.ACTIVE);
                events.put(signal.runId(), e);
                begin(e, def.get(), announce);
            }
            case SeaEventSignal.END, SeaEventSignal.CANCEL -> {
                if (current == null) {
                    return;
                }
                events.remove(signal.runId());
                end(current, signal.state().equals(SeaEventSignal.END));
            }
            default -> {
                // Ignore unknown states
            }
        }
    }

    private static ActiveSeaEvent view(
            SeaEventSignal s,
            SeaEventDef def,
            @Nullable RegionId region,
            ActiveSeaEvent.Phase phase) {
        return new ActiveSeaEvent(
                s.runId(),
                def.id(),
                def.name(),
                def.type(),
                region,
                def.area(),
                s.startsAt(),
                s.endsAt(),
                phase,
                def.wildlifeBoost(),
                def.fishEffects());
    }

    private void begin(ActiveSeaEvent e, SeaEventDef def, boolean announce) {
        kit.log()
                .info("Sea event active: {} region={} until={}", e.runId(), e.region(), e.endsAt());
        syncFishing(e);
        inform(e);
        String source = "event:" + def.key();
        for (SeaEventDef.ModifierSpec m : def.modifiers()) {
            StatKey stat = StatKey.of(m.stat());
            Modifier mod =
                    m.multiply()
                            ? Modifier.multiply(stat, m.value(), source)
                            : Modifier.add(stat, m.value(), source);
            kit.api().modifiers().addGlobal(mod.until(e.endsAt()));
        }
        if (announce) {
            List<Player> players = affected(e);
            // Start sound (ghost ship appearance, great fish migration, '15. sound' 4.7)
            HarborSounds.play(players, def.startSound(), HarborSounds.Options.DEFAULT);
            fx.started(e);
        }
        GhostShipController g = ghosts;
        if (g != null && e.type() == SeaEventType.GHOST_SHIP) {
            g.begin(e, def);
        }
        TournamentManager t = tournaments;
        if (t != null && e.type() == SeaEventType.TOURNAMENT) {
            t.begin(e);
        }
        Bukkit.getPluginManager().callEvent(new SeaEventStartEvent(e));
    }

    private void inform(ActiveSeaEvent e) {
        var seen = informed.computeIfAbsent(e.runId(), r -> new HashSet<>());
        for (Player p : affected(e))
            if (seen.add(p.getUniqueId())) p.sendMessage(guide.notice(p, e, "live"));
    }

    private void syncFishing(ActiveSeaEvent e) {
        if (kit.api()
                .service(FishingService.class)
                .map(f -> f.activeSeaEvents().contains(e.runId()))
                .orElse(false)) return;
        var r = e.region();
        kit.api()
                .bus()
                .publish(
                        SeaEventMessage.CHANNEL,
                        new SeaEventMessage(
                                e.runId(),
                                SeaEventMessage.State.START,
                                r == null ? null : r.toString(),
                                e.endsAt(),
                                e.fishEffects()));
    }

    private void end(ActiveSeaEvent e, boolean finished) {
        var seen = informed.remove(e.runId());
        var pending = warned.remove(e.runId());
        stormTicks.remove(e.runId());
        if (e.phase() == ActiveSeaEvent.Phase.WARN) {
            if (!finished && pending != null)
                for (Player p : affected(e))
                    if (pending.contains(p.getUniqueId()))
                        p.sendMessage(guide.notice(p, e, "cancel"));
            return;
        }
        kit.log().info("Sea event closed: {} finished={}", e.runId(), finished);
        cleanup(e);
        if (seen != null)
            for (Player p : Bukkit.getOnlinePlayers())
                if (seen.contains(p.getUniqueId()))
                    p.sendMessage(guide.notice(p, e, finished ? "end" : "cancel"));
        TournamentManager t = tournaments;
        if (t != null && e.type() == SeaEventType.TOURNAMENT) {
            t.end(e, finished);
        }
        fx.ended(e);
        Bukkit.getPluginManager().callEvent(new SeaEventEndEvent(e));
    }

    private void cleanup(ActiveSeaEvent e) {
        kit.api()
                .content()
                .snapshot()
                .get(SeaEventDef.TYPE, e.eventId())
                .ifPresent(def -> kit.api().modifiers().removeGlobalSource("event:" + def.key()));
        if (e.type() == SeaEventType.STORM) {
            for (UUID uuid : List.copyOf(stormy)) {
                Player p = Bukkit.getPlayer(uuid);
                if (p != null
                        && stormAt(WorldKit.loc(p))
                                .filter(x -> !x.runId().equals(e.runId()))
                                .isEmpty()) {
                    p.resetPlayerWeather();
                    stormy.remove(uuid);
                    stopStormLoop(uuid);
                }
            }
        }
        GhostShipController g = ghosts;
        if (g != null && e.type() == SeaEventType.GHOST_SHIP) {
            g.end(e);
        }
    }

    /** Players on this server in the event waters (everyone if there are no waters). */
    private List<Player> affected(ActiveSeaEvent e) {
        List<Player> result = new ArrayList<>();
        RegionId region = e.region();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (region == null
                    || regions.current(p.getUniqueId()).filter(region::equals).isPresent()) {
                result.add(p);
            }
        }
        return result;
    }

    // ------------------------------------------------------------------ every second

    private void tick() {
        Instant now = Instant.now();
        cancelled.values().removeIf(end -> !now.isBefore(end));
        boolean retry = ++checks % 10 == 0;
        for (ActiveSeaEvent e : List.copyOf(events.values())) {
            if (!now.isBefore(e.endsAt())) {
                events.remove(e.runId());
                end(e, true);
                continue;
            }
            if (e.phase() == ActiveSeaEvent.Phase.WARN) {
                if (now.isBefore(e.startsAt())) warn(e, now);
                else {
                    // START has not arrived yet (Redis delay): the time has passed, so start it
                    // ourselves
                    kit.api()
                            .content()
                            .snapshot()
                            .get(SeaEventDef.TYPE, e.eventId())
                            .ifPresent(
                                    def -> {
                                        ActiveSeaEvent active =
                                                e.withPhase(ActiveSeaEvent.Phase.ACTIVE);
                                        events.put(e.runId(), active);
                                        begin(active, def, true);
                                    });
                }
            } else {
                inform(e);
                if (retry) syncFishing(e);
            }
        }
        storms();
    }

    /**
     * Announcement: earlier by 'read the tides' (event_forewarn_s) if present. Lightning on the
     * horizon.
     */
    private void warn(ActiveSeaEvent e, Instant now) {
        Set<UUID> done = warned.computeIfAbsent(e.runId(), r -> new HashSet<>());
        Instant warnAt =
                e.startsAt()
                        .minusSeconds(
                                kit.api()
                                        .content()
                                        .snapshot()
                                        .get(SeaEventDef.TYPE, e.eventId())
                                        .map(d -> d.warnMinutes() * 60L)
                                        .orElse(300L));
        for (Player p : affected(e)) {
            if (done.contains(p.getUniqueId())) {
                continue;
            }
            double forewarn = kit.stat(p, "event_forewarn_s", 0);
            if (now.isBefore(warnAt.minusSeconds((long) forewarn))) {
                continue;
            }
            done.add(p.getUniqueId());
            p.sendMessage(guide.notice(p, e, "warn"));
            if (e.type() != SeaEventType.STORM) continue;
            if (fx.enabled(p)) {
                // The shader draws the warning on the horizon in the event's direction instead
                continue;
            }
            Location at = WorldKit.loc(p);
            World world = p.getWorld();
            double angle = ThreadLocalRandom.current().nextDouble() * Math.PI * 2;
            var _ =
                    world.strikeLightningEffect(
                            at.clone().add(Math.cos(angle) * 90, 0, Math.sin(angle) * 90));
        }
    }

    /**
     * Storm: personal weather for players in the waters, lightning (storm sailing rank 2: −50%
     * damage).
     */
    private void storms() {
        Set<UUID> inStorm = new HashSet<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            Optional<ActiveSeaEvent> storm = stormAt(WorldKit.loc(p));
            if (storm.isEmpty()) {
                continue;
            }
            inStorm.add(p.getUniqueId());
            if (stormy.add(p.getUniqueId())) {
                p.setPlayerWeather(WeatherType.DOWNFALL);
                kit.actionBar(p, "sea_guide.enter");
                String loop =
                        kit.api()
                                .content()
                                .snapshot()
                                .get(SeaEventDef.TYPE, storm.get().eventId())
                                .map(SeaEventDef::loopSound)
                                .orElse(null);
                stopStormLoop(p.getUniqueId());
                stormLoops.put(
                        p.getUniqueId(),
                        HarborSounds.loop(kit.tasks(), p, loop, HarborSounds.Options.DEFAULT));
            }
        }
        for (UUID uuid : List.copyOf(stormy)) {
            if (!inStorm.contains(uuid)) {
                stormy.remove(uuid);
                stopStormLoop(uuid);
                Player p = Bukkit.getPlayer(uuid);
                if (p != null) {
                    kit.actionBar(p, "sea_guide.leave");
                    p.resetPlayerWeather();
                }
            }
        }
        for (ActiveSeaEvent e : events.values()) {
            if (e.type() != SeaEventType.STORM || e.phase() != ActiveSeaEvent.Phase.ACTIVE) {
                continue;
            }
            Optional<SeaEventDef.Storm> cfg =
                    kit.api()
                            .content()
                            .snapshot()
                            .get(SeaEventDef.TYPE, e.eventId())
                            .map(SeaEventDef::storm);
            if (cfg.isEmpty() || cfg.get().lightningIntervalSeconds() <= 0) {
                continue;
            }
            int t = stormTicks.merge(e.runId(), 1, Integer::sum);
            if (t % cfg.get().lightningIntervalSeconds() != 0) {
                continue;
            }
            List<Player> targets = new ArrayList<>();
            for (UUID uuid : inStorm) {
                Player p = Bukkit.getPlayer(uuid);
                if (p != null
                        && stormAt(WorldKit.loc(p))
                                .filter(x -> x.runId().equals(e.runId()))
                                .isPresent()) {
                    targets.add(p);
                }
            }
            if (targets.isEmpty()) {
                continue;
            }
            Player target = targets.get(ThreadLocalRandom.current().nextInt(targets.size()));
            Location at = WorldKit.loc(target);
            boolean hit = ThreadLocalRandom.current().nextDouble() < 0.25;
            double off = hit ? 0.5 : 8 + ThreadLocalRandom.current().nextDouble() * 12;
            double angle = ThreadLocalRandom.current().nextDouble() * Math.PI * 2;
            Location strike = at.clone().add(Math.cos(angle) * off, 0, Math.sin(angle) * off);
            var _ = target.getWorld().strikeLightningEffect(strike);
            fx.lightning(strike, hit);
            if (hit) {
                double damage =
                        cfg.get().lightningDamage() * kit.stat(target, "debuff_damage", 1.0);
                if (kit.stat(target, "feature_storm_sailing", 0) >= 2) {
                    damage *= 0.5;
                }
                target.damage(damage);
            }
        }
        stormTicks.keySet().removeIf(run -> !events.containsKey(run));
    }

    private void stopStormLoop(UUID uuid) {
        HarborSounds.Loop loop = stormLoops.remove(uuid);
        if (loop != null) {
            loop.stop();
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        informed.values().forEach(set -> set.remove(event.getPlayer().getUniqueId()));
        stormy.remove(event.getPlayer().getUniqueId());
        stopStormLoop(event.getPlayer().getUniqueId());
    }

    // ------------------------------------------------------------------ SeaEventService

    @Override
    public List<ActiveSeaEvent> active() {
        return events.values().stream()
                .filter(e -> e.phase() == ActiveSeaEvent.Phase.ACTIVE)
                .toList();
    }

    @Override
    public List<ActiveSeaEvent> active(RegionId region) {
        return active().stream().filter(e -> e.covers(region)).toList();
    }

    @Override
    public List<ActiveSeaEvent> upcoming() {
        return events.values().stream()
                .filter(e -> e.phase() == ActiveSeaEvent.Phase.WARN)
                .toList();
    }

    @Override
    public Optional<ActiveSeaEvent> stormAt(Location location) {
        Optional<WorldIndex.Entry> region = regions.entryAt(location);
        for (ActiveSeaEvent e : events.values()) {
            if (e.type() != SeaEventType.STORM || e.phase() != ActiveSeaEvent.Phase.ACTIVE) {
                continue;
            }
            RegionId er = e.region();
            if (er == null) {
                return Optional.of(e);
            }
            if (region.isPresent()
                    && region.get().id().equals(er)
                    && region.get()
                            .inArea(e.area(), location.getX(), location.getY(), location.getZ())) {
                return Optional.of(e);
            }
        }
        return Optional.empty();
    }

    /** For the admin command list. */
    public List<ActiveSeaEvent> all() {
        return List.copyOf(events.values());
    }
}
