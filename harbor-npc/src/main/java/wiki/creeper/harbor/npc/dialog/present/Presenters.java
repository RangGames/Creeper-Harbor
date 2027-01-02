package wiki.creeper.harbor.npc.dialog.present;

import io.papermc.paper.entity.LookAnchor;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborSounds;
import wiki.creeper.harbor.core.task.Tasks;
import wiki.creeper.harbor.npc.NpcKeys;
import wiki.creeper.harbor.npc.api.DialogStyle;
import wiki.creeper.harbor.npc.api.Speech;
import wiki.creeper.harbor.npc.content.NpcDef;
import wiki.creeper.harbor.npc.content.Skin;
import wiki.creeper.harbor.npc.entity.NpcManager;

/** One player-local action bar for all conversation styles, including external quest speech. */
public final class Presenters {
    private final NamespacedKey zoom;
    private final HarborApi api;
    private final Plugin plugin;
    private final NpcManager npcs;
    private final Map<UUID, View> views = new HashMap<>();

    private record TurnFor(NpcId npc, DialogueTurn turn) {}

    private final Map<UUID, TurnFor> turns = new HashMap<>();
    private final Set<UUID> openWindows = new HashSet<>();
    private static final String PAGE = "minecraft:item.book.page_turn";

    private void cue(Player p, String key, float volume, float pitch) {
        float level = npcs.balance().dialogCue(volume);
        if (level > 0)
            HarborSounds.play(
                    p, key, HarborSounds.Options.DEFAULT.withVolume(level).withPitch(pitch));
    }

    // A quest handoff may close and reopen a view in the same tick.
    private void closeEndedWindows() {
        var iterator = openWindows.iterator();
        while (iterator.hasNext()) {
            UUID id = iterator.next();
            if (views.containsKey(id)) continue;
            iterator.remove();
            turns.remove(id);
            Player p = Bukkit.getPlayer(id);
            if (p != null && !p.isDead()) cue(p, PAGE, .14f, .82f);
        }
    }

    private static final class View {
        final DialogueLayout layout;
        final @Nullable Frame frame;
        final ArrayDeque<DialogueLayout> queue = new ArrayDeque<>();
        @Nullable Interaction target;
        @Nullable Location focus;
        @Nullable DialogueTurn turn;
        double zoomAmount;
        @Nullable AttributeModifier lens;
        Component cached;
        int until;
        int noteUntil;
        int nextBlink;
        boolean dimClose;
        final ChoiceHotbar keys = new ChoiceHotbar();

        View(DialogueLayout layout, @Nullable Frame frame) {
            this.layout = layout;
            this.frame = frame;
            cached = layout.render();
            noteUntil = Bukkit.getCurrentTick() + 80;
            nextBlink = Bukkit.getCurrentTick() + 12;
        }

        void remove() {
            if (target != null) target.remove();
        }
    }

    public Presenters(Plugin plugin, HarborApi api, Tasks tasks, NpcManager npcs) {
        zoom = new NamespacedKey(plugin, "dialogue_zoom");
        this.api = api;
        this.plugin = plugin;
        this.npcs = npcs;
        var _ = tasks.timer(1, 1, this::follow);
    }

    private static final String TALK = "harbor_dialogue:talk";
    private static final HarborSounds.Options VOICE =
            HarborSounds.Options.DEFAULT.withSource(Sound.Source.NEUTRAL);

    private boolean higherVoice(NpcId npc) {
        return npcs.def(npc).map(NpcDef::skin).map(Skin::slim).orElse(false);
    }

    private String label(String key) {
        return DialogueLayout.plain(api.messages().get("npc.dialog." + key));
    }

    private Component questPrompt(NpcId npc) {
        String key =
                "npc.dialog.quest_prompts."
                        + npc.id().path().substring(NpcId.PREFIX.length()).replace('/', '.');
        return api.messages().get(api.messages().has(key) ? key : "npc.dialog.quest_hud");
    }

    public void show(Player player, Frame frame) {
        show(player, frame, null, 0);
    }

