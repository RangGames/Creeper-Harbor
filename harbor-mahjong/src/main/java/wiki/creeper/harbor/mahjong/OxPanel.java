package wiki.creeper.harbor.mahjong;

import io.papermc.paper.adventure.PaperAdventure;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import net.minecraft.network.protocol.game.ClientboundOpenScreenPacket;
import net.minecraft.world.inventory.MenuType;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.GlyphText;
import wiki.creeper.harbor.core.api.InventoryText;
import wiki.creeper.harbor.core.api.InventoryText.Face;

/** Lobby pack coordinates from harbor-inventory.txt, anchored at the chest title. */
final class OxPanel {
    private static final Key FONT = Key.key("harbor", "inventory");
    private static final int INK = 0x492912, CREAM = 0xfff1c6, TEAL = 0x12444b, CORAL = 0x913520;
    private final TextComponent.Builder art = Component.text().shadowColor(ShadowColor.none());
    private final InventoryText labels = new InventoryText();
    private final int shimmer;

    private OxPanel(boolean effects) {
        // text.vsh and text.fsh reserve this tint for the menu highlight sweep.
        shimmer = effects ? 0xfffdfa : 0xffffff;
        sprite(57349, 0, 177, 0xffffff);
        text(26, 9, "OX 퀴즈", CREAM);
    }

    private static Component move(float dx) {
        return Component.text(GlyphText.space(dx)).font(GlyphText.SPACE_FONT);
    }

    private void sprite(int glyph, int x, int advance, int color) {
        art.append(move(x - 8))
                .append(
                        Component.text(String.valueOf((char) glyph), TextColor.color(color))
                                .font(FONT))
                .append(move(8 - x - advance));
    }

    private void text(int x, int y, String line, int color) {
        labels.draw(x, y, line, color, Face.REGULAR, false, false);
    }

    static List<String> wrap(String body, int limit) {
        List<String> lines = new ArrayList<>();
        String rest = body.strip();
        while (!rest.isEmpty()) {
            int fit = 0, gap = 0;
            float width = 0;
            for (int i = 0; i < rest.length(); ) {
                int cp = rest.codePointAt(i);
                if (cp == ' ') gap = i;
                i += Character.charCount(cp);
                width += Face.REGULAR.advance(cp);
                if (width > limit) break;
                fit = i;
            }
            int split = fit < rest.length() && gap > fit * 2 / 3 ? gap : fit;
            if (split == 0) throw new IllegalArgumentException("Glyph exceeds OX card");
            lines.add(rest.substring(0, split).strip());
            rest = rest.substring(split).strip();
        }
        return lines;
    }

    static List<OxGame.Question> validate(List<OxGame.Question> bank) {
        for (var q : bank) {
            if (wrap(q.text(), 132).size() > 2 || wrap(q.explanation(), 152).size() > 3)
                throw new IllegalArgumentException("OX question exceeds card height: " + q.id());
        }
        return bank;
    }

    private void card(String title, String body, boolean explanation) {
        sprite(58005, 8, 161, 0xffffff);
        var lines = wrap(body, 132);
        if (!explanation || lines.size() <= 2) {
            sprite(explanation ? 58132 : 58134, 14, 16, shimmer);
            text(97, 31, title, TEAL);
            text(97, lines.size() == 1 ? 46 : 40, lines.getFirst(), INK);
            if (lines.size() == 2) text(97, 49, lines.getLast(), INK);
        } else {
            var wide = wrap(body, 152);
            for (int i = 0; i < wide.size(); i++) text(88, 31 + i * 9, wide.get(i), INK);
        }
    }

    private void button(int x, int tint, String top, String bottom, int ink) {
        sprite(tint == 0 ? 57998 : 57978, x - 25, 51, tint == 0 ? shimmer : tint);
        text(x, 70, top, ink);
        text(x, 85, bottom, ink);
    }

    private void footer(String label, boolean active) {
        sprite(active ? 57476 : 57960, 8, 161, shimmer);
        text(88, 121, label, CREAM);
    }

    private void clock(int seconds, int total, boolean itemTimer) {
        sprite(58013, 11, 119, 0xffffff);
        if (!itemTimer) {
            // Keep the legacy glyph visible until the pack with the timer model is available.
            int width = Math.round(116f * seconds / total);
            sprite(58013 + width, 11, width + 1, seconds <= 2 ? 0xff363f : shimmer);
        }
        text(148, 103, seconds + "초", INK);
    }

    private static String personal(OxRecords.Stats stats) {
        String full = "내 최고 " + stats.best() + "개  ·  보유 " + stats.points() + "P";
        if (Face.REGULAR.width(full) <= 98) return full;
        String balance = "보유 " + stats.points() + "P";
        return Face.REGULAR.width(balance) <= 98 ? balance : "포인트  ·  /ox퀴즈 포인트";
    }

    static int rankSlot(int index) {
        return (index % 5) * 9 + (index < 5 ? 0 : 5);
    }

    private static final int NAME_WIDTH = 52;

    private void leader(int index, OxRecords.@Nullable Rank rank) {
        int row = index % 5, x = index < 5 ? 53 : 140, y = 28 + row * 18;
        String name = rank == null ? "기록 없음" : rank.name();
        Face face = InventoryText.nameFace(name, NAME_WIDTH);
        labels.draw(
                x,
                y,
                InventoryText.fit(face, name, NAME_WIDTH),
                rank == null ? INK : TEAL,
                face,
                false,
                false);
        String result = (index + 1) + "위" + (rank == null ? "" : "   ·   " + rank.score() + "개");
        labels.draw(x, y + 6, result, index < 3 ? CORAL : INK, Face.COMPACT, false, false);
    }

