package wiki.creeper.harbor.social.piano;

import java.util.UUID;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;
import wiki.creeper.harbor.core.api.ClickHints;
import wiki.creeper.harbor.core.api.Ui;
import wiki.creeper.harbor.core.task.Tasks;

/** An instrument outside the inventory. Slot nine is the resting position between strikes. */
final class LivePiano {
    static final int REST = 8;
    private static final String[] SOLFEGE = {
        "도", "도♯", "레", "레♯", "미", "파", "파♯", "솔", "솔♯", "라", "라♯", "시"
    };
    final UUID piano;
    final Location origin;
    final boolean practice;
    final int bpm;
    final int harmony;
    private final int originalSlot;
    private final BossBar help;
    private final Ui ui;
    private final BukkitTask heartbeat;
    private final PianoBeat beat = new PianoBeat();
    private int octave = 4;
    private int pressed = -1;
    private int strikeTick;
    private boolean sharp;
    private int drawn;

    LivePiano(
            Player player,
            UUID piano,
            Location origin,
            boolean practice,
            int bpm,
            int harmony,
            Ui ui,
            Tasks tasks,
            Runnable check) {
        this.piano = piano;
        this.origin = origin.clone();
        this.practice = practice;
        this.bpm = bpm;
        this.harmony = harmony;
        this.ui = ui;
        originalSlot = player.getInventory().getHeldItemSlot();
        player.getInventory().setHeldItemSlot(REST);
        help =
                ui.showBossBar(
                        player,
                        ClickHints.text(
                                "Shift 반음  ·  F 옥타브  ·  Shift+F 종료  ·  우클릭 설정",
                                NamedTextColor.WHITE),
                        1,
                        BossBar.Color.BLUE);
        if (bpm > 0) beat.start(tasks, player, bpm);
        heartbeat = tasks.timer(2, 2, check);
        draw(player);
    }

    void close(Player player) {
        heartbeat.cancel();
        beat.stop();
        ui.hideBossBar(player, help);
        if (player.getInventory().getHeldItemSlot() == REST)
            player.getInventory().setHeldItemSlot(originalSlot);
        ui.actionBar(player, Component.text("피아노 연주 종료", NamedTextColor.GRAY));
    }

    void changeOctave(Player player) {
        octave = octave == 5 ? 3 : octave + 1;
        pressed = -1;
        draw(player);
    }

    int[] strike(Player player, int slot) {
        pressed = slot;
        strikeTick = Bukkit.getCurrentTick();
        draw(player);
        int root = PianoKeys.keyboard(slot, octave, sharp);
        return harmony == 0 ? new int[] {root} : PianoKeys.triad(root, harmony == 2, 108);
    }

    void tick(Player player) {
        int now = Bukkit.getCurrentTick();
        if (pressed != -1 && now - strikeTick >= 5) {
            pressed = -1;
            draw(player);
        } else if (now - drawn >= 20 || sharp != player.isSneaking()) draw(player);
    }

    private void draw(Player player) {
        sharp = player.isSneaking();
        drawn = Bukkit.getCurrentTick();
        var line =
                Component.text()
                        .append(
                                Component.text(
                                        (practice ? "연습 " : "연주 ")
                                                + switch (harmony) {
                                                    case 1 -> "장화음";
                                                    case 2 -> "단화음";
                                                    default -> "";
                                                },
                                        NamedTextColor.GOLD));
        var strip =
                Component.text().font(Key.key("harbor", "concert")).shadowColor(ShadowColor.none());
        for (int i = 0; i < 8; i++) {
            int glyph = 0xe100 + i + (sharp ? 8 : 0) + (i == pressed ? 16 : 0);
            strip.append(Component.text((char) glyph, NamedTextColor.WHITE));
        }
        int note = PianoKeys.keyboard(Math.max(0, pressed), octave, sharp);
        line.append(strip.build())
                .append(
                        Component.text(
                                " " + SOLFEGE[note % 12] + " " + PianoKeys.name(note),
                                NamedTextColor.AQUA));
        ui.actionBar(player, line.build());
    }
}