    public void show(Player player, Frame frame, @Nullable Speech speech, int index) {
        View previous = views.remove(player.getUniqueId());
        boolean quests = frame.speaker().equals(api.messages().get("npc.dialog.option.quests"));
        Component speaker = quests ? npcs.displayName(player, frame.npc()) : frame.speaker();
        String title =
                speaker.equals(npcs.displayName(player, frame.npc()))
                        ? npcs.dialogTitle(player, frame.npc())
                        : "";
        boolean directions = speech != null && speech.directionsOnly();
        Component line =
                directions
                        ? Component.text(
                                stripSpeaker(
                                        DialogueLayout.plain(speaker),
                                        DialogueLayout.plain(frame.text())))
                        : frame.text();
        var layout =
                new DialogueLayout(
                        title,
                        quests ? label("option.quests") : "",
                        speaker,
                        quests ? questPrompt(frame.npc()) : line,
                        frame.choices(),
                        label("continue_hud"),
                        label("wheel_hud"),
                        label("close"),
                        label("confirm_hud"),
                        frame.nextOnly(),
                        higherVoice(frame.npc()));
        layout.prepare(
                frame.closeOnly(), label -> Bukkit.getCommandMap().getCommand(label) != null);
        if (speech != null && frame.text() != null) layout.sequence(index, label("previous_hud"));
        View view = new View(layout, frame);
        if (previous != null) {
            view.target = previous.target;
            view.queue.addAll(previous.queue);
            release(player, previous);
        }
        Location home = speech != null && speech.tutorial() ? null : npcs.home(frame.npc());
        if (home != null
                && home.getWorld().equals(player.getWorld())
                && wiki.creeper.harbor.npc.Worlds.loc(player).distanceSquared(home) <= 36) {
            Location focus = home.add(0, 1.65, 0);
            double range = focus.distance(player.getEyeLocation());
            if (range > .35) {
                view.focus = focus;
                Location eye = player.getEyeLocation();
                Location target =
                        eye.clone().setDirection(focus.toVector().subtract(eye.toVector()));
                TurnFor prior = turns.get(player.getUniqueId());
                if (prior == null || !prior.npc().equals(frame.npc())) {
                    prior =
                            new TurnFor(
                                    frame.npc(),
                                    DialogueTurn.begin(
                                            eye.getYaw(),
                                            eye.getPitch(),
                                            target.getYaw(),
                                            target.getPitch(),
                                            Bukkit.getCurrentTick()));
                    turns.put(player.getUniqueId(), prior);
                }
                view.turn = prior.turn();
                if (range > 1.05 && !player.isInsideVehicle() && !player.isFlying())
                    view.zoomAmount = -Math.min(.44, (range - 1.05) * .6);
            }
        }
        views.put(player.getUniqueId(), view);
        anchor(player, view);
        if (openWindows.add(player.getUniqueId())) cue(player, PAGE, .13f, 1.32f);
        send(player, view);
    }

    private void send(Player player, View view) {
        view.keys.update(player.getInventory(), view.layout.numbered());
        api.ui().actionBar(player, view.cached);
        float pitch = view.layout.takePitch();
        if (pitch > 0 && HarborSounds.available(api.content().snapshot(), TALK)) {
            float volume = npcs.balance().voiceVolume();
            if (volume > 0)
                HarborSounds.play(player, TALK, VOICE.withVolume(volume).withPitch(pitch));
        }
    }

    private void redraw(Player p, View view) {
        view.cached = view.layout.render(view.dimClose);
        view.noteUntil = Bukkit.getCurrentTick() + 80;
        send(p, view);
    }

    public boolean confirm(Player player) {
        View view = views.get(player.getUniqueId());
        if (view == null) return false;
        if (view.layout.completeText()) {
            cue(player, "harbor:ui.click", .16f, 1.35f);
            redraw(player, view);
        } else if (view.layout.forward()) {
            cue(player, PAGE, .10f, 1.55f);
            redraw(player, view);
        } else if (view.frame != null) {
            if (view.layout.dismissOnly()) return true;
            choose(player, view, view.frame, view.layout.index());
        } else nextRemark(player, view);
        return true;
    }

