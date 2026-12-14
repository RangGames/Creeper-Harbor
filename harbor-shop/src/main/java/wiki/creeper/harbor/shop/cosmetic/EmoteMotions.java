package wiki.creeper.harbor.shop.cosmetic;

import io.papermc.paper.datacomponent.DataComponentTypes;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.ItemModels;
import wiki.creeper.harbor.shop.content.ShopSettings;

/**
 * The emote motions (proposed). Everything is built from what a vanilla client shows other players:
 * arm swings, poses (sneak bobbing, lying down, riding an invisible seat, the frozen shake),
 * particles, sounds and temporary displays. {@link #restore} undoes every player state a motion
 * changed. Main thread only.
 */
final class EmoteMotions {

    private static final int WAVE_TICKS = 30;
    private static final int CATCH_TICKS = 50;
    private static final int CHEER_TICKS = 30;
    private static final int CLAP_TICKS = 30;
    private static final int DANCE_TICKS = 60;
    private static final int HEART_TICKS = 40;
    private static final int THINK_TICKS = 50;
    private static final int SHIVER_TICKS = 50;
    private static final int FART_TICKS = 40;
    private static final int ANGRY_TICKS = 40;

    /**
     * Posed motions and their length in ticks: played on the Model Engine body ({@link EmoteBody},
     * the animation named like the motion in emote_body.bbmodel) standing in for the player.
     */
    private static final Map<String, Integer> POSED =
            Map.ofEntries(
                    Map.entry("taunt", 100),
                    Map.entry("salute", 40),
                    Map.entry("bow", 40),
                    Map.entry("jacks", 80),
                    Map.entry("flex", 60),
                    Map.entry("shrug", 30),
                    Map.entry("facepalm", 50),
                    Map.entry("laugh", 60),
                    Map.entry("spin", 60),
                    Map.entry("robot", 80),
                    Map.entry("cry", 60),
                    Map.entry("point", 40),
                    Map.entry("disco", 80),
                    Map.entry("hooray", 48),
                    Map.entry("cancan", 80));

    /** Posed motions that bob (sneak) on the beat when there is no Model Engine body. */
    private static final Set<String> BOBBING =
            Set.of("taunt", "jacks", "spin", "robot", "disco", "hooray", "cancan", "laugh");

    /** taunt: a teasing sing-song (semitones above F#3, one per beat of 5 ticks; -1 rests). */
    private static final int[] TAUNT_MELODY = {13, 13, 10, 15, 13, 10, -1, -1};

    /** disco: a four-on-the-floor bass line (semitones above F#3, one per beat of 5 ticks). */
    private static final int[] DISCO_BASS = {6, 18, 6, 18, 9, 21, 11, 23};

    /** cancan: a galloping tune (semitones above F#3, one per beat of 5 ticks). */
    private static final int[] CANCAN_MELODY = {6, 13, 13, 15, 13, 11, 11, 15, 18, 22, 20, 18};

    /** think: tick the "?" turns into "!". */
    private static final int THINK_IDEA_TICK = 30;

    /** heart: tick the drawn heart bursts into hearts. */
    private static final int HEART_BURST_TICK = 30;

    private static final int HEART_POINTS = 36;
    private static final Particle.DustOptions HEART_DUST =
            new Particle.DustOptions(Color.fromRGB(0xFF5C8A), 0.9f);

    /** dance: a little sea-shanty line (semitones above F#3, one per beat of 5 ticks). */
    private static final int[] DANCE_MELODY = {13, 13, 15, 17, 18, 17, 15, 13, 10, 13, 15, 13};

    /** dance: bass line (one per 10 ticks). */
    private static final int[] DANCE_BASS = {6, 6, 11, 11, 13, 6};

    /** sit: how long to wait for the player to let go of Shift (Shift+F quick key). */
    private static final int SIT_WAIT_TICKS = 40;

    /** nap · sit: how far the player may drift before the emote ends (blocks, squared). */
    private static final double DRIFT_SQ = 0.3 * 0.3;

