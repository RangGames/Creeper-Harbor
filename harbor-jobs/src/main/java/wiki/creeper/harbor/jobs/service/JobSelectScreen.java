package wiki.creeper.harbor.jobs.service;

import com.destroystokyo.paper.event.player.PlayerStopSpectatingEntityEvent;
import com.google.common.base.Splitter;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.papermc.paper.adventure.PaperAdventure;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.minecraft.core.NonNullList;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundOpenScreenPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.MenuType;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.model.JobLine;
import wiki.creeper.harbor.core.api.BareScreen;

/**
 * Job line picker drawn over the open world (proposed): the player's own character stands in front
 * of them, the line's name and two lines about it float above, and three buttons sit on the screen
 * itself: previous, next and confirm.
 *
 * <p>The buttons are slots of a six row chest screen, the tallest one: its slots reach furthest
 * below the middle of the screen. The pack's chest texture is fully transparent and Core draws the
 * panel of every other chest screen from its title ({@code core.gui.ChestPanel}, skipped for a
 * {@link BareScreen}). The button pictures are glyphs of the {@code harbor:job} font in the title,
 * placed over the slots where clicks land. The player's own items would show in those slots, so the
 * client is sent an empty container while the screen is open (the real inventory is never touched)
 * and gets the real contents back on close. The pack also drops the dim behind in-game screens
 * ({@code shaders/core/gui.fsh}) and blanks the "Inventory" label.
 *
 * <p>While the screen is open the player is a spectator riding a fixed camera: no hotbar, hearts or
 * hand on screen. {@code balance.yml jobs.select_view} says where the character stands and which
 * way it faces (see {@link #stand}); the camera hangs a few blocks in front of it, the look of the
 * third person front view. The server ignores a spectator's container clicks before any event, so
 * clicks are read from the incoming packet instead. Game mode and position are put back on close,
 * and on the next join if the server stopped in between.
 */
final class JobSelectScreen implements Listener {

    private static final Key FONT = Key.key("harbor", "job");

    /**
     * Title glyphs: space, previous, space, next, space, confirm, space; the row starts at the
     * title's place, 8 px into the window (assets/harbor/font/job.json). A picture advances by its
     * width up to its last opaque column plus one, so the spaces are worked out from the drawn
     * pixels: the arrows sit on the outermost slot columns, mirrored about the window's middle, and
     * the confirm button is centred.
     */
    private static final String TITLE = "\uE000\uE010\uE001\uE011\uE002\uE012\uE003";

    /** Pressed pictures, the same size as the plain ones: the face one pixel lower. */
    private static final char PREVIOUS_GLYPH = '\uE010';

    private static final char NEXT_GLYPH = '\uE011';
    private static final char CONFIRM_GLYPH = '\uE012';
    private static final char PRESSED_OFFSET = 3;

    /** How long a button shows pressed (ticks). Confirm closes the screen after it. */
    private static final long PRESS_TICKS = 3;

    /**
     * Raw slots under each button (54 container slots, then the player's 27 + 9). The arrows sit
     * over the outermost columns: clicks only land on slots, and a click outside the window does
     * not say which side it was on.
     */
    private static final Set<Integer> PREVIOUS = Set.of(36, 45);

    private static final Set<Integer> NEXT = Set.of(44, 53);
    private static final Set<Integer> CONFIRM = Set.of(84, 85, 86);

    private static final double DISTANCE = 3.2;
    private static final double EYE_HEIGHT = 1.62;
    private static final String CLICK_HANDLER = "harbor_job_select";

    /**
     * The camera hangs at the character's waist and looks up a little: the character sits low on
     * the screen with the arrows beside its body, and more of the scenery behind it (the
     * lighthouse) is in view. The text is tilted by the same angle so it faces the camera squarely.
     */
    private static final double CAMERA_HEIGHT = 0.99;

    private static final float CAMERA_PITCH = -6f;

    /**
     * Text sizes: from this camera, at the default field of view (70) on a 360 px high GUI, one
     * pixel of the two lines covers one GUI pixel and one of the name exactly two, so the glyphs
     * are not resampled unevenly. The heights are those of the layout sketch: name, a gap, what the
     * line is, a wider gap, what it gives.
     */
    private static final float LINES_SCALE = 0.517f;

    private static final float NAME_SCALE = 2 * LINES_SCALE;
    private static final double NAME_HEIGHT = 2.984;
    private static final double LINES_HEIGHT = 2.806;
    private static final double EFFECT_HEIGHT = 2.466;

    private static final TextColor EFFECT_COLOR = TextColor.color(0x5FF5DC);

