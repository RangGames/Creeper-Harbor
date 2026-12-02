package wiki.creeper.harbor.shop.cosmetic;

import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Vector;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.RigId;
import wiki.creeper.harbor.common.rig.RigDef;
import wiki.creeper.harbor.core.api.RigInstance;
import wiki.creeper.harbor.core.api.RigOptions;
import wiki.creeper.harbor.shop.ShopRuntime;
import wiki.creeper.harbor.shop.api.event.CosmeticEquipEvent;
import wiki.creeper.harbor.shop.content.CosmeticDef;
import wiki.creeper.harbor.shop.content.ShopSettings;
import wiki.creeper.harbor.shop.util.Locs;

/**
 * Companion pets (docs 20 12.4 'pet and ship skins', 12.6; ship decorations and bobber effects are
 * in {@link ShipDecorations}). A pet is one Core rig per player, visible only to players within 32
 * blocks of it (not the owner while they hide their cosmetics from themselves), and removed under
 * hide conditions (boss arena, etc.). Main thread only.
 *
 * <p>Pets move like MCPets pets (proposed): the pet keeps its own position and walks after the
 * owner only once they get farther than the follow distance, so turning the camera does not swing
 * it around. It floats on the water surface, sits on the bow while the owner rides a boat, and
 * jumps next to the owner when left far behind. Right click pets it (hearts, sound, a hop and the
 * rig's {@code happy} animation if it has one); the owner's sneak + right click toggles stay /
 * follow. Rigs may also have {@code walk}, {@code swim} and {@code sit} animations; missing ones
 * fall back to the default animation.
 *
 * <p>Pets fly (hover above the ground, drifting through walls) unless shop.yml {@code pet.rigs}
 * makes them walk: walking pets stand on the ground, step up and down single blocks and go around
 * or wait at walls ({@link PetWalk}).
 */
public final class PetManager implements Listener {

    private static final int HOP_TICKS = 4;

    private static final int HAPPY_TICKS = 16;

    private final Plugin plugin;
    private final ShopRuntime rt;
    private final CosmeticManager cosmetics;
    private final Map<UUID, PetState.Pet> pets = new HashMap<>();

    /** Pet hitbox (Interaction) UUID → owner UUID. */
    private final Map<UUID, UUID> hitboxOwners = new HashMap<>();

    private final ShipDecorations ships;
    private final PetOptions options;
    private final PetTags tags;
    private final PetReactions reactions;
    private long tick;

    public PetManager(Plugin plugin, ShopRuntime rt, CosmeticManager cosmetics) {
        this.plugin = plugin;
        this.rt = rt;
        this.cosmetics = cosmetics;
        this.ships = new ShipDecorations(rt, cosmetics);
        this.options = new PetOptions(rt, this);
        this.tags = new PetTags(plugin);
        this.reactions = new PetReactions(rt, this);
    }

    /** Idle calls and catch reactions (the Fishing bridge calls {@link PetReactions#caught}). */
    public PetReactions reactions() {
        return reactions;
    }

    PetState.@Nullable Pet pet(UUID owner) {
        return pets.get(owner);
    }

    long now() {
        return tick;
    }

    /** Pet name and petting permission, and the {@code /펫} command. */
    public PetOptions options() {
        return options;
    }

    boolean hasPet(UUID owner) {
        return pets.containsKey(owner);
    }

    boolean staying(UUID owner) {
        PetState.Pet pet = pets.get(owner);
        return pet != null && pet.staying;
    }

    /** Stay ↔ follow, announced on the action bar. */
    void toggleStay(Player owner) {
        PetState.Pet pet = pets.get(owner.getUniqueId());
        if (pet == null) {
            return;
        }
        pet.staying = !pet.staying;
        pet.moving = false;
        owner.sendActionBar(
                rt.api().messages().get(pet.staying ? "shop.pet.stay" : "shop.pet.follow"));
        owner.playSound(
                Locs.of(owner),
                Sound.UI_BUTTON_CLICK,
                SoundCategory.PLAYERS,
                0.5f,
                pet.staying ? 0.8f : 1.2f);
    }

    /** The owner's pet name changed: update the name tag. */
    void refreshName(UUID owner) {
        PetState.Pet pet = pets.get(owner);
        if (pet != null) {
            tags.apply(pet, options.name(owner));
            tags.syncHitbox(pet);
        }
    }