    private EmoteMotions() {}

    /** Ticks a motion lasts (held motions: their longest time). */
    static int length(String motion, ShopSettings.Emote cfg) {
        Integer posed = POSED.get(motion);
        if (posed != null) {
            return posed;
        }
        return switch (motion) {
            case "big_catch" -> CATCH_TICKS;
            case "cheer" -> CHEER_TICKS;
            case "clap" -> CLAP_TICKS;
            case "dance" -> DANCE_TICKS;
            case "heart" -> HEART_TICKS;
            case "think" -> THINK_TICKS;
            case "shiver" -> SHIVER_TICKS;
            case "fart" -> FART_TICKS;
            case "angry" -> ANGRY_TICKS;
            case "sit" -> cfg.sitMaxSeconds() * 20;
            case "nap" -> cfg.napMaxSeconds() * 20;
            default -> WAVE_TICKS;
        };
    }

    /** Whether a motion can start where the player is (sit and nap need solid ground). */
    @SuppressWarnings("deprecation") // client-reported on-ground is enough for a cosmetic pose
    static boolean canStart(Player player, String motion) {
        if (!motion.equals("sit") && !motion.equals("nap")) {
            return true;
        }
        return player.isOnGround()
                && !player.isInsideVehicle()
                && !player.isGliding()
                && !player.isSwimming()
                && !player.isFlying()
                && !player.isSleeping();
    }

    /** Plays one tick of the motion; false ends it (the player left a held motion). */
    static boolean tick(EmoteRun run) {
        Player p = run.player;
        int t = run.tick;
        if (posed(run.motion)) {
            return posed(run);
        }
        switch (run.motion) {
            case "big_catch" -> bigCatch(run);
            case "cheer" -> cheer(p, t);
            case "clap" -> clap(p, t);
            case "dance" -> dance(p, t);
            case "heart" -> heart(p, t);
            case "think" -> think(run);
            case "shiver" -> shiver(p, t);
            case "fart" -> fart(p, t);
            case "angry" -> angry(p, t);
            case "sit" -> {
                return sit(run);
            }
            case "nap" -> {
                return nap(run);
            }
            default -> wave(p, t);
        }
        return true;
    }

    /** Undoes what the motion changed on the player (pose, sneaking, freezing). */
    static void restore(EmoteRun run) {
        Player p = run.player;
        if (posed(run.motion)) {
            EmoteBody model = run.model;
            if (model != null) {
                model.remove();
                run.model = null;
                NapBody.getUp(run);
                if (p.isOnline()) {
                    // Gives the player's own client back the hand items hidden by hideHands
                    p.updateInventory();
                }
            } else {
                p.setSneaking(p.getCurrentInput().isSneak());
            }
            return;
        }
        switch (run.motion) {
            case "nap" -> NapBody.getUp(run);
            case "dance", "fart" -> p.setSneaking(p.getCurrentInput().isSneak());
            case "shiver" -> {
                p.lockFreezeTicks(false);
                p.setFreezeTicks(0);
            }
            default -> {}
        }
    }

    // ------------------------------------------------------------------ helpers

    /** The player's location (never null for an online player). */
    static Location where(Player player) {
        return Objects.requireNonNull(player.getLocation());
    }

    /** The horizontal direction the player faces (unit length). */
    private static Vector facing(Player player) {
        Vector dir = player.getEyeLocation().getDirection().setY(0);
        if (dir.lengthSquared() < 1.0e-6) {
            dir = new Vector(0, 0, 1);
        }
        return dir.normalize();
    }

    /** A point in front of the player, offset to their right and up from the eyes (blocks). */
    private static Location ahead(Player player, double forward, double right, double up) {
        Vector dir = facing(player);
        Vector side = new Vector(-dir.getZ(), 0, dir.getX());
        return player.getEyeLocation()
                .add(dir.multiply(forward))
                .add(side.multiply(right))
                .add(0, up, 0);
    }

