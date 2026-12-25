package wiki.creeper.harbor.npc.dialog.present;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.entity.Display;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.task.Tasks;
import wiki.creeper.harbor.npc.NpcKeys;
import wiki.creeper.harbor.npc.content.NpcBalance;
import wiki.creeper.harbor.npc.entity.NpcManager;
import wiki.creeper.harbor.npc.logic.SpeechText;

/**
 * HOLOGRAM: speech bubble above the NPC's head (TextDisplay, visible only to that player). Reveals
 * characters one by one. Play uses a single continuation hint and native reply dialogs. Bubbles are
 * not saved (persistent false) and carry the harbor:npc_speech tag so NpcManager removes leftovers
 * after a crash. Falls back to CHAT if the NPC is not standing on this server.
 */
final class HologramPresenter implements DialogPresenter {

    private record Remark(Component speaker, Component text, Component chat) {}

    /** One player's speech bubble. */
    private static final class Bubble {
        final NpcId npc;
        final TextDisplay display;
        @Nullable BukkitTask typing;
        @Nullable BukkitTask expire;
        @Nullable Frame frame;
        @Nullable Interaction target;
        @Nullable Remark followUp;

        void flush(Player player) {
            Remark pending = followUp;
            followUp = null;
            if (pending != null && player.isOnline()) player.sendMessage(pending.chat());
        }

        Bubble(NpcId npc, TextDisplay display) {
            this.npc = npc;
            this.display = display;
        }

        void cancelTasks() {
            if (typing != null) {
                typing.cancel();
                typing = null;
            }
            if (expire != null) {
                expire.cancel();
                expire = null;
            }
        }
    }

    private final Plugin plugin;
    private final HarborApi api;
    private final Tasks tasks;
    private final NpcManager npcs;
    private final ChatButtons buttons;
    private final ChatPresenter fallback;
    private final Map<UUID, Bubble> bubbles = new HashMap<>();

    HologramPresenter(
            Plugin plugin,
            HarborApi api,
            Tasks tasks,
            NpcManager npcs,
            ChatButtons buttons,
            ChatPresenter fallback) {
        this.plugin = plugin;
        this.api = api;
        this.tasks = tasks;
        this.npcs = npcs;
        this.buttons = buttons;
        this.fallback = fallback;
    }

    private NpcBalance balance() {
        return npcs.balance();
    }

    @Override
    public void show(Player player, Frame frame) {
        if (!bubble(player, frame.npc(), frame.speaker(), frame.text(), hint(frame))) {
            fallback.show(player, frame);
            return;
        }
        Bubble b = bubbles.get(player.getUniqueId());
        // Echo the whole page once, independently of the typewriter and watch timers.
        fallback.transcript(player, frame);
        if (b != null) b.frame = frame;
        if (!api.messages().has("world_speech.reply")) {
            buttons.send(player, frame);
        } else if (b != null && (b.target == null || !b.target.isValid())) {
            b.target = clickTarget(player, b.display);
        }
    }

    /** Empty-hand air clicks never arrive on the server. Give the text its own private hitbox. */
    private Interaction clickTarget(Player player, TextDisplay display) {
        // Proposed bounds over the nameplate, leaving the body and feet unobstructed.
        Location at = display.getLocation().subtract(0, 0.35, 0);
        Interaction target =
                display.getWorld()
                        .spawn(
                                at,
                                Interaction.class,
                                hit -> {
                                    hit.setPersistent(false);
                                    hit.setVisibleByDefault(false);
                                    hit.setInteractionWidth(2.6f);
                                    hit.setInteractionHeight(1.8f);
                                    hit.setResponsive(true);
                                    NpcKeys.tag(
                                            hit, NpcKeys.SPEECH, player.getUniqueId().toString());
                                });
        player.showEntity(plugin, target);
        return target;
    }

    private Component hint(Frame frame) {
        var messages = api.messages();
        if (!messages.has("world_speech.reply")) {
            return messages.get(
                    frame.nextOnly()
                            ? "npc.dialog.style.hologram_next"
                            : "npc.dialog.style.hologram_choices");
        }
        if (frame.nextOnly() || frame.choices().isEmpty()) return messages.get("world_speech.next");
        return messages.get(
                "world_speech.single",
                Placeholder.component("label", frame.choices().getFirst().label()));
    }

    /** A turn-in may finish on the same tick as the NPC's answer. Keep both channels in order. */
    void bark(Player player, NpcId npc, Component speaker, Component line, Component chat) {
        Bubble active = bubbles.get(player.getUniqueId());
        if (active != null && active.display.isValid()) {
            if (active.frame != null) {
                player.sendMessage(chat);
                return;
            }
            if (active.npc.equals(npc) && active.expire != null) {
                active.flush(player);
                active.followUp = new Remark(speaker, line, chat);
                return;
            }
        }
        showRemark(player, npc, new Remark(speaker, line, chat));
    }