    private static final Sound CLICK =
            Sound.sound(Key.key("harbor", "ui.click"), Sound.Source.MASTER, 1f, 1f);

    /** What the preview character holds per line. */
    private static final Map<JobLine, Material> HELD =
            Map.of(
                    JobLine.EXPLORE, Material.COMPASS,
                    JobLine.COLLECT, Material.FISHING_ROD,
                    JobLine.PRODUCE, Material.BARREL,
                    JobLine.ECONOMY, Material.EMERALD);

    private final JobsManager m;

    /** Game mode and position to put back: "mode;world;x;y;z;yaw;pitch". */
    private final NamespacedKey restoreKey;

    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();

    JobSelectScreen(JobsManager m) {
        this.m = m;
        // By namespace: the manager builds this screen before it knows its plugin
        this.restoreKey = new NamespacedKey("harbor", "job_select_restore");
    }

    /**
     * Opens the picker. Exactly one of the callbacks runs: {@code onPick} with the confirmed line,
     * or {@code onCancel} when the screen closes any other way.
     */
    void open(Player player, List<JobLine> lines, Consumer<JobLine> onPick, Runnable onCancel) {
        closeOpen(player);
        // The character stands at the configured spot facing the camera, which hangs in front of
        // it at eye height (the look of the third person front view)
        Location at = stand(player);
        Vector toCamera = at.getDirection().setY(0);
        if (toCamera.lengthSquared() < 1.0e-6) {
            toCamera = new Vector(0, 0, 1);
        }
        toCamera.normalize();
        float facing = at.getYaw();
        Location eye = at.clone().add(toCamera.clone().multiply(DISTANCE)).add(0, CAMERA_HEIGHT, 0);
        eye.setYaw(facing + 180f);
        eye.setPitch(CAMERA_PITCH);

        Session s = new Session(lines, onPick, onCancel);
        // Posed model in the viewer's skin when Model Engine is there, a plain mannequin otherwise
        if (Bukkit.getPluginManager().isPluginEnabled("ModelEngine")) {
            s.pose = JobPoseModel.spawn(player, at);
        }
        if (s.pose == null) {
            s.body = mannequin(player, at);
            player.showEntity(m.plugin(), s.body);
        }
        s.name = label(player, at, NAME_HEIGHT, NAME_SCALE);
        s.detail = label(player, at, LINES_HEIGHT, LINES_SCALE);
        s.effect = label(player, at, EFFECT_HEIGHT, LINES_SCALE);

        s.inventory =
                Bukkit.createInventory(
                        s, 54, Component.text(TITLE, NamedTextColor.WHITE).font(FONT));
        sessions.put(player.getUniqueId(), s);
        show(s);

        // Spectator on a fixed camera: no HUD, no hand
        Location back = Objects.requireNonNull(player.getLocation());
        player.getPersistentDataContainer()
                .set(
                        restoreKey,
                        PersistentDataType.STRING,
                        player.getGameMode().name()
                                + ";"
                                + back.getWorld().getName()
                                + ";"
                                + back.getX()
                                + ";"
                                + back.getY()
                                + ";"
                                + back.getZ()
                                + ";"
                                + back.getYaw()
                                + ";"
                                + back.getPitch());
        s.camera =
                eye.getWorld()
                        .spawn(
                                eye,
                                ItemDisplay.class,
                                c -> {
                                    c.setVisibleByDefault(false);
                                    c.setPersistent(false);
                                });
        player.showEntity(m.plugin(), s.camera);
        // Night for this player only while the screen is open: the mood, and the white text reads
        // against a dark sky
        s.timeRelative = player.isPlayerTimeRelative();
        s.timeOffset = player.getPlayerTimeOffset();
        player.setPlayerTime((long) m.balance().balance().number("jobs.select_time", 15000), false);
        player.setGameMode(GameMode.SPECTATOR);
        player.teleport(eye);
        listenClicks(player);
        s.task =
                m.tasks()
                        .timer(
                                1,
                                1,
                                () -> {
                                    if (!player.isOnline()
                                            || sessions.get(player.getUniqueId()) != s) {
                                        end(player.getUniqueId(), true);
                                        return;
                                    }
                                    s.ticks++;
                                    ItemDisplay camera = s.camera;
                                    if (s.ticks >= 3
                                            && camera != null
                                            && !camera.equals(player.getSpectatorTarget())) {
                                        player.setSpectatorTarget(camera);
                                    }
                                    if (s.ticks == 5) {
                                        player.openInventory(Objects.requireNonNull(s.inventory));
                                        s.opened = true;
                                    }
                                    if (s.opened && s.ticks % 10 == 5) {
                                        // The server puts real slots back whenever it resyncs one
                                        hideItems(player);
                                    }
                                });
    }