    private static void sound(Player player, Sound sound, float volume, float pitch) {
        player.getWorld().playSound(where(player), sound, volume, pitch);
    }

    /** Note-block pitch for a semitone count above the instrument's lowest note (0..24). */
    private static float notePitch(int semitones) {
        return (float) Math.pow(2.0, (semitones - 12) / 12.0);
    }

    /** A floating text mark (think "?", nap "Zzz"), visible to everyone, never saved. */
    static TextDisplay spawnMark(Player player, Component text, double up) {
        return spawnMark(player, text, up, 1.6f, true);
    }

    /** A mark of its own size; glyph marks (the quest marker pictures) go without a shadow. */
    static TextDisplay spawnMark(
            Player player, Component text, double up, float scale, boolean shadowed) {
        Location at = where(player).add(0, up, 0);
        return player.getWorld()
                .spawn(
                        at,
                        TextDisplay.class,
                        d -> {
                            d.setPersistent(false);
                            d.text(text);
                            d.setBillboard(Display.Billboard.CENTER);
                            d.setBackgroundColor(Color.fromARGB(0));
                            d.setShadowed(shadowed);
                            d.setTeleportDuration(1);
                            d.setTransformation(
                                    new Transformation(
                                            new Vector3f(),
                                            new Quaternionf(),
                                            new Vector3f(scale, scale, scale),
                                            new Quaternionf()));
                        });
    }

    // ------------------------------------------------------------------ timed motions

    private static void wave(Player player, int t) {
        if (t % 6 == 0 && t <= 18) {
            if ((t / 6) % 2 == 0) {
                player.swingMainHand();
            } else {
                player.swingOffHand();
            }
        }
        if (t % 3 == 0) {
            double sweep = Math.sin(t * 0.35) * 0.5;
            player.getWorld()
                    .spawnParticle(
                            Particle.SPLASH, ahead(player, 0.5, sweep, 0.4), 6, 0.1, 0.1, 0.1, 0.0);
        }
        if (t == 0 || t == 12) {
            sound(player, Sound.BLOCK_NOTE_BLOCK_CHIME, 0.8f, t == 0 ? 1.2f : 1.5f);
        }
        if (t == 6) {
            sound(player, Sound.ENTITY_PLAYER_SPLASH, 0.4f, 1.6f);
        }
    }

    private static void cheer(Player player, int t) {
        if (t % 8 == 0 && t <= 16) {
            player.swingMainHand();
            player.swingOffHand();
        }
        if (t % 4 == 0) {
            Location top = where(player).add(0, player.getHeight() + 0.4, 0);
            player.getWorld().spawnParticle(Particle.FIREWORK, top, 4, 0.3, 0.2, 0.3, 0.02);
        }
        if (t == 0) {
            sound(player, Sound.ENTITY_PLAYER_LEVELUP, 0.6f, 1.4f);
        }
        if (t == 10) {
            sound(player, Sound.ENTITY_FIREWORK_ROCKET_TWINKLE, 0.7f, 1.2f);
        }
    }

    /** big_catch: the held Harbor fish (else shop.yml emote.fish_model) lifted over the head. */
    static ItemDisplay spawnFish(Player player, ShopSettings.Emote cfg) {
        ItemStack held = player.getInventory().getItemInMainHand();
        @Nullable Key heldModel =
                held.isEmpty() ? null : held.getData(DataComponentTypes.ITEM_MODEL);
        ItemStack fish;
        if (heldModel != null
                && heldModel.namespace().equals("harbor")
                && heldModel.value().startsWith("fish/")) {
            fish = held.asOne();
        } else {
            fish = new ItemStack(Material.COD);
            ItemModels.apply(fish, cfg.fishModel());
        }
        Location at = where(player).add(0, player.getHeight() + 0.2, 0);
        return player.getWorld()
                .spawn(
                        at,
                        ItemDisplay.class,
                        d -> {
                            d.setPersistent(false);
                            d.setItemStack(fish);
                            d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
                            d.setBillboard(Display.Billboard.FIXED);
                            d.setTeleportDuration(1);
                            d.setInterpolationDuration(1);
                        });
    }

