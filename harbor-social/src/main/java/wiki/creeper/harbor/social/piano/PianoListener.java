package wiki.creeper.harbor.social.piano;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.ClickHints;
import wiki.creeper.harbor.core.api.ItemModels;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.api.event.FurnitureInteractEvent;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.task.Tasks;
import wiki.creeper.harbor.social.Icons;
import wiki.creeper.harbor.social.Social;

/**
 * Piano furniture (proposed): right-click starts live mode or opens its settings, and every key
 * pressed sounds from the piano for everyone within {@code social.piano.range} blocks, softer the
 * farther away they stand (the client's linear fall-off over the sound's attenuation distance,
 * which the pack sets to the same range). One player plays a piano at a time. Main thread.
 *
 * <p>The samples are played straight from the pack instead of through {@code HarborSounds}: that
 * reaches only players within 16 × volume blocks and goes by sounds.yml settings, while the piano
 * needs its own range at any loudness.
 */
final class PianoListener implements Listener {

    /** Clicks on the furniture closer than this are one click (milliseconds). */
    private static final long DEBOUNCE = 500;

    /** Sound height above the piano's floor. */
    private static final double SOUND_HEIGHT = 1.0;

    private final Social social;

    /** Piano hitbox → who plays it. */
    private final Map<UUID, UUID> players = new HashMap<>();

    private final Map<UUID, LivePiano> live = new HashMap<>();
    private final Map<UUID, Long> last = new HashMap<>();

    private final Tasks tasks;

    PianoListener(Social social, Tasks tasks) {
        this.tasks = tasks;
        this.social = social;
    }

    private PianoBalance bal() {
        return PianoBalance.of(social.api().content().snapshot().single(Balance.TYPE));
    }