    /**
     * Where the character stands (feet) and which way it faces. {@code jobs.select_view} holds the
     * eye position and facing of a player standing there ("x,y,z,yaw,pitch", as F3 shows them, y
     * plus eye height); without it the character stands a few blocks in front of the player, facing
     * them.
     */
    private Location stand(Player player) {
        String raw = m.balance().balance().string("jobs.select_view").orElse("");
        List<String> parts = Splitter.on(',').trimResults().omitEmptyStrings().splitToList(raw);
        if (parts.size() == 5) {
            try {
                return new Location(
                        Bukkit.getWorlds().getFirst(),
                        Double.parseDouble(parts.get(0)),
                        Double.parseDouble(parts.get(1)) - EYE_HEIGHT,
                        Double.parseDouble(parts.get(2)),
                        Float.parseFloat(parts.get(3)),
                        0f);
            } catch (NumberFormatException e) {
                m.log().warn("jobs.select_view를 읽지 못했습니다: {}", raw);
            }
        }
        Location feet = Objects.requireNonNull(player.getLocation());
        feet.setPitch(0f);
        Location at = feet.clone().add(feet.getDirection().setY(0).normalize().multiply(DISTANCE));
        at.setYaw(feet.getYaw() + 180f);
        return at;
    }

    /** Reads this player's container clicks off the wire (see the class comment). */
    private void listenClicks(Player player) {
        Channel channel = ((CraftPlayer) player).getHandle().connection.connection.channel;
        channel.eventLoop()
                .execute(
                        () -> {
                            if (channel.pipeline().get(CLICK_HANDLER) != null
                                    || channel.pipeline().get("packet_handler") == null) {
                                return;
                            }
                            channel.pipeline()
                                    .addBefore(
                                            "packet_handler",
                                            CLICK_HANDLER,
                                            new ChannelInboundHandlerAdapter() {
                                                @Override
                                                public void channelRead(
                                                        ChannelHandlerContext ctx, Object msg)
                                                        throws Exception {
                                                    if (msg
                                                            instanceof
                                                            ServerboundContainerClickPacket click) {
                                                        int slot = click.slotNum();
                                                        var _ =
                                                                m.tasks()
                                                                        .sync(
                                                                                () ->
                                                                                        click(
                                                                                                player,
                                                                                                slot));
                                                    }
                                                    super.channelRead(ctx, msg);
                                                }
                                            });
                        });
    }

    private static void unlistenClicks(Player player) {
        Channel channel = ((CraftPlayer) player).getHandle().connection.connection.channel;
        channel.eventLoop()
                .execute(
                        () -> {
                            if (channel.pipeline().get(CLICK_HANDLER) != null) {
                                channel.pipeline().remove(CLICK_HANDLER);
                            }
                        });
    }

    private Mannequin mannequin(Player player, Location at) {
        return at.getWorld()
                .spawn(
                        at,
                        Mannequin.class,
                        b -> {
                            b.setVisibleByDefault(false);
                            b.setPersistent(false);
                            b.setInvulnerable(true);
                            b.setGravity(false);
                            b.setSilent(true);
                            b.setAI(false);
                            b.setCollidable(false);
                            b.setImmovable(true);
                            b.setProfile(
                                    ResolvableProfile.resolvableProfile(player.getPlayerProfile()));
                        });
    }

    /** Centred text without a background, above the character and facing the camera. */
    private TextDisplay label(Player viewer, Location stand, double height, float scale) {
        Location at = stand.clone().add(0, height, 0);
        at.setPitch(-CAMERA_PITCH);
        TextDisplay display =
                at.getWorld()
                        .spawn(
                                at,
                                TextDisplay.class,
                                d -> {
                                    d.setVisibleByDefault(false);
                                    d.setPersistent(false);
                                    d.setBillboard(Display.Billboard.FIXED);
                                    d.setAlignment(TextDisplay.TextAlignment.CENTER);
                                    d.setLineWidth(400);
                                    d.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
                                    d.setShadowed(true);
                                    d.setSeeThrough(false);
                                    d.setBrightness(new Display.Brightness(15, 15));
                                    d.setTransformation(
                                            new Transformation(
                                                    new Vector3f(),
                                                    new AxisAngle4f(),
                                                    new Vector3f(scale, scale, scale),
                                                    new AxisAngle4f()));
                                });
        viewer.showEntity(m.plugin(), display);
        return display;
    }