    static Component leaders(OxRecords.@Nullable Board board, boolean effects) {
        var panel = new OxPanel(effects);
        panel.text(88, 9, "연속 정답 순위", 0xa1f5dd);
        panel.text(148, 9, "TOP 10", 0xffe091);
        if (board == null || board.ranks().isEmpty()) {
            panel.sprite(58006, 8, 161, 0xffffff);
            panel.text(88, 70, board == null ? "기록을 불러오는 중" : "아직 순위에 오른 기록이 없어요", TEAL);
            panel.text(88, 85, "첫 정답에 도전해 보세요", INK);
        } else {
            int[] medals = {0xffd06a, 0xd9e5fe, 0xf7ad86};
            for (int i = 0; i < 10; i++) {
                panel.sprite(
                        57791 + i % 5,
                        i < 5 ? 8 : 94,
                        75,
                        i < medals.length ? medals[i] : 0xffffff);
                panel.leader(i, i < board.ranks().size() ? board.ranks().get(i) : null);
            }
        }
        panel.sprite(57953, 8, 105, panel.shimmer);
        panel.text(60, 121, board == null ? "내 기록 확인 중" : personal(board.personal()), CREAM);
        panel.sprite(57397, 117, 51, panel.shimmer);
        panel.text(142, 121, "돌아가기", CREAM);
        return panel.art.append(panel.labels.build()).build();
    }

    private void home(OxRecords.@Nullable Stats stats) {
        text(88, 9, "크리퍼랜드", 0xa1f5dd);
        text(148, 9, "로비", 0xffe091);
        card("연속 정답에 도전하세요", "문제당 7초, 정답마다 OX 포인트 1P 적립!", false);
        button(34, 0, "시작하기", "무작위 출제", CREAM);
        button(88, 0xffce82, "순위", "상위 10명", INK);
        button(142, 0xffaaa1, "그만하기", "창 닫기", CORAL);
        text(88, 103, stats == null ? "내 기록 확인 중" : personal(stats), TEAL);
        footer("게임을 마치면 OX 포인트가 적립돼요", false);
    }

    private void round(OxGame game, boolean itemTimer) {
        var q = game.current();
        int s = game.seconds();
        boolean explain = game.phase() == OxGame.Phase.EXPLANATION;
        String type = q.type();
        if (type.contains("진짜 같은 가짜") || type.contains("가짜 같은 진짜")) type = "특수 · 진위 판별";
        if (game.phase() == OxGame.Phase.READY) type = "준비";
        text(88, 9, type, 0xa1f5dd);
        text(148, 9, game.score() + "연속", 0xffe091);
        if (game.phase() == OxGame.Phase.READY) {
            card("시작까지 " + s + "초", "O와 X 중 하나를 선택하고 바로 제출하면 해설을 건너뜁니다.", false);
            button(34, 0, "O", "맞다", CREAM);
            button(88, 0xffce82, "바로 제출", "해설 건너뛰기", INK);
            button(142, 0xffaaa1, "X", "아니다", CORAL);
            footer("시간이 끝나면 고른 답을 자동으로 채점해요", false);
        } else if (explain) {
            card("정답  " + q.symbol(), q.explanation(), true);
            sprite(58006, 8, 161, 0xffffff);
            text(88, 70, "정답 " + q.symbol() + "  ·  " + game.score() + "연속  ·  OX 포인트 +1P", TEAL);
            text(88, 85, "다음 문제로  ›", INK);
            footer("클릭하면 지금 바로 다음 문제로 넘어가요", true);
        } else {
            card((game.score() + 1) + "번 문제", q.text(), false);
            button(34, 0, "O   맞다", game.selected(true) ? "선택됨" : "선택", CREAM);
            button(
                    88,
                    game.unanswered() ? 0xd6cca9 : 0xffce82,
                    "바로 제출",
                    game.unanswered() ? "먼저 선택" : "해설 건너뛰기",
                    INK);
            button(142, 0xffaaa1, "X   아니다", game.selected(false) ? "선택됨" : "선택", CORAL);
            footer("시간이 끝나기 전까지 답을 바꿀 수 있어요", false);
        }
        clock(s, game.phase() == OxGame.Phase.QUESTION ? OxGame.TIME : OxGame.PAUSE, itemTimer);
    }

    static Component render(
            @Nullable OxGame game,
            OxRecords.@Nullable Stats stats,
            boolean effects,
            boolean itemTimer) {
        var panel = new OxPanel(effects);
        if (game == null) panel.home(stats);
        else panel.round(game, itemTimer);
        return panel.art.append(panel.labels.build()).build();
    }

    /**
     * Resend the same six-row window and restore all server slots including the player's inventory.
     */
    static void refresh(Player player, Component title) {
        var handle = ((CraftPlayer) player).getHandle();
        var container = handle.containerMenu;
        var base =
                Component.text("\ue000\ue006\ue007", TextColor.color(0xffffff))
                        .font(Key.key("harbor", "chest"))
                        .shadowColor(ShadowColor.none());
        handle.connection.send(
                new ClientboundOpenScreenPacket(
                        container.containerId,
                        MenuType.GENERIC_9x6,
                        PaperAdventure.asVanilla(Component.empty().append(base).append(title))));
        container.sendAllDataToRemote();
    }
}