    private MessageService msg() {
        return social.api().messages();
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onFurniture(FurnitureInteractEvent event) {
        if (HarborId.tryParse(bal().furniture())
                .filter(id -> id.equals(event.furniture()))
                .isEmpty()) {
            return;
        }
        Player player = event.player();
        LivePiano current = live.get(player.getUniqueId());
        if (event.pickup() && current == null) return;
        event.setCancelled(true);
        long now = System.currentTimeMillis();
        Long before = last.put(player.getUniqueId(), now);
        if (before != null && now - before < DEBOUNCE) {
            return;
        }
        UUID piano = event.entity().getUniqueId();
        if (current != null) {
            stop(player);
            if (current.piano.equals(piano)) {
                if (!event.pickup())
                    choose(player, piano, current.origin, current.bpm, current.harmony);
                return;
            }
            if (event.pickup()) return;
        }
        if (busy(piano, player)) return;
        Location origin = event.location().add(0, SOUND_HEIGHT, 0);
        start(player, piano, origin, false, 0, 0);
    }

    /** Tells the player and returns true if someone else is playing this piano. */
    private boolean busy(UUID piano, Player player) {
        UUID by = players.get(piano);
        if (by == null || by.equals(player.getUniqueId())) {
            return false;
        }
        Player other = Bukkit.getPlayer(by);
        LivePiano playing = live.get(by);
        if (other != null && playing != null && playing.piano.equals(piano)) {
            social.send(player, "social.piano.in_use", Social.name(other.getName()));
            return true;
        }
        if (other == null
                || !(other.getOpenInventory().getTopInventory().getHolder(false)
                        instanceof PianoScreen screen)
                || !screen.piano().equals(piano)) {
            players.remove(piano);
            return false;
        }
        social.send(player, "social.piano.in_use", Social.name(other.getName()));
        return true;
    }

    private static boolean nearby(Player player, UUID piano, Location origin) {
        var at = player.getLocation();
        var entity = Bukkit.getEntity(piano);
        return entity != null
                && entity.isValid()
                && at != null
                && java.util.Objects.equals(at.getWorld(), origin.getWorld())
                && at.distanceSquared(origin) <= 36;
    }

    private void start(
            Player player, UUID piano, Location origin, boolean practice, int bpm, int harmony) {
        if (!nearby(player, piano, origin) || busy(piano, player)) return;
        stop(player);
        UUID id = player.getUniqueId();
        var performance =
                new LivePiano(
                        player,
                        piano,
                        origin,
                        practice,
                        bpm,
                        harmony,
                        social.api().ui(),
                        tasks,
                        () -> {
                            LivePiano active = live.get(id);
                            if (active == null) return;
                            if (!player.isOnline()
                                    || player.isDead()
                                    || !nearby(player, piano, origin)
                                    || player.getInventory().getHeldItemSlot() != LivePiano.REST) {
                                stop(player);
                                return;
                            }
                            active.tick(player);
                        });
        players.put(piano, id);
        live.put(id, performance);
    }

    private void stop(Player player) {
        LivePiano active = live.remove(player.getUniqueId());
        if (active == null) return;
        players.remove(active.piano, player.getUniqueId());
        active.close(player);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onNumber(PlayerItemHeldEvent event) {
        Player player = event.getPlayer();
        LivePiano active = live.get(player.getUniqueId());
        if (active == null || event.getNewSlot() == LivePiano.REST) return;
        event.setCancelled(true);
        int[] notes = active.strike(player, event.getNewSlot());
        play(player, active.practice, active.origin, notes, notes.length == 1 ? 1f : 0.58f);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onSwap(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        LivePiano active = live.get(player.getUniqueId());
        if (active == null) return;
        event.setCancelled(true);
        if (player.isSneaking()) stop(player);
        else active.changeOctave(player);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onOpen(InventoryOpenEvent event) {
        if (event.getPlayer() instanceof Player player) stop(player);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        stop(event.getPlayer());
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        stop(event.getEntity());
    }

    private void choose(Player player, UUID piano, Location origin, int bpm, int harmony) {
        Menu menu = new Menu(msg().get("social.piano.choose_title"), 3);
        for (var kind : PianoScreen.Kind.values()) {
            boolean grand = kind == PianoScreen.Kind.GRAND;
            String key = grand ? "grand" : "basic";
            menu.button(
                    grand ? 15 : 11,
                    Icons.of(
                            grand ? Material.MUSIC_DISC_PIGSTEP : Material.MUSIC_DISC_STRAD,
                            msg().get("social.piano." + key + "_name"),
                            List.of(
                                    msg().get("social.piano." + key + "_lore"),
                                    ClickHints.text("좌클릭  ·  공개 연주", NamedTextColor.GOLD),
                                    ClickHints.text("우클릭  ·  혼자 연습", NamedTextColor.AQUA))),
                    e -> {
                        boolean practice = e.isRightClick();
                        menu.afterClick(
                                player, () -> open(player, kind, piano, origin, practice, bpm));
                    });
        }
        menu.button(
                13,
                Icons.of(
                        Material.NOTE_BLOCK,
                        Component.text("키보드 연주", NamedTextColor.AQUA),
                        List.of(
                                ClickHints.text("좌클릭 공개 연주  ·  우클릭 혼자 연습", NamedTextColor.GOLD),
                                Component.text(
                                        "1~8 도레미파솔라시도  ·  Shift 반음 올림", NamedTextColor.WHITE),
                                Component.text("F 옥타브 변경  ·  Shift+F 종료", NamedTextColor.GRAY))),
                e -> {
                    boolean practice = e.isRightClick();
                    menu.afterClick(
                            player,
                            () -> {
                                player.closeInventory();
                                start(player, piano, origin, practice, bpm, harmony);
                            });
                });
        menu.button(
                20,
                Icons.of(
                        Material.AMETHYST_SHARD,
                        Component.text(
                                "키보드  ·  "
                                        + switch (harmony) {
                                            case 1 -> "장화음";
                                            case 2 -> "단화음";
                                            default -> "단음";
                                        },
                                NamedTextColor.AQUA),
                        List.of(Component.text("클릭하여 단음 / 장화음 / 단화음 전환", NamedTextColor.WHITE))),
                e ->
                        menu.afterClick(
                                player,
                                () -> choose(player, piano, origin, bpm, (harmony + 1) % 3)));
        menu.button(
                24,
                Icons.of(
                        Material.WRITABLE_BOOK,
                        Component.text("연주 안내", NamedTextColor.GOLD),
                        List.of(
                                ClickHints.text("좌클릭  ·  단음", NamedTextColor.WHITE),
                                ClickHints.text("Shift + 좌클릭  ·  여리게", NamedTextColor.GRAY),
                                ClickHints.text("우클릭  ·  장화음", NamedTextColor.WHITE),
                                ClickHints.text("Shift + 우클릭  ·  단화음", NamedTextColor.GRAY),
                                Component.text("청록 건반은 도, 붉은 점은 중앙 도(C4)", NamedTextColor.AQUA),
                                Component.text("88건반의 P− / F+ 로 음량 조절", NamedTextColor.YELLOW))),
                null);
        menu.button(
                22,
                Icons.of(
                        Material.CLOCK,
                        Component.text(
                                "메트로놈  ·  " + (bpm == 0 ? "꺼짐" : bpm + " BPM"),
                                NamedTextColor.AQUA),
                        List.of(
                                Component.text(
                                        "클릭  ·  꺼짐 / 60 / 80 / 100 / 120", NamedTextColor.WHITE),
                                Component.text("첫 박을 강조한 4박자, 연주자에게만 들립니다.", NamedTextColor.GRAY))),
                e ->
                        menu.afterClick(
                                player,
                                () ->
                                        choose(
                                                player,
                                                piano,
                                                origin,
                                                bpm == 0 ? 60 : bpm >= 120 ? 0 : bpm + 20,
                                                harmony)));
        menu.detached().open(player);
    }

    private void open(
            Player player,
            PianoScreen.Kind kind,
            UUID piano,
            Location origin,
            boolean practice,
            int bpm) {
        if (busy(piano, player)) {
            player.closeInventory();
            return;
        }
        players.put(piano, player.getUniqueId());
        PianoScreen screen =
                new PianoScreen(
                        kind,
                        piano,
                        origin,
                        bal().volumeStart(),
                        practice,
                        ItemModels.available(social.api().content().snapshot(), PianoScreen.LIGHT),
                        social.api().fx().enabled(player));
        PianoPackets.hide(player, screen);
        player.openInventory(screen.getInventory());
        if (screenOf(player) == screen) {
            if (bpm > 0) screen.metronome.start(tasks, player, bpm);
            player.sendActionBar(
                    Component.text(
                            practice ? "혼자 연습  ·  나에게만 들립니다" : "공개 연주  ·  주변에 들립니다",
                            NamedTextColor.AQUA));
        } else {
            // Another plugin kept the screen from opening
            players.remove(piano, player.getUniqueId());
            PianoPackets.show(player);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder(false) instanceof PianoScreen screen)
                || !(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        event.setCancelled(true);
        // A double click also comes as two plain clicks
        if (event.getClick() == ClickType.DOUBLE_CLICK) {
            return;
        }
        if (event.getClick() == ClickType.NUMBER_KEY) {
            int n = PianoKeys.keyboard(event.getHotbarButton(), 4, false);
            if (n >= 0) {
                play(
                        player,
                        screen.practice,
                        screen.origin(),
                        new int[] {n},
                        screen.kind() == PianoScreen.Kind.GRAND ? (float) screen.volume() : 1f);
                if (screen.concert)
                    flash(
                            player,
                            screen,
                            PianoKeys.slot(n, screen.kind() == PianoScreen.Kind.GRAND));
            }
            return;
        }
        int slot = event.getRawSlot();
        if (screen.kind() == PianoScreen.Kind.GRAND
                && (slot == PianoKeys.SOFTER || slot == PianoKeys.LOUDER)) {
            loudness(player, screen, slot == PianoKeys.LOUDER);
            return;
        }
        int note = screen.note(slot);
        if (note < 0) return;
        boolean grand = screen.kind() == PianoScreen.Kind.GRAND;
        boolean chord = event.isRightClick();
        boolean shifted = event.isShiftClick();
        int[] notes = chord ? PianoKeys.triad(note, shifted, grand ? 108 : 83) : new int[] {note};
        float gain = chord ? 0.58f : shifted ? 0.45f : 1f;
        float volume = gain * (grand ? (float) screen.volume() : 1f);
        Location origin = screen.origin();
        play(player, screen.practice, origin, notes, volume);
        for (int voice : notes) {
            if (screen.concert) flash(player, screen, PianoKeys.slot(voice, grand));
        }
        String mode = screen.practice ? "연습" : "연주";
        String label = chord ? (shifted ? "단화음" : "장화음") : (shifted ? "여리게" : "단음");
        var names = new java.util.StringJoiner("  ·  ");
        for (int voice : notes) names.add(PianoKeys.name(voice));
        player.sendActionBar(
                Component.text(mode + "  |  " + label + "    ", NamedTextColor.GOLD)
                        .append(Component.text(names.toString(), NamedTextColor.AQUA)));
    }

    private void flash(Player player, PianoScreen screen, int slot) {
        if (slot < 0) return;
        int strike = screen.light(slot);
        PianoPackets.refresh(player, slot);
        var _ =
                tasks.later(
                        5,
                        () -> {
                            if (player.isOnline()
                                    && screenOf(player) == screen
                                    && screen.clear(slot, strike))
                                PianoPackets.refresh(player, slot);
                        });
    }

    private void loudness(Player player, PianoScreen screen, boolean louder) {
        PianoBalance b = bal();
        double next = screen.volume() + (louder ? b.volumeStep() : -b.volumeStep());
        // A little slack: repeated steps do not land exactly on the limits
        double eps = 1e-6;
        if (next < b.volumeMin() - eps) {
            social.send(player, "social.piano.too_soft");
            return;
        }
        if (next > b.volumeMax() + eps) {
            social.send(player, "social.piano.too_loud");
            return;
        }
        screen.volume(Math.clamp(next, b.volumeMin(), b.volumeMax()));
        player.sendActionBar(
                msg().get(
                                "social.piano.volume",
                                Social.text("level", Math.round(screen.volume() / b.volumeStep())),
                                Social.text("max", Math.round(b.volumeMax() / b.volumeStep()))));
    }

    /** Resolve listeners once per strike, including for a three-note chord. */
    private void play(Player player, boolean practice, Location origin, int[] notes, float volume) {
        var sounds = new java.util.ArrayList<Sound>(notes.length);
        for (int note : notes)
            sounds.add(
                    Sound.sound(
                            Key.key("harbor", "piano.fs" + PianoKeys.sample(note)),
                            Sound.Source.RECORD,
                            volume,
                            PianoKeys.pitch(note)));
        if (practice) {
            sounds.forEach(player::playSound);
            return;
        }
        World world = origin.getWorld();
        if (world == null) return;
        double range = bal().range();
        for (Player listener : world.getPlayers()) {
            Location at = listener.getLocation();
            if (at == null || at.distanceSquared(origin) > range * range) continue;
            for (var sound : sounds)
                listener.playSound(sound, origin.getX(), origin.getY(), origin.getZ());
            if (social.api().fx().enabled(listener))
                listener.spawnParticle(
                        Particle.NOTE,
                        origin.getX(),
                        origin.getY() + 0.45,
                        origin.getZ(),
                        0,
                        (notes[0] % 12) / 12.0,
                        0,
                        0,
                        1);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder(false) instanceof PianoScreen) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (event.getInventory().getHolder(false) instanceof PianoScreen screen
                && event.getPlayer() instanceof Player player) {
            release(screen, player);
        }
    }

    private void release(PianoScreen screen, Player player) {
        screen.metronome.stop();
        players.remove(screen.piano(), player.getUniqueId());
        if (player.isOnline()) {
            PianoPackets.show(player);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        stop(event.getPlayer());
        last.remove(event.getPlayer().getUniqueId());
        players.values().remove(event.getPlayer().getUniqueId());
    }

    /** Closes open pianos so no player keeps a blanked inventory after the plugin goes away. */
    @EventHandler
    public void onDisable(PluginDisableEvent event) {
        if (!event.getPlugin().equals(JavaPlugin.getProvidingPlugin(PianoListener.class))) {
            return;
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            stop(p);
            if (screenOf(p) != null) {
                p.closeInventory();
            }
        }
    }

    private static @Nullable PianoScreen screenOf(Player player) {
        return player.getOpenInventory().getTopInventory().getHolder(false) instanceof PianoScreen s
                ? s
                : null;
    }
}