    private static void bigCatch(EmoteRun run) {
        Player player = run.player;
        int t = run.tick;
        ItemDisplay prop = run.prop;
        if (prop != null && prop.isValid()) {
            double lift = t < 10 ? 0.2 + 0.7 * t / 10.0 : 0.9 + 0.05 * Math.sin(t * 0.5);
            Location at = where(player).add(0, player.getHeight() + lift, 0);
            at.setYaw(where(player).getYaw() + 90);
            at.setPitch(0);
            prop.teleport(at);
            float wiggle = t < 10 ? 0f : (float) (0.35 * Math.sin(t * 0.8));
            prop.setInterpolationDelay(0);
            prop.setTransformation(
                    new Transformation(
                            new Vector3f(),
                            new Quaternionf(new AxisAngle4f(wiggle, 0, 0, 1)),
                            new Vector3f(1.2f, 1.2f, 1.2f),
                            new Quaternionf()));
        }
        if (t == 0 || t == 10) {
            player.swingMainHand();
            player.swingOffHand();
        }
        if (t == 0) {
            sound(player, Sound.ENTITY_PLAYER_SPLASH, 0.7f, 1.2f);
        }
        if (t == 10) {
            Location top = where(player).add(0, player.getHeight() + 0.9, 0);
            player.getWorld().spawnParticle(Particle.SPLASH, top, 30, 0.4, 0.2, 0.4, 0.0);
            player.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, top, 8, 0.5, 0.3, 0.5, 0.0);
            sound(player, Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.6f);
        }
    }

    /** clap: quick alternating hand swings in front of the chest with a crisp snap each. */
    private static void clap(Player player, int t) {
        if (t % 4 != 0 || t > 24) {
            return;
        }
        if ((t / 4) % 2 == 0) {
            player.swingMainHand();
        } else {
            player.swingOffHand();
        }
        player.getWorld()
                .spawnParticle(
                        Particle.CRIT, ahead(player, 0.45, 0, -0.55), 4, 0.05, 0.05, 0.05, 0.15);
        sound(player, Sound.BLOCK_NOTE_BLOCK_SNARE, 0.7f, 1.5f + 0.1f * ((t / 4) % 3));
        if (t == 24) {
            sound(player, Sound.ENTITY_PLAYER_LEVELUP, 0.35f, 1.8f);
        }
    }

    /** dance: bobbing on the beat (sneak), arm swings, notes and a shanty on note blocks. */
    private static void dance(Player player, int t) {
        boolean beat = t % 5 == 0;
        boolean canBob =
                !player.isInsideVehicle()
                        && !player.isFlying()
                        && !player.isGliding()
                        && !player.isSwimming();
        if (beat && canBob) {
            // Server-side sneak shows the crouch to others; the last beat stands back up.
            player.setSneaking(t < DANCE_TICKS - 5 && (t / 5) % 2 == 0);
        }
        if (t % 10 == 0) {
            if ((t / 10) % 2 == 0) {
                player.swingMainHand();
            } else {
                player.swingOffHand();
            }
        }
        if (beat) {
            int step = t / 5;
            Location top =
                    where(player)
                            .add(
                                    0.35 * Math.sin(step * 1.3),
                                    player.getHeight() + 0.35,
                                    0.35 * Math.cos(step * 1.3));
            // NOTE with count 0: offsetX is the note colour (0..1).
            player.getWorld().spawnParticle(Particle.NOTE, top, 0, (step % 24) / 24.0, 0, 0, 1);
            int note = DANCE_MELODY[step % DANCE_MELODY.length];
            sound(player, Sound.BLOCK_NOTE_BLOCK_HARP, 0.7f, notePitch(note));
        }
        if (t % 10 == 0) {
            int bass = DANCE_BASS[(t / 10) % DANCE_BASS.length];
            sound(player, Sound.BLOCK_NOTE_BLOCK_BASS, 0.8f, notePitch(bass));
        }
    }

    /** heart: a pink heart drawn in the air in front, then bursting into hearts. */
    private static void heart(Player player, int t) {
        if (t == 0) {
            player.swingMainHand();
            sound(player, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.9f, 1.4f);
        }
        Vector dir = facing(player);
        Vector side = new Vector(-dir.getZ(), 0, dir.getX());
        Location center = ahead(player, 1.0, 0, 0.1);
        if (t < HEART_BURST_TICK && t % 2 == 0) {
            // Pops in over the first 10 ticks; the classic heart curve is 32 x 30 units.
            double scale = 0.032 * Math.min(1.0, 0.4 + t / 10.0);
            World world = player.getWorld();
            for (int i = 0; i < HEART_POINTS; i++) {
                double a = 2 * Math.PI * i / HEART_POINTS;
                double x = 16 * Math.pow(Math.sin(a), 3);
                double y =
                        13 * Math.cos(a)
                                - 5 * Math.cos(2 * a)
                                - 2 * Math.cos(3 * a)
                                - Math.cos(4 * a);
                Location point =
                        center.clone().add(side.clone().multiply(x * scale)).add(0, y * scale, 0);
                world.spawnParticle(Particle.DUST, point, 1, 0, 0, 0, 0, HEART_DUST);
            }
        }
        if (t == HEART_BURST_TICK) {
            player.getWorld().spawnParticle(Particle.HEART, center, 8, 0.4, 0.3, 0.4, 0);
            sound(player, Sound.BLOCK_NOTE_BLOCK_BELL, 0.8f, 1.6f);
        }
    }

    /** think: a bobbing "?" over the head that turns into "!" with a ding. */
    private static void think(EmoteRun run) {
        Player player = run.player;
        int t = run.tick;
        TextDisplay mark = run.mark;
        if (mark != null && mark.isValid()) {
            mark.teleport(
                    where(player).add(0, player.getHeight() + 0.45 + 0.06 * Math.sin(t * 0.3), 0));
        }
        if (t == 0) {
            sound(player, Sound.ENTITY_VILLAGER_AMBIENT, 0.5f, 1.1f);
        }
        if (t == THINK_IDEA_TICK) {
            Component next = run.markNext;
            if (mark != null && mark.isValid() && next != null) {
                mark.text(next);
            }
            Location top = where(player).add(0, player.getHeight() + 0.5, 0);
            player.getWorld().spawnParticle(Particle.END_ROD, top, 10, 0.2, 0.2, 0.2, 0.05);
            sound(player, Sound.BLOCK_NOTE_BLOCK_PLING, 0.8f, 1.8f);
            player.swingMainHand();
        }
    }

    /** shiver: the vanilla frozen shake (others see the player tremble) with snowflakes. */
    private static void shiver(Player player, int t) {
        if (t == 0) {
            // Fully frozen makes the client shake the model; locked so it does not thaw early.
            // Freeze damage is cancelled by EmoteManager while this runs.
            player.setFreezeTicks(player.getMaxFreezeTicks());
            player.lockFreezeTicks(true);
            sound(player, Sound.BLOCK_POWDER_SNOW_BREAK, 0.8f, 1.2f);
        }
        if (t % 2 == 0) {
            Location body = where(player).add(0, player.getHeight() * 0.6, 0);
            player.getWorld().spawnParticle(Particle.SNOWFLAKE, body, 3, 0.3, 0.5, 0.3, 0.01);
        }
        if (t % 5 == 0) {
            sound(player, Sound.BLOCK_POWDER_SNOW_STEP, 0.6f, 1.8f);
        }
        if (t == 20 || t == 36) {
            player.getWorld()
                    .spawnParticle(
                            Particle.CLOUD,
                            ahead(player, 0.35, 0, -0.15),
                            3,
                            0.05,
                            0.05,
                            0.05,
                            0.01);
        }
    }

    /** fart: crouches (sneak), then a yellow noxious gas puffs out behind with a low toot. */
    private static void fart(Player player, int t) {
        boolean canCrouch =
                !player.isInsideVehicle()
                        && !player.isFlying()
                        && !player.isGliding()
                        && !player.isSwimming();
        if (t == 0 && canCrouch) {
            player.setSneaking(true);
        }
        if (t == 30 && canCrouch) {
            player.setSneaking(player.getCurrentInput().isSneak());
        }
        if (t == 8 || t == 14) {
            boolean big = t == 8;
            Location seat = where(player).add(facing(player).multiply(-0.45)).add(0, 0.6, 0);
            player.getWorld()
                    .spawnParticle(
                            Particle.NOXIOUS_GAS, seat, big ? 10 : 5, 0.15, 0.12, 0.15, 0.01);
            sound(player, Sound.BLOCK_NOTE_BLOCK_DIDGERIDOO, big ? 0.9f : 0.6f, big ? 0.5f : 0.6f);
            if (big) {
                sound(player, Sound.BLOCK_POTENT_SULFUR_NOXIOUS_GAS, 0.7f, 1.0f);
            }
        }
    }

    /**
     * angry: keeps punching with the right hand (the attack swing) with angry-villager puffs over
     * the head and a grumble.
     */
    private static void angry(Player player, int t) {
        if (t % 6 == 0 && t <= 30) { // one full 6-tick swing after another
            player.swingMainHand();
        }
        if (t % 8 == 0 && t <= 32) {
            Location top = where(player).add(0, player.getHeight() + 0.3, 0);
            player.getWorld().spawnParticle(Particle.ANGRY_VILLAGER, top, 2, 0.3, 0.15, 0.3, 0);
        }
        if (t == 0) {
            sound(player, Sound.ENTITY_VILLAGER_NO, 0.8f, 0.8f);
        }
        if (t == 12) {
            sound(player, Sound.ENTITY_PIGLIN_ANGRY, 0.5f, 1.3f);
        }
    }

    /** Whether a motion is played on the Model Engine body. */
    static boolean posed(String motion) {
        return POSED.containsKey(motion);
    }

    /**
     * A posed motion. With Model Engine the player's body is swapped for the posed model ({@link
     * EmoteBody}), which stays where the emote began, so walking off ends it. Without it: sneak
     * bobbing (the dances) and arm swings. Both with the motion's sounds and particles.
     */
    private static boolean posed(EmoteRun run) {
        Player player = run.player;
        int t = run.tick;
        if (run.model != null) {
            if (!stayed(run)) {
                return false;
            }
            if (t % 5 == 0) {
                // Players who came into view meanwhile get the hidden equipment too, and the
                // body follows a hotbar scroll or a cosmetic change (the player's own client
                // draws a newly selected item in the invisible hand until it is hidden again)
                NapBody.hideEquipment(player);
                NapBody.hideHands(player);
                OutfitManager.BodyItems items = run.bodyItems.apply(player);
                EmoteBody model = run.model;
                if (items != null && model != null) {
                    model.dress(items);
                }
            }
        } else {
            boolean canBob =
                    BOBBING.contains(run.motion)
                            && !player.isInsideVehicle()
                            && !player.isFlying()
                            && !player.isGliding()
                            && !player.isSwimming();
            if (t % 5 == 0 && canBob) {
                player.setSneaking(t < run.length - 5 && (t / 5) % 2 == 0);
            }
            if (t % 10 == 0) {
                player.swingMainHand();
            }
        }
        posedFx(player, run.motion, t);
        return true;
    }

    /** Sounds and particles of the posed motions (note block tunes of our own). */
    private static void posedFx(Player player, String motion, int t) {
        Location top = where(player).add(0, player.getHeight() + 0.3, 0);
        World world = player.getWorld();
        switch (motion) {
            case "taunt" -> {
                if (t % 5 == 0) {
                    int note = TAUNT_MELODY[(t / 5) % TAUNT_MELODY.length];
                    if (note >= 0) {
                        sound(player, Sound.BLOCK_NOTE_BLOCK_FLUTE, 0.8f, notePitch(note));
                    }
                }
                if (t % 10 == 0) {
                    sound(player, Sound.BLOCK_WOOL_STEP, 0.6f, 1.3f);
                }
            }
            case "salute" -> {
                if (t == 5) {
                    sound(player, Sound.BLOCK_NOTE_BLOCK_SNARE, 0.8f, 1.2f);
                    sound(player, Sound.BLOCK_NOTE_BLOCK_BIT, 0.6f, notePitch(18));
                }
            }
            case "bow" -> {
                if (t == 8 || t == 30) {
                    sound(player, Sound.BLOCK_WOOL_STEP, 0.6f, t == 8 ? 0.8f : 1.1f);
                }
            }
            case "jacks", "hooray" -> {
                if (t % 8 == 0) {
                    sound(player, Sound.BLOCK_WOOL_STEP, 0.7f, 1.2f);
                }
                if (motion.equals("hooray") && t % 16 == 0) {
                    world.spawnParticle(Particle.FIREWORK, top, 4, 0.3, 0.2, 0.3, 0.02);
                    sound(player, Sound.ENTITY_PLAYER_LEVELUP, 0.4f, 1.6f);
                }
            }
            case "flex" -> {
                if (t % 15 == 7) {
                    sound(player, Sound.ENTITY_PLAYER_ATTACK_STRONG, 0.7f, 0.8f);
                    world.spawnParticle(Particle.CRIT, top, 5, 0.5, 0.1, 0.3, 0.1);
                }
            }
            case "shrug" -> {
                if (t == 6) {
                    sound(player, Sound.ENTITY_VILLAGER_AMBIENT, 0.6f, 1.3f);
                }
            }
            case "facepalm" -> {
                if (t == 6) {
                    sound(player, Sound.ENTITY_PLAYER_ATTACK_WEAK, 0.8f, 1.1f);
                }
                if (t == 20) {
                    sound(player, Sound.ENTITY_VILLAGER_NO, 0.6f, 0.9f);
                }
            }
            case "laugh" -> {
                if (t % 10 == 0) {
                    sound(player, Sound.ENTITY_VILLAGER_YES, 0.6f, 1.5f + 0.1f * ((t / 10) % 3));
                }
                if (t % 20 == 10) {
                    world.spawnParticle(Particle.HAPPY_VILLAGER, top, 3, 0.3, 0.2, 0.3, 0);
                }
            }
            case "spin" -> {
                if (t % 10 == 0) {
                    sound(player, Sound.BLOCK_NOTE_BLOCK_CHIME, 0.7f, notePitch(8 + 2 * (t / 10)));
                    world.spawnParticle(Particle.END_ROD, top, 2, 0.4, 0.1, 0.4, 0.01);
                }
            }
            case "robot" -> {
                if (t % 20 == 17) {
                    sound(player, Sound.BLOCK_PISTON_EXTEND, 0.35f, 1.6f);
                }
                if (t % 10 == 0) {
                    sound(
                            player,
                            Sound.BLOCK_NOTE_BLOCK_BIT,
                            0.6f,
                            notePitch(t % 20 == 0 ? 6 : 13));
                }
            }
            case "cry" -> {
                if (t % 4 == 0) {
                    world.spawnParticle(
                            Particle.FALLING_WATER,
                            where(player).add(0, player.getHeight() - 0.35, 0),
                            2,
                            0.25,
                            0.05,
                            0.25,
                            0);
                }
                if (t % 20 == 2) {
                    sound(player, Sound.ENTITY_GHAST_AMBIENT, 0.25f, 1.9f);
                }
            }
            case "point" -> {
                if (t == 4) {
                    sound(player, Sound.BLOCK_NOTE_BLOCK_PLING, 0.7f, notePitch(18));
                }
            }
            case "disco" -> {
                if (t % 5 == 0) {
                    int beat = t / 5;
                    sound(
                            player,
                            Sound.BLOCK_NOTE_BLOCK_BASS,
                            0.8f,
                            notePitch(DISCO_BASS[beat % DISCO_BASS.length]));
                    sound(player, Sound.BLOCK_NOTE_BLOCK_HAT, 0.5f, beat % 2 == 0 ? 1.0f : 1.4f);
                    // NOTE with count 0: offsetX is the note colour (0..1)
                    world.spawnParticle(Particle.NOTE, top, 0, (beat % 24) / 24.0, 0, 0, 1);
                }
            }
            case "cancan" -> {
                if (t % 5 == 0) {
                    int note = CANCAN_MELODY[(t / 5) % CANCAN_MELODY.length];
                    sound(player, Sound.BLOCK_NOTE_BLOCK_XYLOPHONE, 0.7f, notePitch(note));
                }
                if (t % 10 == 5) {
                    sound(player, Sound.BLOCK_WOOL_STEP, 0.6f, 1.3f);
                }
            }
            default -> {}
        }
    }

    // ------------------------------------------------------------------ held motions

    /** Whether the player stayed where the held motion began. */
    private static boolean stayed(EmoteRun run) {
        Location now = where(run.player);
        Location from = run.origin;
        if (!Objects.equals(now.getWorld(), from.getWorld())) {
            return false;
        }
        double dx = now.getX() - from.getX();
        double dz = now.getZ() - from.getZ();
        return dx * dx + dz * dz <= DRIFT_SQ && Math.abs(now.getY() - from.getY()) <= 0.4;
    }

    /**
     * sit: rides an invisible seat placed at the feet, so others see the vanilla sitting pose on
     * the spot. Shift (the vanilla dismount) stands up; removing the seat drops the player back on
     * the same spot.
     */
    private static boolean sit(EmoteRun run) {
        Player player = run.player;
        ItemDisplay seat = run.seat;
        if (seat != null) {
            return seat.isValid() && seat.equals(player.getVehicle());
        }
        if (player.getCurrentInput().isSneak()) {
            // Started with Shift+F: Shift would dismount at once, so wait for it to be let go.
            return run.tick < SIT_WAIT_TICKS;
        }
        if (!stayed(run) || !canStart(player, "sit")) {
            return false;
        }
        Location at = run.origin.clone();
        at.setPitch(0);
        ItemDisplay spawned =
                player.getWorld().spawn(at, ItemDisplay.class, d -> d.setPersistent(false));
        run.seat = spawned;
        if (!spawned.addPassenger(player)) {
            return false;
        }
        sound(player, Sound.BLOCK_WOOL_STEP, 0.7f, 0.9f);
        return true;
    }

    /**
     * nap: the player lies on the ground in a Mannequin's body ({@link NapBody}) with a "Zzz" above
     * the head and a soft snore. Shift gets up; started with Shift+F, waits for Shift to be let go
     * first.
     */
    private static boolean nap(EmoteRun run) {
        Player player = run.player;
        int t = run.tick;
        ItemDisplay seat = run.seat;
        if (seat == null) {
            if (player.getCurrentInput().isSneak()) {
                return run.tick < SIT_WAIT_TICKS;
            }
            if (!stayed(run)
                    || !canStart(player, "nap")
                    || !NapBody.lieDown(run, run.looks.apply(player))) {
                return false;
            }
            sound(player, Sound.BLOCK_WOOL_STEP, 0.7f, 0.7f);
        } else if (!seat.isValid() || !seat.equals(player.getVehicle())) {
            return false;
        }
        if (t % 20 == 0) {
            // Players who came into view meanwhile get the hidden equipment too
            NapBody.hideEquipment(player);
        }
        TextDisplay mark = run.mark;
        if (mark != null && mark.isValid()) {
            mark.teleport(
                    NapBody.head(run.origin).add(0, NapBody.MARK_UP + 0.1 * Math.sin(t * 0.15), 0));
        }
        if (t % 40 == 10) {
            sound(player, Sound.ENTITY_FOX_SLEEP, 0.6f, 0.8f);
        }
        return true;
    }
}