    private void showRemark(Player player, NpcId npc, Remark remark) {
        boolean shown = bubble(player, npc, remark.speaker(), remark.text(), null);
        player.sendMessage(remark.chat());
        if (!shown) {
            clear(player);
            return;
        }
        Bubble b = bubbles.get(player.getUniqueId());
        if (b == null) return;
        long ticks =
                SpeechText.autoTicks(balance().barkSeconds())
                        + SpeechText.typewriterTicks(
                                SpeechText.length(remark.text()),
                                balance().typewriterCharsPerTick());
        b.expire =
                tasks.later(
                        ticks,
                        () -> {
                            if (bubbles.get(player.getUniqueId()) != b) return;
                            Remark next = b.followUp;
                            if (next == null
                                    || !player.isOnline()
                                    || !npcs.isNear(player, npc, balance().optionDistance())) {
                                clear(player);
                                return;
                            }
                            b.followUp = null;
                            showRemark(player, npc, next);
                        });
    }

    private boolean bubble(
            Player player,
            NpcId npc,
            Component speaker,
            @Nullable Component text,
            @Nullable Component hint) {
        Location home = npcs.home(npc);
        if (home == null || !home.getWorld().equals(player.getWorld())) {
            return false;
        }
        Bubble b = bubbles.get(player.getUniqueId());
        if (b == null || !b.npc.equals(npc) || !b.display.isValid()) {
            clear(player);
            b = new Bubble(npc, spawn(player, home.add(0, balance().hologramOffset(), 0)));
            bubbles.put(player.getUniqueId(), b);
        }
        b.cancelTasks();
        b.frame = null;
        b.flush(player);
        Component body = text == null ? Component.empty() : text;
        int length = SpeechText.length(body);
        int perTick = balance().typewriterCharsPerTick();
        int steps = SpeechText.typewriterTicks(length, perTick);
        if (steps <= 1) {
            b.display.text(compose(speaker, body, hint));
            return true;
        }
        Bubble bubble = b;
        int[] shown = {0};
        bubble.display.text(compose(speaker, Component.empty(), null));
        bubble.typing =
                tasks.timer(
                        1,
                        1,
                        () -> {
                            if (!bubble.display.isValid()) {
                                bubble.cancelTasks();
                                return;
                            }
                            shown[0] = Math.min(length, shown[0] + perTick);
                            boolean done = shown[0] >= length;
                            bubble.display.text(
                                    compose(
                                            speaker,
                                            done ? body : SpeechText.slice(body, shown[0]),
                                            done ? hint : null));
                            if (done && bubble.typing != null) {
                                bubble.typing.cancel();
                                bubble.typing = null;
                            }
                        });
        return true;
    }

    private Component compose(Component speaker, Component text, @Nullable Component hint) {
        if (speaker.equals(Component.empty())) {
            return hint == null ? text : text.append(Component.newline()).append(hint);
        }
        return api.messages()
                .get(
                        "npc.dialog.style.hologram",
                        Placeholder.component("speaker", speaker),
                        Placeholder.component("text", text),
                        Placeholder.component("hint", hint == null ? Component.empty() : hint));
    }

    private TextDisplay spawn(Player viewer, Location at) {
        NpcBalance balance = balance();
        TextDisplay display =
                at.getWorld()
                        .spawn(
                                at,
                                TextDisplay.class,
                                t -> {
                                    t.setPersistent(false);
                                    t.setVisibleByDefault(false);
                                    t.setBillboard(Display.Billboard.CENTER);
                                    t.setBrightness(new Display.Brightness(15, 15));
                                    t.setLineWidth(balance.hologramLineWidth());
                                    t.setShadowed(false);
                                    t.setDefaultBackground(false);
                                    t.setBackgroundColor(
                                            Color.fromARGB(
                                                    balance.hologramBackgroundAlpha(), 0, 0, 0));
                                    t.setViewRange(balance.hologramViewRange());
                                    t.setAlignment(TextDisplay.TextAlignment.CENTER);
                                    NpcKeys.tag(t, NpcKeys.SPEECH, viewer.getUniqueId().toString());
                                });
        viewer.showEntity(plugin, display);
        return display;
    }

    @Override
    public void refresh(Player player) {
        Bubble b = bubbles.get(player.getUniqueId());
        if (b == null) {
            return;
        }
        if (!b.display.isValid()
                || npcs.home(b.npc) == null
                || !b.display.getWorld().equals(player.getWorld())) {
            clear(player); // The NPC disappeared or the player went to another world
        }
    }

    @Override
    public void clear(Player player) {
        Bubble b = bubbles.get(player.getUniqueId());
        if (b != null) b.flush(player);
        remove(player.getUniqueId());
    }

    void remove(UUID uuid) {
        Bubble b = bubbles.remove(uuid);
        if (b != null) {
            b.cancelTasks();
            b.display.remove();
            if (b.target != null) b.target.remove();
        }
    }

    /** Plugin shutdown: removes all speech bubbles. */
    void clearAll() {
        for (UUID uuid : List.copyOf(bubbles.keySet())) {
            remove(uuid);
        }
    }

    /** Whether this player has a speech bubble up (watch target). */
    boolean has(UUID uuid) {
        return bubbles.containsKey(uuid);
    }
}