    /** Puts the current line on the character and the panels. */
    private void show(Session s) {
        JobLine line = s.lines.get(s.index);
        String name = m.lineDef(line).map(d -> d.name(2)).orElse(line.key());
        if (s.pose != null) {
            s.pose.pose(line.key());
        }
        Mannequin body = s.body;
        if (body != null) {
            body.getEquipment()
                    .setItemInMainHand(ItemStack.of(HELD.getOrDefault(line, Material.FISHING_ROD)));
        }
        if (s.name != null) {
            s.name.text(Component.text(name, NamedTextColor.WHITE));
        }
        if (s.detail != null) {
            // "what the line is<newline>what it gives": the first under the name, the second in
            // the accent color below it
            String plain =
                    PlainTextComponentSerializer.plainText()
                            .serialize(
                                    m.api()
                                            .messages()
                                            .get("jobs.select.description." + line.key()));
            List<String> parts =
                    Splitter.on('\n').trimResults().omitEmptyStrings().splitToList(plain);
            s.detail.text(
                    Component.text(parts.isEmpty() ? "" : parts.getFirst(), NamedTextColor.WHITE));
            if (s.effect != null) {
                s.effect.text(Component.text(parts.size() > 1 ? parts.get(1) : "", EFFECT_COLOR));
            }
        }
    }

    /** Sends an empty container: the player's own items must not float on the screen. */
    private static void hideItems(Player player) {
        ServerPlayer handle = ((CraftPlayer) player).getHandle();
        AbstractContainerMenu menu = handle.containerMenu;
        NonNullList<net.minecraft.world.item.ItemStack> empty =
                NonNullList.withSize(menu.slots.size(), net.minecraft.world.item.ItemStack.EMPTY);
        handle.connection.send(
                new ClientboundContainerSetContentPacket(
                        menu.containerId,
                        menu.incrementStateId(),
                        empty,
                        net.minecraft.world.item.ItemStack.EMPTY));
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(InventoryClickEvent event) {
        // Not reached while spectating (the server drops those clicks earlier); kept for safety
        if (event.getView().getTopInventory().getHolder() instanceof Session) {
            event.setCancelled(true);
        }
    }

    /** A click on raw slot {@code slot} of this player's open screen. */
    private void click(Player player, int slot) {
        Session s = sessions.get(player.getUniqueId());
        if (s == null || !s.opened || s.done || s.confirming) {
            return;
        }
        if (PREVIOUS.contains(slot) || NEXT.contains(slot)) {
            int step = NEXT.contains(slot) ? 1 : -1;
            s.index = Math.floorMod(s.index + step, s.lines.size());
            player.playSound(CLICK);
            press(player, s, step > 0 ? NEXT_GLYPH : PREVIOUS_GLYPH);
            show(s);
        } else if (CONFIRM.contains(slot)) {
            player.playSound(CLICK);
            JobLine picked = s.lines.get(s.index);
            // Shown pressed for a moment before the screen closes; closing it meanwhile cancels
            s.confirming = true;
            press(player, s, CONFIRM_GLYPH);
            var _ =
                    m.tasks()
                            .later(
                                    PRESS_TICKS,
                                    () -> {
                                        if (sessions.get(player.getUniqueId()) != s
                                                || !player.isOnline()) {
                                            return;
                                        }
                                        s.done = true;
                                        player.closeInventory();
                                        end(player.getUniqueId(), false);
                                        s.onPick.accept(picked);
                                    });
            return;
        }
        // The click made the server resend real slots
        resend(player, s);
    }

    /**
     * Shows one button pressed and lets it back up after {@link #PRESS_TICKS}. The server never
     * learns where the mouse is, so there is no hover state; the title is swapped by sending the
     * screen again under the same container id, which keeps the cursor where it is.
     */
    private void press(Player player, Session s, char glyph) {
        sendTitle(player, TITLE.replace(glyph, (char) (glyph + PRESSED_OFFSET)));
        if (s.release != null) {
            s.release.cancel();
        }
        s.release =
                m.tasks()
                        .later(
                                PRESS_TICKS,
                                () -> {
                                    if (sessions.get(player.getUniqueId()) == s
                                            && !s.done
                                            && !s.confirming
                                            && player.isOnline()) {
                                        sendTitle(player, TITLE);
                                    }
                                });
    }

    /** Sends the open screen again with another title, then the empty contents. */
    private static void sendTitle(Player player, String title) {
        ServerPlayer handle = ((CraftPlayer) player).getHandle();
        AbstractContainerMenu menu = handle.containerMenu;
        handle.connection.send(
                new ClientboundOpenScreenPacket(
                        menu.containerId,
                        MenuType.GENERIC_9x6,
                        PaperAdventure.asVanilla(
                                Component.text(title, NamedTextColor.WHITE).font(FONT))));
        hideItems(player);
    }

    private void resend(Player player, Session s) {
        if (sessions.get(player.getUniqueId()) == s && player.isOnline()) {
            hideItems(player);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Session) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Session s && !s.done) {
            end(event.getPlayer().getUniqueId(), true);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        end(event.getPlayer().getUniqueId(), true);
    }

    /** The server stopped while the screen was open: put game mode and position back. */
    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        restore(event.getPlayer());
    }

