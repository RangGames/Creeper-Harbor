package wiki.creeper.harbor.jobs.service;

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
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.minecraft.core.NonNullList;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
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
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.model.JobLine;

/**
 * Job line picker drawn over the open world (proposed): the player's own character stands in front
 * of them as a mannequin, two text panels beside it describe the line, and three buttons sit on the
 * screen itself: previous, next and confirm.
 *
 * <p>The buttons are slots of a 3×3 container whose pack texture is fully transparent ({@code
 * gui/container/dispenser.png}; nothing else in Harbor opens that type). Their pictures are glyphs
 * of the {@code harbor:job} font in the title, placed over slots of the player inventory half of
 * the screen, which is where clicks land. The player's own items would show in those slots, so the
 * client is sent an empty container while the screen is open (the real inventory is never touched)
 * and gets the real contents back on close. The pack also drops the dim behind in-game screens
 * ({@code shaders/core/gui.fsh}) and blanks the "Inventory" label.
 */
final class JobSelectScreen implements Listener {

    private static final Key FONT = Key.key("harbor", "job");

    /** Title glyphs: space, previous, space, next, space, confirm (assets/harbor/font/job.json). */
    private static final String TITLE = "";

    /** Raw slots under each button (9 container slots, then the player's 27 + 9). */
    private static final Set<Integer> PREVIOUS = Set.of(9, 10, 18, 19);

    private static final Set<Integer> NEXT = Set.of(16, 17, 25, 26);
    private static final Set<Integer> CONFIRM = Set.of(39, 40, 41);

    private static final double DISTANCE = 3.2;
    private static final double PANEL_SIDE = 1.75;
    private static final double PANEL_HEIGHT = 1.15;
    private static final float PANEL_SCALE = 0.55f;
    private static final int PANEL_WIDTH = 150;
    private static final Color PANEL_BACKGROUND = Color.fromARGB(0xE6, 0x4A, 0x33, 0x44);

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
    private final Map<UUID, Session> sessions = new ConcurrentHashMap<>();
    private boolean registered;

    JobSelectScreen(JobsManager m) {
        this.m = m;
    }