    public void start() {
        var _ = rt.tasks().timer(20, 1, this::tick);
        plugin.getServer().getPluginManager().registerEvents(ships, plugin);
    }

    public void stop() {
        for (UUID owner : List.copyOf(pets.keySet())) {
            despawn(owner);
        }
        ships.stop();
    }

    private void tick() {
        tick++;
        ShopSettings.Pet cfg = rt.settings().pet();
        boolean full = tick % cfg.updateTicks() == 0;
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (full) {
                updatePet(player, cfg);
            }
            PetState.Pet pet = pets.get(player.getUniqueId());
            Entity vehicle = player.getVehicle();
            if (pet != null && vehicle != null) {
                perch(pet, vehicle, cfg);
            }
        }
        if (tick % 4 == 0) {
            ships.lineFx();
        }
        if (tick % 20 == 0) {
            reactions.idle(pets.values(), tick);
        }
    }

    // ------------------------------------------------------------------ pets

    private @Nullable CosmeticDef equippedDef(Player player, CosmeticDef.Category slot) {
        HarborId id = rt.profile(player.getUniqueId()).equipped().get(slot);
        return id == null ? null : rt.cosmetic(id).orElse(null);
    }

    private void updatePet(Player player, ShopSettings.Pet cfg) {
        UUID uuid = player.getUniqueId();
        CosmeticDef def = equippedDef(player, CosmeticDef.Category.PET);
        RigId rig = def == null ? null : def.rig();
        PetState.Pet pet = pets.get(uuid);
        boolean hide =
                rig == null
                        || player.isDead()
                        || player.getGameMode() == GameMode.SPECTATOR
                        || cosmetics.suppressed(player);
        if (hide || rig == null) {
            despawn(uuid);
            return;
        }
        if (pet != null
                && (!pet.rig.isValid()
                        || !pet.hitbox.isValid()
                        || !pet.rig.rig().equals(rig)
                        || !pet.pos.getWorld().equals(player.getWorld()))) {
            despawn(uuid);
            pet = null;
        }
        if (pet == null) {
            spawn(player, rig, cfg);
            return;
        }
        pet.viewers = viewers(player, pet.pos, cfg);
        pet.walks = cfg.motion(rig).walks();
        if (tick % 20 == 0) {
            pet.rig.setViewers(pet.viewers);
        }
        tags.syncHitbox(pet);
        if (player.getVehicle() == null) {
            pet.vehicleLast = null;
            follow(player, pet, cfg);
        }
    }

    private void spawn(Player player, RigId rig, ShopSettings.Pet cfg) {
        ShopSettings.Motion motion = cfg.motion(rig);
        Entity vehicle = player.getVehicle();
        Location at;
        if (vehicle != null) {
            at = PetTerrain.perchPoint(vehicle, cfg, motion.perchHeight());
        } else if (motion.walks()) {
            PetWalk.Step s = PetWalk.catchUp(player, PetTerrain.besideOwner(player, cfg), cfg);
            at = new Location(player.getWorld(), s.x(), s.ground().y(), s.z(), s.yaw(), 0);
        } else {
            at = PetTerrain.besideOwner(player, cfg);
        }
        List<Player> viewers = viewers(player, at, cfg);
        RigInstance instance;
        try {
            instance = rt.api().rigs().spawn(rig, at, RigOptions.privateTo(viewers));
        } catch (IllegalArgumentException e) {
            rt.log().warn("펫 리그가 없습니다: {}", rig);
            return;
        }
        if (instance.entities().size() > cfg.maxParts()) {
            rt.log().warn("펫 리그 부품이 {}개를 넘습니다: {}", cfg.maxParts(), rig);
            instance.remove();
            return;
        }
        RigDef def = rt.api().rigs().definition(rig).orElse(null);
        double length = def == null || def.length() <= 0 ? 0.5 : def.length();
        Interaction hitbox =
                at.getWorld()
                        .spawn(
                                hitboxAt(at, motion.walks()),
                                Interaction.class,
                                i -> {
                                    i.setPersistent(false);
                                    i.setVisibleByDefault(false);
                                    i.setInteractionWidth((float) Math.max(0.5, length * 1.2));
                                    i.setInteractionHeight(0.7f);
                                    i.setResponsive(true);
                                });
        PetState.Pet pet =
                new PetState.Pet(instance, hitbox, def == null ? null : def.defaultAnimation(), at);
        pet.viewers = viewers;
        pet.walks = motion.walks();
        pets.put(player.getUniqueId(), pet);
        hitboxOwners.put(hitbox.getUniqueId(), player.getUniqueId());
        tags.apply(pet, options.name(player.getUniqueId()));
        tags.syncHitbox(pet);
    }

    private void despawn(UUID owner) {
        PetState.Pet pet = pets.remove(owner);
        if (pet == null) {
            return;
        }
        pet.rig.remove();
        hitboxOwners.remove(pet.hitbox.getUniqueId());
        pet.hitbox.remove();
        TextDisplay tag = pet.nameTag;
        if (tag != null) {
            tag.remove();
        }
    }

    /**
     * Walks after the owner (MCPets style): stays put inside the follow distance, catches up faster
     * the farther behind it is, and jumps next to the owner when too far.
     */
    private void follow(Player player, PetState.Pet pet, ShopSettings.Pet cfg) {
        if (tick < pet.holdUntil) {
            return; // mid-hop
        }
        Location owner = Locs.of(player);
        Location p = pet.pos;
        double dx = owner.getX() - p.getX();
        double dz = owner.getZ() - p.getZ();
        double dist = Math.hypot(dx, dz);
        double dy = Math.abs(owner.getY() - p.getY());
        if (pet.staying && (dist > cfg.teleportDistance() * 3 || pet.viewers.isEmpty())) {
            if (dist > cfg.teleportDistance() * 3) {
                pet.staying = false; // left behind for good: come back
            } else {
                return;
            }
        }
        if (pet.mode == PetState.Mode.PERCH
                || (!pet.staying && (dist > cfg.teleportDistance() || dy > 8))) {
            // Just got off a boat or left far behind: appear next to the owner.
            Location at =
                    pet.mode == PetState.Mode.PERCH
                            ? landing(player, pet, cfg)
                            : PetTerrain.besideOwner(player, cfg);
            pet.moving = false;
            if (pet.walks) {
                land(pet, PetWalk.catchUp(player, at, cfg));
            } else {
                place(pet, at, at.getYaw(), 0, false);
            }
            return;
        }
        if (pet.walks) {
            land(pet, PetWalk.follow(player, pet, cfg, dx, dz, dist, tick));
            return;
        }
        double x = p.getX();
        double z = p.getZ();
        float yaw = pet.rig.yaw();
        if (!pet.staying) {
            double gap = dist - cfg.followDistance();
            pet.moving = pet.moving ? gap > 0.15 : gap > 1.0;
            if (pet.moving) {
                double perTick = cfg.moveSpeed() * Math.min(4.0, 1.0 + Math.max(0, gap - 2) * 0.35);
                double step = Math.min(gap, perTick * cfg.updateTicks());
                x += dx / dist * step;
                z += dz / dist * step;
                yaw = PetTerrain.turn(yaw, PetTerrain.yawOf(dx, dz), 60);
            } else if (dist > 0.3) {
                float toOwner = PetTerrain.yawOf(dx, dz);
                if (Math.abs(PetTerrain.wrap(toOwner - yaw)) > 25) {
                    yaw = PetTerrain.turn(yaw, toOwner, 20); // idle: slowly looks at the owner
                }
            }
        } else {
            pet.moving = false;
        }
        Location at = new Location(p.getWorld(), x, p.getY(), z);
        place(pet, at, yaw, Math.max(owner.getY(), p.getY()), true);
    }

    /** Puts the pet on the ground or water surface at {@code at}'s x/z and moves it there. */
    private void place(PetState.Pet pet, Location at, float yaw, double refY, boolean useRef) {
        ShopSettings.Pet cfg = rt.settings().pet();
        double[] surface =
                PetTerrain.surface(at.getWorld(), at.getX(), at.getZ(), useRef ? refY : at.getY());
        boolean water = surface[1] > 0;
        double y =
                water
                        ? surface[0] - 0.05 + Math.sin(tick * 0.12) * 0.04
                        : surface[0] + cfg.hoverHeight();
        Location dest = new Location(at.getWorld(), at.getX(), y, at.getZ(), yaw, 0);
        show(pet, dest, water, pet.moving ? "walk" : water ? "swim" : null);
    }

    /** Puts a walking pet on its ground: feet on the ground, or floating on its back in water. */
    private void land(PetState.Pet pet, PetWalk.Step at) {
        PetWalk.Ground g = at.ground();
        double y = g.water() ? g.y() - 0.05 + Math.sin(tick * 0.12) * 0.04 : g.y();
        pet.feetY = g.y();
        Location dest = new Location(pet.pos.getWorld(), at.x(), y, at.z(), at.yaw(), 0);
        show(pet, dest, g.water(), g.water() ? "swim" : pet.moving ? "walk" : null);
    }

    /** Moves the rig, hitbox and heading to {@code dest} and plays the mode animation. */
    private void show(PetState.Pet pet, Location dest, boolean water, @Nullable String animation) {
        ShopSettings.Pet cfg = rt.settings().pet();
        float yaw = dest.getYaw();
        pet.mode = water ? PetState.Mode.WATER : PetState.Mode.GROUND;
        boolean snap =
                !dest.getWorld().equals(pet.pos.getWorld())
                        || dest.distanceSquared(pet.pos) > 16 * 16;
        if (snap || pet.lifted || dest.distanceSquared(pet.pos) > 0.0004) {
            pet.rig.moveTo(dest, snap ? 0 : cfg.updateTicks());
        }
        pet.lifted = false;
        pet.rig.setHeading(yaw, 0);
        pet.pos = dest;
        var _ = pet.hitbox.teleport(hitboxAt(dest, pet.walks));
        animate(pet, animation);
    }

    /**
     * Owner rides a boat (or any vehicle): the pet sits on the bow and moves with it every tick.
     */
    private void perch(PetState.Pet pet, Entity vehicle, ShopSettings.Pet cfg) {
        Location v = Locs.of(vehicle);
        Location last = pet.vehicleLast;
        Vector velocity =
                last == null || !last.getWorld().equals(v.getWorld())
                        ? new Vector()
                        : v.toVector().subtract(last.toVector());
        if (velocity.lengthSquared() > 4) {
            velocity = new Vector(); // teleported
        }
        pet.vehicleLast = v.clone();
        double height = cfg.motion(pet.rig.rig()).perchHeight();
        Location at =
                PetTerrain.perchPoint(vehicle, cfg, height)
                        .add(velocity.multiply(2)); // lead: hides the lag
        boolean boarding = pet.mode != PetState.Mode.PERCH; // hops onto the boat over a few ticks
        boolean snap = at.distanceSquared(pet.pos) > (boarding ? 64 : 9);
        pet.mode = PetState.Mode.PERCH;
        pet.moving = false;
        pet.staying = false;
        pet.rig.moveTo(at, snap ? 0 : boarding ? 4 : 2);
        pet.rig.setHeading(PetTerrain.turn(pet.rig.yaw(), v.getYaw(), 30), 0);
        pet.pos = at;
        pet.feetY = at.getY();
        var _ = pet.hitbox.teleport(hitboxAt(at, pet.walks));
        animate(pet, "sit");
    }

    /** Where the pet lands after the owner gets off a vehicle: beside them, toward the old seat. */
    private Location landing(Player player, PetState.Pet pet, ShopSettings.Pet cfg) {
        Location owner = Locs.of(player);
        Vector toPet = pet.pos.toVector().subtract(owner.toVector()).setY(0);
        if (toPet.lengthSquared() < 1e-4) {
            return PetTerrain.besideOwner(player, cfg);
        }
        toPet.normalize().multiply(cfg.followDistance());
        Location at = owner.clone().add(toPet);
        at.setYaw(PetTerrain.yawOf(-toPet.getX(), -toPet.getZ()));
        return at;
    }

    /** Hitbox base: flying pets hover, so theirs starts below the rig origin; walkers stand. */
    private static Location hitboxAt(Location pet, boolean walks) {
        return pet.clone().add(0, walks ? -0.05 : -0.35, 0);
    }

    /** Plays the wanted animation, or the rig's default when the rig doesn't have it. */
    private void animate(PetState.Pet pet, @Nullable String wanted) {
        if (tick < pet.happyUntil) {
            return;
        }
        String name = wanted;
        if (name != null && !name.equals(pet.animation) && !pet.rig.play(name)) {
            name = null;
        }
        if (name == null) {
            name = pet.idleAnimation;
            if (name == null) {
                if (pet.animation != null || pet.rig.animation() != null) {
                    pet.rig.stop();
                }
            } else if (!name.equals(pet.animation)) {
                var _ = pet.rig.play(name);
            }
        }
        pet.animation = name;
    }

    /** Players near the pet; not the owner while they hide their cosmetics from themselves. */
    private List<Player> viewers(Player owner, Location at, ShopSettings.Pet cfg) {
        double max = (double) cfg.viewDistance() * cfg.viewDistance();
        boolean selfHidden = cosmetics.hiddenFromSelf(owner.getUniqueId());
        List<Player> list = new ArrayList<>();
        for (Player p : at.getWorld().getPlayers()) {
            if (selfHidden && p.equals(owner)) {
                continue;
            }
            if (Locs.of(p).distanceSquared(at) <= max) {
                list.add(p);
            }
        }
        return list;
    }

    // ------------------------------------------------------------------ interaction

    private @Nullable UUID petOwner(Entity entity) {
        return entity instanceof Interaction ? hitboxOwners.get(entity.getUniqueId()) : null;
    }

    /**
     * Right click on a pet. 26.x only fires PlayerInteractAtEntityEvent, which shares this event's
     * handler list, so one handler sees every click (a separate AtEntity handler that cancels first
     * would make this one skip the click).
     */
    @EventHandler(priority = EventPriority.LOW)
    public void onInteract(PlayerInteractEntityEvent event) {
        UUID owner = petOwner(event.getRightClicked());
        if (owner == null) {
            return;
        }
        event.setCancelled(true);
        if (event.getHand() == EquipmentSlot.HAND) {
            interact(event.getPlayer(), owner);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onAttack(PrePlayerAttackEntityEvent event) {
        if (petOwner(event.getAttacked()) != null) {
            event.setCancelled(true);
        }
    }

    /** Bobbers and arrows pass through pet hitboxes. */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onProjectile(ProjectileHitEvent event) {
        Entity hit = event.getHitEntity();
        if (hit != null && petOwner(hit) != null) {
            event.setCancelled(true);
        }
    }

    private void interact(Player clicker, UUID owner) {
        PetState.Pet pet = pets.get(owner);
        if (pet == null) {
            return;
        }
        ShopSettings.Pet cfg = rt.settings().pet();
        boolean isOwner = clicker.getUniqueId().equals(owner);
        if (isOwner && clicker.isSneaking()) {
            options.openMenu(clicker);
            return;
        }
        if (!isOwner && !options.othersMayPet(owner)) {
            clicker.sendActionBar(rt.api().messages().get("shop.pet.owner_only"));
            return;
        }
        if (tick - pet.lastPetted < cfg.petCooldownTicks()) {
            return;
        }
        pet.lastPetted = tick;
        Location at = pet.pos;
        Particle.HEART
                .builder()
                .location(at.clone().add(0, 0.45, 0))
                .count(3)
                .offset(0.25, 0.15, 0.25)
                .receivers(pet.viewers)
                .spawn();
        for (Player v : pet.viewers) {
            v.playSound(at, cfg.petSound(), SoundCategory.NEUTRAL, 0.8f, 1.1f);
        }
        if (pet.mode == PetState.Mode.PERCH) {
            happy(pet);
            return;
        }
        // Look at whoever petted it and hop.
        Location c = Locs.of(clicker);
        float yaw = PetTerrain.yawOf(c.getX() - at.getX(), c.getZ() - at.getZ());
        pet.rig.setHeading(yaw, 0);
        pet.rig.moveTo(at.clone().add(0, 0.45, 0), HOP_TICKS - 1);
        pet.holdUntil = tick + HOP_TICKS;
        pet.lifted = true;
        happy(pet);
    }

    void happy(PetState.Pet pet) {
        if (pet.rig.playOnce("happy", pet.idleAnimation)) {
            pet.happyUntil = tick + HAPPY_TICKS;
            pet.animation = null; // re-apply the mode animation afterwards
        }
    }

    // ------------------------------------------------------------------ lifecycle

    @EventHandler
    public void onEquip(CosmeticEquipEvent event) {
        if (event.slot() == CosmeticDef.Category.PET) {
            despawn(event.getPlayer().getUniqueId());
        }
    }

    @EventHandler
    public void onWorld(PlayerChangedWorldEvent event) {
        despawn(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        despawn(uuid);
        for (PetState.Pet pet : pets.values()) {
            pet.hitboxShown.remove(uuid);
            pet.nameShown.remove(uuid);
        }
    }
}
