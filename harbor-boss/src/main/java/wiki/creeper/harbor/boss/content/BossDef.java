package wiki.creeper.harbor.boss.content;

import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.ContentType;
import wiki.creeper.harbor.common.content.ParseContext;
import wiki.creeper.harbor.common.id.BossId;
import wiki.creeper.harbor.common.id.FishId;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.ItemId;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.common.id.RigId;
import wiki.creeper.harbor.common.model.Keyed;
import wiki.creeper.harbor.common.rig.Vec3;
import wiki.creeper.harbor.common.yaml.YamlNode;

/**
 * Boss definition (bosses/*.yml, docs 20 10.3). Empty values (0 or −1) take the type default from
 * balance.yml {@code boss.types.<type>}. A running encounter keeps the definition from its start
 * (reloads do not change it, 10.6).
 *
 * <pre>
 * - id: boss/swamp_catfish
 *   name: "&lt;dark_green&gt;Lord of the Swamp 'That One' (그놈)"
 *   type: intro
 *   goal: capture
 *   region: region/harbor
 *   arena: {mode: field, world: harbor_main, slots: [{center: [180, 62, -220], radius: 20}],
 *           deck: {spawn: [0, 1, 0], boss: [0, -1, -12], wheel: [0, 1, 3], repair: [[-2, 1, 0]]}}
 *   party: {min: 1, max: 2, base: 1}
 *   hp: {base: 2000}
 *   rig: rig/boss/gnome
 *   parts: [{id: head, bone: head, weakpoint: true}, {id: tail, bone: tail_2, armor: true}]
 *   hull: {max: 100, repair_per_action: 10}
 *   phases: [{id: hook}, {id: counter, patterns: [mud_spit]}, {id: final_tug, enter: {hp_below: 0.2}}]
 *   patterns: [{id: mud_spit, telegraph: {shape: circle, size: 4}, effect: {hull_damage: 8}}]
 *   fish: fish/swamp_catfish
 *   loot: {drops: [{item: item/material/boss_scale, chance: 1.0, count: 2}], gold: {min: 300, max: 300}}
 *   summon: {item: item/boss/summon_swamp_catfish, cooldown: 600}
 * </pre>
 *
 * @param story story fight (proposed: no loot, records or weekly count; 10.1 Lord of the Trench
 *     calming fight)
 * @param timeLimitSeconds 0 means the type default
 * @param rigScale rig size multiplier (proposed)
 * @param fish linked boss fish (guaranteed catch; collection only if it is a release_only fish)
 */