    /**
     * Opens the picker. Exactly one of the callbacks runs: {@code onPick} with the confirmed line,
     * or {@code onCancel} when the screen closes any other way.
     */
    void open(
            Player player,
            List<JobLine> lines,
            long cost,
            Consumer<JobLine> onPick,
            Runnable onCancel) {
        if (!registered) {
            Bukkit.getPluginManager().registerEvents(this, m.plugin());
            registered = true;
        }
        closeOpen(player);
        // Level view: the character stands straight ahead at eye height
        Location feet = Objects.requireNonNull(player.getLocation());
        player.setRotation(feet.getYaw(), 0f);
        feet.setPitch(0f);
        Vector forward = feet.getDirection().setY(0);
        if (forward.lengthSquared() < 1.0e-6) {
            forward = new Vector(0, 0, 1);
        }
        forward.normalize();
        Vector right = new Vector(-forward.getZ(), 0, forward.getX());
        float facing = feet.getYaw() + 180f;
        Location at = feet.clone().add(forward.clone().multiply(DISTANCE));
        at.setYaw(facing);
        at.setPitch(0f);

        Session s = new Session(lines, cost, onPick, onCancel);
        // Posed model in the viewer's skin when Model Engine is there, a plain mannequin otherwise
        if (Bukkit.getPluginManager().isPluginEnabled("ModelEngine")) {
            s.pose = JobPoseModel.spawn(player, at);
        }
        if (s.pose == null) {
            s.body = mannequin(player, at);
            player.showEntity(m.plugin(), s.body);
        }
        s.left = panel(player, at.clone().add(right.clone().multiply(-PANEL_SIDE)), facing);
        s.right = panel(player, at.clone().add(right.clone().multiply(PANEL_SIDE)), facing);

        s.inventory =
                Bukkit.createInventory(
                        s,
                        InventoryType.DROPPER,
                        Component.text(TITLE, NamedTextColor.WHITE).font(FONT));
        sessions.put(player.getUniqueId(), s);
        show(s);
        player.openInventory(s.inventory);
        hideItems(player);
        // The server puts real slots back whenever it resyncs one; keep the screen empty
        s.task =
                m.tasks()
                        .timer(
                                1,
                                10,
                                () -> {
                                    if (!player.isOnline()
                                            || !(player.getOpenInventory()
                                                            .getTopInventory()
                                                            .getHolder()
                                                    instanceof Session open)
                                            || open != s) {
                                        end(player.getUniqueId(), true);
                                        return;
                                    }
                                    hideItems(player);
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

    private TextDisplay panel(Player viewer, Location at, float facing) {
        at.add(0, PANEL_HEIGHT, 0);
        at.setYaw(facing);
        at.setPitch(0f);
        TextDisplay display =
                at.getWorld()
                        .spawn(
                                at,
                                TextDisplay.class,
                                d -> {
                                    d.setVisibleByDefault(false);
                                    d.setPersistent(false);
                                    d.setBillboard(Display.Billboard.FIXED);
                                    d.setAlignment(TextDisplay.TextAlignment.LEFT);
                                    d.setLineWidth(PANEL_WIDTH);
                                    d.setBackgroundColor(PANEL_BACKGROUND);
                                    d.setShadowed(false);
                                    d.setSeeThrough(false);
                                    d.setBrightness(new Display.Brightness(15, 15));
                                    d.setTransformation(
                                            new Transformation(
                                                    new Vector3f(),
                                                    new AxisAngle4f(),
                                                    new Vector3f(
                                                            PANEL_SCALE, PANEL_SCALE, PANEL_SCALE),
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
        if (s.left != null) {
            s.left.text(
                    m.api()
                            .messages()
                            .get(
                                    "jobs.select.left",
                                    Placeholder.unparsed("name", name),
                                    Placeholder.component(
                                            "description",
                                            m.api()
                                                    .messages()
                                                    .get("jobs.select.description." + line.key())),
                                    Placeholder.unparsed("index", String.valueOf(s.index + 1)),
                                    Placeholder.unparsed("count", String.valueOf(s.lines.size()))));
        }
        if (s.right != null) {
            s.right.text(
                    m.api()
                            .messages()
                            .get(
                                    "jobs.select.right",
                                    Placeholder.unparsed("passives", passives(line)),
                                    Placeholder.unparsed("cost", String.valueOf(s.cost))));
        }
    }

    private String passives(JobLine line) {
        StringBuilder text = new StringBuilder();
        m.lineDef(line)
                .ifPresent(
                        def ->
                                def.passives().stream()
                                        .filter(p -> p.tier() == 2)
                                        .forEach(
                                                p ->
                                                        text.append(p.stat())
                                                                .append(' ')
                                                                .append(
                                                                        JobsManager.signed(
                                                                                p.value()))
                                                                .append('\n')));
        return text.toString().strip();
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
        if (!(event.getView().getTopInventory().getHolder() instanceof Session s)
                || !(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        event.setCancelled(true);
        int slot = event.getRawSlot();
        if (PREVIOUS.contains(slot) || NEXT.contains(slot)) {
            int step = NEXT.contains(slot) ? 1 : -1;
            s.index = Math.floorMod(s.index + step, s.lines.size());
            player.playSound(CLICK);
            show(s);
        } else if (CONFIRM.contains(slot)) {
            player.playSound(CLICK);
            JobLine picked = s.lines.get(s.index);
            s.done = true;
            var _ =
                    m.tasks()
                            .sync(
                                    () -> {
                                        player.closeInventory();
                                        end(player.getUniqueId(), false);
                                        s.onPick.accept(picked);
                                    });
            return;
        }
        // The cancelled click made the server resend real slots
        var _ = m.tasks().sync(() -> resend(player, s));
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
        if (s.pose != null) {
            s.pose.remove();
        }
        for (Entity e : new Entity[] {s.body, s.left, s.right}) {
            if (e != null) {
                e.remove();
            }
        }
        Player player = Bukkit.getPlayer(uuid);
        if (player != null) {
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

    private static final class Session implements InventoryHolder {
        final List<JobLine> lines;
        final long cost;
        final Consumer<JobLine> onPick;
        final Runnable onCancel;
        @Nullable Inventory inventory;
        @Nullable Mannequin body;
        @Nullable JobPoseModel pose;
        @Nullable TextDisplay left;
        @Nullable TextDisplay right;
        @Nullable BukkitTask task;
        int index;
        boolean done;

        Session(List<JobLine> lines, long cost, Consumer<JobLine> onPick, Runnable onCancel) {
            this.lines = List.copyOf(lines);
            this.cost = cost;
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