    private void choose(Player player, View view, Frame frame, int index) {
        // A quest, gift or shop action must see the item held before the conversation.
        view.keys.update(player.getInventory(), false);
        frame.onClick().accept(index);
        if (views.get(player.getUniqueId()) == view)
            view.keys.update(player.getInventory(), view.layout.numbered());
        if (views.containsKey(player.getUniqueId())) {
            if (frame.nextOnly()) cue(player, PAGE, .10f, 1.55f);
            else cue(player, "harbor:ui.click", .36f, 1.08f);
        }
    }

    public boolean shortcut(Player player, int slot) {
        View view = views.get(player.getUniqueId());
        if (view == null
                || view.frame == null
                || !view.keys.active()
                || slot < 0
                || slot >= DialogueLayout.VISIBLE) return false;
        int index = view.layout.choiceAt(slot);
        if (index >= 0) choose(player, view, view.frame, index);
        // Unoccupied number keys must never scroll to or trigger a different choice.
        return true;
    }

    public boolean scroll(Player p, int delta) {
        View view = views.get(p.getUniqueId());
        if (view != null
                && delta != 0
                && (view.layout.rotate(delta) || (delta < 0 && view.layout.backward()))) {
            cue(p, "harbor:ui.click", .19f, delta > 0 ? 1.55f : 1.72f);
            redraw(p, view);
            return true;
        }
        return false;
    }

    // An empty hand sends no air-use packet. Keep a private, invisible click target in reach.
    private void anchor(Player p, View view) {
        Location eye = p.getEyeLocation();
        Location face = view.focus;
        if (face != null
                && face.getWorld().equals(eye.getWorld())
                && face.distanceSquared(eye) > .12) {
            var direction = face.toVector().subtract(eye.toVector()).normalize();
            DialogueTurn turn = view.turn;
            int tick = Bukkit.getCurrentTick();
            float progress = turn == null ? 1 : turn.progress(tick);
            if (turn != null && progress < 1) {
                Location target = eye.clone().setDirection(direction);
                eye.setYaw(turn.yawAt(target.getYaw(), tick));
                eye.setPitch(turn.pitchAt(target.getPitch(), tick));
                if (progress > 0)
                    p.lookAt(eye.clone().add(eye.getDirection().multiply(4)), LookAnchor.EYES);
            } else {
                if (turn != null || eye.getDirection().dot(direction) < .99985)
                    p.lookAt(face, LookAnchor.EYES);
                eye.setDirection(direction);
                view.turn = null;
            }
            if (turn != null && view.zoomAmount != 0 && progress > 0) {
                var speed = p.getAttribute(Attribute.MOVEMENT_SPEED);
                if (speed != null) {
                    var lens =
                            new AttributeModifier(
                                    zoom,
                                    view.zoomAmount * progress,
                                    AttributeModifier.Operation.MULTIPLY_SCALAR_1);
                    speed.removeModifier(zoom);
                    speed.addTransientModifier(lens);
                    view.lens = lens;
                }
            }
        }
        Location at = eye.clone().add(eye.getDirection().multiply(1.35)).subtract(0, .55, 0);
        Interaction current = view.target;
        if (current != null && current.isValid() && current.getWorld().equals(p.getWorld())) {
            if (current.getLocation().distanceSquared(at) > .025) {
                var _ = current.teleport(at);
            }
            return;
        }
        view.remove();
        Interaction hit =
                p.getWorld()
                        .spawn(
                                at,
                                Interaction.class,
                                e -> {
                                    e.setVisibleByDefault(false);
                                    e.setPersistent(false);
                                    e.setInteractionWidth(1.1f);
                                    e.setInteractionHeight(1.1f);
                                    e.setResponsive(true);
                                    NpcKeys.tag(e, NpcKeys.SPEECH, p.getUniqueId().toString());
                                });
        view.target = hit;
        p.showEntity(plugin, hit);
    }

    private void follow() {
        closeEndedWindows();
        int tick = Bukkit.getCurrentTick();
        boolean updateAnchor = (tick & 1) == 0;
        for (var entry : views.entrySet()) {
            View view = entry.getValue();
            boolean anchorDue = (updateAnchor || view.turn != null) && view.frame != null;
            boolean blink = view.frame != null && tick - view.nextBlink >= 0;
            if (!anchorDue && !blink && !view.layout.typing()) continue;
            Player p = Bukkit.getPlayer(entry.getKey());
            if (p == null || p.isDead()) continue;
            if (anchorDue) anchor(p, view);
            if (blink) {
                view.dimClose = !view.dimClose;
                view.nextBlink = tick + 12;
            }
            if (view.layout.revealNext()) {
                if (view.frame == null && !view.layout.typing()) view.until = deadline();
                redraw(p, view);
            } else if (blink) {
                // Blinking is independent of speech sounds and the long tooltip's rotation timer.
                view.cached = view.layout.render(view.dimClose);
                api.ui().actionBar(p, view.cached);
            }
        }
    }