public record BossDef(
        BossId id,
        String name,
        BossType type,
        Goal goal,
        RegionId region,
        boolean story,
        Arena arena,
        PartyRule party,
        Hp hp,
        int timeLimitSeconds,
        RigId rig,
        double rigScale,
        List<Part> parts,
        Hull hull,
        List<PhaseDef> phases,
        List<PatternDef> patterns,
        @Nullable FishId fish,
        Loot loot,
        @Nullable Summon summon,
        Presentation presentation,
        FxTheme fx,
        @Nullable BossMechanic mechanic)
        implements wiki.creeper.harbor.season.api.HallOfFameEntry.NamedSubject {

    /** Hit part cap (proposed value, docs 20 10.3). */
    public static final int MAX_HIT_PARTS = 8;

    /** Rig part cap ('8. System details' chapter 12). */
    public static final int MAX_RIG_PARTS = 30;

    /**
     * Goal: capture or calm (Lord of the Trench and Verdigris Thunderfish use a rage gauge instead
     * of HP).
     */
    public enum Goal implements Keyed {
        CAPTURE,
        CALM;

        @Override
        public String key() {
            return Keyed.keyOf(this);
        }
    }

    /** Arena mode (docs 20 10.4). */
    public enum ArenaMode implements Keyed {
        /**
         * Fixed deck slot inside a main server region. The boss is visible to party members only.
         */
        FIELD,
        /** Arena cell on an instance server (raids). */
        INSTANCE,
        /** Fixed location on the main server, visible to everyone (world boss). */
        WORLD,
        /**
         * Boss room of a dungeon run (proposed): started by the dungeon at the room's arena marker
         * for the run's party; no slots, never summoned.
         */
        DUNGEON;

        @Override
        public String key() {
            return Keyed.keyOf(this);
        }
    }

    /** One arena slot. center is in world coordinates, radius is the boundary radius (blocks). */
    public record Slot(Vec3 center, double radius) {}

    /**
     * Fixed deck structure (coordinates relative to the slot center).
     *
     * @param spawn deck position where party members stand
     * @param boss boss spawn position
     * @param wheel helm Interaction position (captain dodging; no dodge input if absent)
     * @param repair damaged spots (mechanic repairs)
     * @param gun deck harpoon guns the mechanic loads and fires (proposed)
     */
    public record Deck(
            Vec3 spawn, Vec3 boss, @Nullable Vec3 wheel, List<Vec3> repair, List<Vec3> gun) {}

    /**
     * Arena platform placed for the fight (proposed): a structure file under content/structures/.
     *
     * @param file structure path without the extension (boss/wreck_deck)
     * @param origin corner of the structure relative to the slot center
     */
    public record ArenaStructure(String file, Vec3 origin) {}

    /**
     * @param structure platform placed at the slot center when a fight starts and removed
     *     afterwards; null: whatever is built there (or the temporary deck)
     * @param moving the structure floats as a moving deck (display blocks over invisible colliders:
     *     it bobs, tilts and turns, proposed)
     */
    public record Arena(
            ArenaMode mode,
            String world,
            List<Slot> slots,
            Deck deck,
            @Nullable ArenaStructure structure,
            boolean moving) {}

    /**
     * @param base balance reference party size (reference value for HP scaling)
     */
    public record PartyRule(int min, int max, int base) {}

    /**
     * @param perPlayerRate HP increase per player. Negative means the type default
     */
    public record Hp(double base, double perPlayerRate) {}

    /**
     * Hit part. The hitbox size comes from the rig bone's hitbox (so the rig and boss definition
     * stay in sync).
     *
     * @param weakpoint part that glows during weak point exposure and takes a 3.0 damage multiplier
     * @param armor hard part (damage multiplier 0.2)
     */
    public record Part(String id, String bone, boolean weakpoint, boolean armor) {}

    /**
     * Ship durability.
     *
     * @param repairPerAction amount restored per repair kit use
     */
    public record Hull(int max, int repairPerAction) {}

    /** Phase kind (docs 20 10.4 state machine). */
    public enum PhaseKind implements Keyed {
        HOOK,
        COUNTER,
        FINAL_TUG;

        @Override
        public String key() {
            return Keyed.keyOf(this);
        }
    }

    /**
     * Final tug-of-war settings. 0 means the balance.yml boss.qte default.
     *
     * @param rounds number of rounds (default 3)
     * @param inputs inputs per round (default 4)
     * @param windowTicks time limit per input (default 20 ticks = 1.0s)
     * @param pass round success ratio (default 0.6)
     */
    public record Qte(int rounds, int inputs, int windowTicks, double pass) {
        public static final Qte DEFAULT = new Qte(0, 0, 0, 0);
    }

    /**
     * One phase.
     *
     * @param hpBelow entry condition (final_tug: HP ratio at or below this value). 0 means no
     *     condition
     * @param patterns pattern IDs chosen in this phase
     * @param patternGapTicks minimum gap between patterns (0 means the type default)
     * @param weakIntervalTicks weak point exposure interval (counter, 0 means the default)
     * @param weakTicks weak point exposure duration (counter, 0 means the default)
     * @param hookTicks safe-zone hold time to fill the hook gauge from 0 to 100% (hook, 0 means the
     *     default)
     * @param stages counter only: HP-threshold stages in order of falling HP (proposed), empty for
     *     none
     * @param assist hook only: crew duties of the hook phase (proposed), null for none
     */
    public record PhaseDef(
            PhaseKind kind,
            double hpBelow,
            List<String> patterns,
            int patternGapTicks,
            int weakIntervalTicks,
            int weakTicks,
            int hookTicks,
            Qte qte,
            List<Stage> stages,
            @Nullable HookAssistDef assist) {

        public PhaseDef {
            stages = List.copyOf(stages);
        }

        public PhaseDef(
                PhaseKind kind,
                double hpBelow,
                List<String> patterns,
                int patternGapTicks,
                int weakIntervalTicks,
                int weakTicks,
                int hookTicks,
                Qte qte,
                List<Stage> stages) {
            this(
                    kind,
                    hpBelow,
                    patterns,
                    patternGapTicks,
                    weakIntervalTicks,
                    weakTicks,
                    hookTicks,
                    qte,
                    stages,
                    null);
        }

        public PhaseDef(
                PhaseKind kind,
                double hpBelow,
                List<String> patterns,
                int patternGapTicks,
                int weakIntervalTicks,
                int weakTicks,
                int hookTicks,
                Qte qte) {
            this(
                    kind,
                    hpBelow,
                    patterns,
                    patternGapTicks,
                    weakIntervalTicks,
                    weakTicks,
                    hookTicks,
                    qte,
                    List.of());
        }
    }

    /**
     * One HP-threshold stage of the counter phase (proposed; replaces the old single enrage block).
     * Once HP falls to hpBelow the boss stops attacking for a short pause, roars and announces the
     * stage, then fights with the changed pool. Stages stack in order: each one edits the pool left
     * by the previous one, and the last non-zero gap, weak interval and fx theme win. Entered
     * stages stay entered (a failed tug that restores HP above the line does not undo them).
     *
     * <pre>
     * stages:
     *   - {hp_below: 0.7, patterns: [mud_volley], remove: [mud_barrage], pattern_gap: 4, message: swamp_boil}
     *   - {hp_below: 0.4, patterns: [swamp_surge], enraged: true, fx: {grade: 0.6}}
     * </pre>
     *
     * @param patterns pattern IDs added to the counter pool
     * @param remove pattern IDs taken out of the pool (add + remove = replace)
     * @param patternGapTicks gap between patterns from this stage (0 = keep)
     * @param weakIntervalTicks weak point interval from this stage (0 = keep)
     * @param pauseTicks no new pattern for this long after the stage begins (−1 = balance.yml
     *     boss.counter.stage_pause_seconds)
     * @param message message key group under {@code boss.stage.} with title, subtitle and chat
     *     (null = {@code boss.phase.enrage})
     * @param enraged sets the shader and HUD enraged flag
     * @param fx shader theme from this stage (null = keep), unset fields keep the boss theme
     */
    public record Stage(
            double hpBelow,
            List<String> patterns,
            List<String> remove,
            int patternGapTicks,
            int weakIntervalTicks,
            int pauseTicks,
            @Nullable String message,
            boolean enraged,
            @Nullable FxTheme fx) {
        public Stage {
            patterns = List.copyOf(patterns);
            remove = List.copyOf(remove);
        }
    }

    /** Telegraph area shape (docs 20 10.3). */
    public enum Shape implements Keyed {
        CIRCLE,
        LINE,
        CONE,
        RING;

        @Override
        public String key() {
            return Keyed.keyOf(this);
        }
    }

    /** Telegraph area center (proposed). */
    public enum Anchor implements Keyed {
        /** At the feet of a random party member. */
        MEMBER,
        /** Deck center. */
        DECK,
        /** From the boss position toward the deck (line/cone direction). */
        BOSS;

        @Override
        public String key() {
            return Keyed.keyOf(this);
        }
    }

    /**
     * Telegraph. size is the circle/cone radius, line width, or ring outer radius.
     *
     * @param length line length (blocks)
     * @param angle full cone angle (degrees)
     * @param inner ring inner radius
     * @param ticks telegraph time (0 means the type default; ping compensation is added at runtime)
     */
    public record Telegraph(
            Shape shape,
            double size,
            double length,
            double angle,
            double inner,
            int ticks,
            Anchor at) {}

    /** Debuff (personal effect, shown on the action bar). */
    public enum Debuff implements Keyed {
        NONE,
        /** Mud splash (blocks vision). */
        BLIND,
        /** Ink (blindness). */
        DARKNESS,
        SLOW,
        /** Gravity reversal (levitation). */
        LEVITATE,
        /**
         * Control reversal (Void Nebula Fish nebula burst). QTE left/right and forward/back are
         * flipped.
         */
        INVERT;

        @Override
        public String key() {
            return Keyed.keyOf(this);
        }
    }

    /**
     * Pattern effect. Knockback for players in range and ship durability loss; debuffs are personal
     * effects.
     *
     * @param tension value added to anchor tension (proposed, 0-1)
     */
    public record Effect(
            int hullDamage, double knockback, Debuff debuff, int debuffTicks, double tension) {}

    /**
     * One pattern.
     *
     * @param name name shown on the action bar (MiniMessage)
     * @param animation one-shot rig animation (not played if absent)
     * @param charge charge pattern (dodged when the captain steers the opposite way at the helm)
     * @param repeat volley: the telegraph is laid this many times (proposed, 1 = once). Each repeat
     *     picks its target again, so a member-aimed volley follows the player
     * @param repeatIntervalTicks ticks between the repeats
     * @param exposeWeakTicks weak point exposed this long after the pattern resolves (proposed, 0 =
     *     not). A pattern that leaves the boss open rewards dodging it
     * @param fx shader presentation (resource pack, proposed)
     * @param counter how players counter it into a groggy window (proposed, null = no counter)
     */
    public record PatternDef(
            String id,
            String name,
            @Nullable String animation,
            Telegraph telegraph,
            Effect effect,
            int cooldownTicks,
            int weight,
            boolean charge,
            int repeat,
            int repeatIntervalTicks,
            int exposeWeakTicks,
            PatternFx fx,
            @Nullable Counter counter) {

        public PatternDef(
                String id,
                String name,
                @Nullable String animation,
                Telegraph telegraph,
                Effect effect,
                int cooldownTicks,
                int weight,
                boolean charge) {
            this(
                    id,
                    name,
                    animation,
                    telegraph,
                    effect,
                    cooldownTicks,
                    weight,
                    charge,
                    1,
                    0,
                    0,
                    PatternFx.DEFAULT,
                    null);
        }
    }

    /** What players do to counter a pattern (proposed). Only counts in the counter phase. */
    public enum CounterBy implements Keyed {
        /** Charge pattern dodged by the captain at the helm. */
        CAPTAIN_DODGE,
        /**
         * Anchors keep every raised line in the tension safe band for {@code hold} of the telegraph
         * time (and at least one line is up).
         */
        ANCHORS_HOLD,
        /**
         * Harpoon hits on a weakpoint part while the pattern is winding up (any of its telegraphs
         * is up). Interrupts the pattern: its telegraphs and remaining volley shots are cancelled.
         */
        HARPOON_WEAK;

        @Override
        public String key() {
            return Keyed.keyOf(this);
        }
    }

    /**
     * Counter of a pattern (proposed). A countered pattern does no damage and the boss goes groggy:
     * no new patterns, weak point open for the whole window, armor parts take the balance.yml
     * boss.counter.groggy_armor multiplier, and it stops swimming.
     *
     * <pre>
     * counter: {by: harpoon_weak, groggy: 2.5, hits: 1, message: spit_choke}
     * </pre>
     *
     * @param groggyTicks length of the groggy window
     * @param hits harpoon_weak: hits needed (0 = balance.yml boss.counter.interrupt_hits)
     * @param hold anchors_hold: share of the telegraph time to hold (0 = balance.yml
     *     boss.counter.anchor_hold)
     * @param message message key under {@code boss.groggy.} for the chat line (null = the {@code
     *     by} key)
     */
    public record Counter(
            CounterBy by, int groggyTicks, int hits, double hold, @Nullable String message) {}

    /** Look of a telegraph decal drawn by the boss shader (proposed). */
    public enum TelegraphStyle implements Keyed {
        /** Pulsing warning glow. */
        DANGER,
        /** Bubbling mud. */
        MUD,
        /** Churning water with caustics. */
        WATER,
        /** Streaking slash lines along the shape. */
        SLASH,
        /** Crackling electric arcs. */
        STORM,
        /** Frost creeping in from the edge, glowing ice cracks and snow flurries (proposed). */
        FROST,
        /** Spreading ink cloud with curling tendrils (proposed). */
        INK,
        /** Molten cracks, heat shimmer and rising embers (proposed). */
        LAVA,
        /** Swirling nebula and stars spiralling inward (proposed). */
        VOID;

        @Override
        public String key() {
            return Keyed.keyOf(this);
        }
    }

    /** Effect played where a pattern lands (proposed). */
    public enum ImpactStyle implements Keyed {
        NONE,
        /** Expanding shock ring. */
        SHOCK,
        /** Mud burst and stain; players hit get mud on their screen. */
        MUD,
        /** Water surge ring and spray. */
        WAVE,
        /** Bright slash trail along a line. */
        SLASH,
        /** Lightning flash and scorched ring. */
        BOLT,
        /** Ice shatters: a crown of crystal spikes and a crack flash (proposed). */
        SHATTER,
        /** Ink splash that stains and slowly clears (proposed). */
        INK,
        /** Lava geyser column with ember spray and a glowing pool (proposed). */
        ERUPT,
        /** Implosion into a bright core, then a nebula burst that bends the view (proposed). */
        NEBULA;

        @Override
        public String key() {
            return Keyed.keyOf(this);
        }
    }

    /**
     * Shader presentation of a pattern (proposed).
     *
     * @param color decal color (RGB), −1 = the boss theme's warning color
     * @param impactTicks how long the impact effect plays
     */
    public record PatternFx(
            TelegraphStyle telegraph, ImpactStyle impact, int color, int impactTicks) {
        public static final PatternFx DEFAULT =
                new PatternFx(TelegraphStyle.DANGER, ImpactStyle.SHOCK, -1, 14);
    }

    /**
     * Shader theme of a boss (proposed). Colors are RGB.
     *
     * @param primary aura and light color of the boss
     * @param secondary accent (particles, weak point highlight blend)
     * @param warning default telegraph color
     * @param mist low drifting mist over the arena water
     * @param aura glow and light cast around the boss
     * @param grade screen color grade while fighting (0 none … 1 strong)
     */
    public record FxTheme(
            int primary, int secondary, int warning, boolean mist, boolean aura, double grade) {
        public static final FxTheme DEFAULT =
                new FxTheme(0x5CE1E6, 0xFFFFFF, 0xFF3B30, false, true, 0.25);
    }

    /**
     * One drop.
     *
     * @param pity pity target (guaranteed after missing it loot.pity_after times in a row)
     */
    public record Drop(ItemId item, double chance, int countMin, int countMax, boolean pity) {}

    /**
     * Cosmetic drop (proposed): a Harbor-Shop cosmetic granted with this chance on a clear that
     * consumes the weekly loot count. Owners do not roll it again (no duplicates).
     */
    public record CosmeticDrop(HarborId cosmetic, double chance) {}

    /**
     * Loot.
     *
     * @param goldMin clear gold (−1 means the type default)
     * @param topBonus extra rewards for the top 20% by contribution
     * @param pityAfter raid pity (0 means none)
     * @param participation participation reward on failure (1 boss scale)
     * @param title clear title (null if none)
     * @param cosmetics cosmetic drops (granted through Harbor-Shop when it is enabled)
     */
    public record Loot(
            List<Drop> drops,
            long goldMin,
            long goldMax,
            List<Drop> topBonus,
            int pityAfter,
            @Nullable Drop participation,
            @Nullable HarborId title,
            List<CosmeticDrop> cosmetics) {}

    /**
     * Summon bait.
     *
     * @param cooldownSeconds resummon cooldown for the same party leader
     */
    public record Summon(ItemId item, int cooldownSeconds) {}

    /**
     * Presentation.
     *
     * @param intro one-shot rig animation on spawn
     * @param outro cutscene ID after a clear (only when the NPC module is present)
     * @param music sound key played at the start
     * @param roar roar sound key (played at the boss position on spawn, counter and final
     *     tug-of-war; '15. Sound' 4.3, proposed)
     * @param announce server announcement for kills and new records
     */
    public record Presentation(
            @Nullable String intro,
            @Nullable HarborId outro,
            @Nullable String music,
            @Nullable String roar,
            boolean announce) {}

    public static final ContentType.Entries<BossDef> TYPE =
            new ContentType.Entries<>(
                    "boss",
                    List.of("bosses/*.yml"),
                    BossId.PREFIX,
                    BossDef::parse,
                    b -> b.id().id());

    // ------------------------------------------------------------------ Lookup

    public Optional<PhaseDef> phase(PhaseKind kind) {
        return phases.stream().filter(p -> p.kind() == kind).findFirst();
    }

    public Optional<PatternDef> pattern(String patternId) {
        return patterns.stream().filter(p -> p.id().equals(patternId)).findFirst();
    }

    public Optional<Part> partByBone(String bone) {
        return parts.stream().filter(p -> p.bone().equals(bone)).findFirst();
    }

    /**
     * HP ratio for entering the final tug-of-war (if absent, definition checks reject it rather
     * than using a 0.2 proposed value).
     */
    public double finalTugBelow() {
        return phase(PhaseKind.FINAL_TUG).map(PhaseDef::hpBelow).orElse(0.0);
    }

    public boolean isWorld() {
        return arena.mode() == ArenaMode.WORLD;
    }

    // ------------------------------------------------------------------ Parsing

    static BossDef parse(YamlNode node, ParseContext ctx) {
        return BossDefParser.parse(node, ctx);
    }
}