    @EventHandler
    public void onStopSpectating(PlayerStopSpectatingEntityEvent event) {
        if (sessions.containsKey(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onSpectateTeleport(PlayerTeleportEvent event) {
        if (event.getCause() == PlayerTeleportEvent.TeleportCause.SPECTATE
                && sessions.containsKey(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    private void restore(Player player) {
        String saved =
                player.getPersistentDataContainer().get(restoreKey, PersistentDataType.STRING);
        if (saved == null) {
            return;
        }
        player.getPersistentDataContainer().remove(restoreKey);
        List<String> parts = Splitter.on(';').splitToList(saved);
        try {
            player.setSpectatorTarget(null);
            player.setGameMode(GameMode.valueOf(parts.get(0)));
            World world = Bukkit.getWorld(parts.get(1));
            if (world != null) {
                player.teleport(
                        new Location(
                                world,
                                Double.parseDouble(parts.get(2)),
                                Double.parseDouble(parts.get(3)),
                                Double.parseDouble(parts.get(4)),
                                Float.parseFloat(parts.get(5)),
                                Float.parseFloat(parts.get(6))));
            }
        } catch (RuntimeException e) {
            m.log().warn("직업 선택 화면 복귀 정보를 읽지 못했습니다: {}", saved);
            player.setGameMode(GameMode.SURVIVAL);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDamage(EntityDamageEvent event) {
        Entity entity = event.getEntity();
        if (entity instanceof Mannequin
                && sessions.values().stream().anyMatch(s -> Objects.equals(s.body, entity))) {
            event.setCancelled(true);
        }
    }

    /** Removes the screen's entities and gives the client its real inventory view back. */
    private void end(UUID uuid, boolean cancelled) {
        Session s = sessions.remove(uuid);
        if (s == null) {
            return;
        }
        if (s.task != null) {
            s.task.cancel();
        }
        if (s.release != null) {
            s.release.cancel();
        }
        if (s.pose != null) {
            s.pose.remove();
        }
        for (Entity e : new Entity[] {s.body, s.name, s.detail, s.effect, s.camera}) {
            if (e != null) {
                e.remove();
            }
        }
        Player player = Bukkit.getPlayer(uuid);
        if (player != null) {
            // Back to the time the player had (the server's, or another per-player time)
            if (s.timeRelative && s.timeOffset == 0) {
                player.resetPlayerTime();
            } else {
                player.setPlayerTime(s.timeOffset, s.timeRelative);
            }
            unlistenClicks(player);
            restore(player);
            player.updateInventory();
        }
        if (cancelled && !s.done) {
            s.done = true;
            s.onCancel.run();
        }
    }

    /** Closes this player's screen if one is open (its close handler cleans up and cancels). */
    private void closeOpen(Player player) {
        if (player.getOpenInventory().getTopInventory().getHolder() instanceof Session) {
            player.closeInventory();
        }
        end(player.getUniqueId(), true);
    }

    /** Ends every open screen (plugin disable). */
    void stop() {
        for (UUID uuid : sessions.keySet().stream().toList()) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null) {
                closeOpen(player);
            } else {
                end(uuid, true);
            }
        }
    }

    private static final class Session implements BareScreen {
        final List<JobLine> lines;
        final Consumer<JobLine> onPick;
        final Runnable onCancel;
        @Nullable Inventory inventory;
        @Nullable Mannequin body;
        @Nullable JobPoseModel pose;
        @Nullable TextDisplay name;
        @Nullable TextDisplay detail;
        @Nullable TextDisplay effect;
        @Nullable BukkitTask task;
        @Nullable BukkitTask release;
        @Nullable ItemDisplay camera;
        int ticks;
        boolean opened;
        boolean timeRelative = true;
        long timeOffset;
        int index;
        boolean done;
        boolean confirming;

        Session(List<JobLine> lines, Consumer<JobLine> onPick, Runnable onCancel) {
            this.lines = List.copyOf(lines);
            this.onPick = onPick;
            this.onCancel = onCancel;
        }

        @Override
        public Inventory getInventory() {
            if (inventory == null) {
                throw new IllegalStateException("screen not opened yet");
            }
            return inventory;
        }
    }
}