    private void release(Player player, View view) {
        view.keys.update(player.getInventory(), false);
        if (view.lens != null) {
            var speed = player.getAttribute(Attribute.MOVEMENT_SPEED);
            if (speed != null) speed.removeModifier(zoom);
            view.lens = null;
        }
        view.focus = null;
    }

    public void finish(Player p) {
        View view = views.get(p.getUniqueId());
        if (view != null && !view.queue.isEmpty()) {
            release(p, view);
            view.remove();
            nextRemark(p, view);
        } else clear(p, DialogStyle.HOLOGRAM);
    }

    public void clear(Player p, DialogStyle style) {
        if (views.containsKey(p.getUniqueId())) {
            forget(p.getUniqueId());
            api.ui().actionBar(p, Component.empty());
        }
    }

    public void forget(UUID id) {
        View view = views.remove(id);
        if (view != null) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) release(p, view);
            view.remove();
        }
    }

    public boolean needsRefresh(UUID id) {
        return views.containsKey(id);
    }

    public void refresh(Player p) {
        View view = views.get(p.getUniqueId());
        if (view == null || view.layout.typing()) return;
        if (view.frame == null && Bukkit.getCurrentTick() - view.until >= 0) {
            if (view.layout.forward()) {
                view.until = deadline();
                redraw(p, view);
            } else nextRemark(p, view);
        } else if (Bukkit.getCurrentTick() - view.noteUntil >= 0 && view.layout.nextNote()) {
            redraw(p, view);
        } else send(p, view);
    }

    private int deadline() {
        return Bukkit.getCurrentTick()
                + Math.max(80, (int) Math.ceil(npcs.balance().barkSeconds() * 20));
    }

    private void nextRemark(Player p, View previous) {
        DialogueLayout next = previous.queue.poll();
        if (next == null) clear(p, DialogStyle.HOLOGRAM);
        else {
            View view = new View(next, null);
            view.queue.addAll(previous.queue);
            view.until = deadline();
            views.put(p.getUniqueId(), view);
            send(p, view);
        }
    }

    static String stripSpeaker(String speaker, String text) {
        // A sentence may genuinely begin with a person's name. Strip only a message header.
        if (text.startsWith("\ue000\ue001")) {
            // Chat adds a new background band at the start of every line.
            text = text.replace("\ue000\ue001", "").stripLeading();
            if (!speaker.isBlank() && text.startsWith(speaker + "  "))
                return text.substring(speaker.length()).stripLeading();
        }
        String prefix = speaker + " »";
        if (text.startsWith(prefix)) return text.substring(prefix.length()).stripLeading();
        return text.startsWith("»") ? text.substring(1).stripLeading() : text;
    }

    public void say(Player p, NpcId npc, Component speaker, Component line, DialogStyle style) {
        String text = stripSpeaker(DialogueLayout.plain(speaker), DialogueLayout.plain(line));
        var layout =
                new DialogueLayout(
                        npcs.dialogTitle(p, npc),
                        "",
                        speaker,
                        Component.text(text),
                        List.of(),
                        "",
                        "",
                        "",
                        "",
                        false,
                        higherVoice(npc));
        layout.prepare(false, label -> Bukkit.getCommandMap().getCommand(label) != null);
        View active = views.get(p.getUniqueId());
        if (active != null) {
            active.queue.add(layout);
            return;
        }
        View view = new View(layout, null);
        view.until = deadline();
        views.put(p.getUniqueId(), view);
        send(p, view);
    }

    public void shutdown() {
        openWindows.clear();
        turns.clear();
        for (UUID id : List.copyOf(views.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p == null) forget(id);
            else clear(p, DialogStyle.HOLOGRAM);
        }
    }
}
