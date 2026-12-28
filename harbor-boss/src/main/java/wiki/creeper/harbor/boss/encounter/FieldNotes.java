package wiki.creeper.harbor.boss.encounter;

import io.papermc.paper.command.brigadier.Commands;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.boss.api.EncounterState;
import wiki.creeper.harbor.boss.content.BossDef;
import wiki.creeper.harbor.core.api.FlagService;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.gui.MenuIcons;

public final class FieldNotes {
    private final HarborApi api;
    private final EncounterManager manager;
    private static final Map<String, String> MOVES =
            Map.of(
                    "ram", "들이받기 · 충돌 전 붉은 칸을 벗어나기",
                    "sweep", "꼬리치기 · 반대편 갑판으로 이동",
                    "breach", "대도약 · 배 뒤쪽으로 피하기",
                    "surge", "마지막 물결 · 선미에서 버티기");

    public FieldNotes(HarborApi api, EncounterManager manager) {
        this.api = api;
        this.manager = manager;
    }

    static void record(Encounter e, EncounterState state, long duration) {
        if (state != EncounterState.CLEARED && state != EncounterState.FAILED) return;
        var api = e.mgr.api();
        String key = "field_notes/" + e.def.id().id().name();
        for (Member member : e.members.values()) {
            UUID id = member.uuid;
            if (api.players().get(id).isEmpty()) continue;
            var note = Notes.read(api.flags().playerValue(id, key).orElse(""));
            note.add(
                    member.observed,
                    member.savedCrew,
                    state == EncounterState.CLEARED ? Math.max(1, duration) : 0);
            var _ = api.flags().setPlayer(id, FlagService.Scope.PERM, key, note.encode());
        }
    }

    static final class Notes {
        int runs;
        long best;
        int rescues;
        final Set<String> moves = new LinkedHashSet<>();

        static Notes read(String value) {
            Notes result = new Notes();
            String[] fields = value.split(":", -1);
            if (fields.length != 4) return result;
            try {
                result.runs = Integer.parseInt(fields[0]);
                result.best = Long.parseLong(fields[1]);
                result.rescues = Integer.parseInt(fields[2]);
                if (!fields[3].isEmpty()) result.moves.addAll(List.of(fields[3].split(",")));
            } catch (NumberFormatException bad) {
                return new Notes();
            }
            return result;
        }

        void add(Set<String> seen, int saved, long cleared) {
            runs++;
            rescues += saved;
            moves.addAll(seen);
            if (cleared > 0 && (best == 0 || cleared < best)) best = cleared;
        }

        String encode() {
            return runs + ":" + best + ":" + rescues + ":" + String.join(",", moves);
        }
    }

    public void register(Commands commands) {
        commands.register(
                Commands.literal("보스수첩")
                        .requires(
                                s ->
                                        s.getSender() instanceof Player
                                                && s.getSender().hasPermission("harbor.boss"))
                        .executes(
                                c -> {
                                    open((Player) c.getSource().getSender());
                                    return 1;
                                })
                        .build(),
                "전투 기록과 갑판 연습",
                List.of());
    }

    private void open(Player p) {
        Menu m = new Menu(Component.text("석주의 보스 연구 수첩"), 5);
        m.band(0).band(4);
        int i = 0;
        for (BossDef boss :
                manager.definitions().stream()
                        .sorted(java.util.Comparator.comparing(b -> b.id().toString()))
                        .limit(21)
                        .toList()) {
            var note =
                    Notes.read(
                            api.flags()
                                    .playerValue(
                                            p.getUniqueId(), "field_notes/" + boss.id().id().name())
                                    .orElse(""));
            List<Component> lore = new ArrayList<>();
            lore.add(
                    Component.text(
                            "참여 " + note.runs + "회 · 동료 구조 " + note.rescues + "회",
                            NamedTextColor.GRAY));
            if (note.best > 0)
                lore.add(Component.text("최단 시간 " + note.best / 1000.0 + "초", NamedTextColor.GOLD));
            if (note.runs == 0) lore.add(Component.text("첫 도전 뒤 관찰 기록이 열려요.", NamedTextColor.GRAY));
            for (String move : note.moves) {
                String info = MOVES.get(move);
                if (info != null && boss.id().id().name().equals("swamp_catfish"))
                    lore.add(Component.text(info, NamedTextColor.AQUA));
                else
                    boss.patterns().stream()
                            .filter(pattern -> pattern.id().equals(move))
                            .findFirst()
                            .ifPresent(
                                    pattern ->
                                            lore.add(
                                                    MiniMessage.miniMessage()
                                                            .deserialize(pattern.name())));
            }
            m.button(
                    10 + i / 7 * 9 + i % 7,
                    MenuIcons.of(
                            note.best > 0 ? Material.WRITTEN_BOOK : Material.BOOK,
                            MiniMessage.miniMessage().deserialize(boss.name()),
                            lore),
                    null);
            i++;
        }
        m.button(
                40,
                MenuIcons.of(
                        Material.OAK_PLANKS,
                        Component.text("그놈 · 갑판 회피 연습", NamedTextColor.GREEN),
                        List.of(
                                Component.text("청록색 마른 발판을 한 단계에 한 번씩 골라 봐.", NamedTextColor.GRAY),
                                Component.text("소환 재료와 보상은 없어요.", NamedTextColor.GRAY))),
                e -> m.afterClick(p, () -> drill(p, 0)));
        m.open(p);
    }

    private void drill(Player p, int round) {
        if (manager.inEncounter(p.getUniqueId())) return;
        if (round == 3) {
            p.sendMessage(Component.text("석주 » 좋다! 이제 물이 잠잠해질 때 중앙 윈치를 감아.", NamedTextColor.GREEN));
            open(p);
            return;
        }
        int gap = ThreadLocalRandom.current().nextInt(3);
        Menu m = new Menu(Component.text("갑판 연습 · " + (round + 1) + "/3"), 5);
        for (int row = 0; row < 3; row++)
            for (int col = 0; col < 3; col++) {
                boolean safe = round == 2 ? row == 2 : col == gap;
                m.button(
                        12 + row * 9 + col,
                        MenuIcons.of(
                                safe ? Material.OAK_PLANKS : Material.RED_CONCRETE,
                                Component.text(
                                        safe ? "마른 발판" : "충돌 위험",
                                        safe ? NamedTextColor.AQUA : NamedTextColor.RED),
                                List.of()),
                        e ->
                                m.afterClick(
                                        p,
                                        () -> {
                                            if (!safe)
                                                p.sendMessage(
                                                        Component.text(
                                                                "석주 » 충돌 위험이 있는 칸이야. 청록색 마른 발판을 골라 봐.",
                                                                NamedTextColor.YELLOW));
                                            drill(p, safe ? round + 1 : round);
                                        }));
            }
        m.button(
                4,
                MenuIcons.of(
                        Material.COMPASS,
                        Component.text(
                                switch (round) {
                                    case 0 -> "들이받기 · 안전한 줄 고르기";
                                    case 1 -> "꼬리치기 · 청록색 발판 선택";
                                    default -> "마지막 물결 · 맨 아래 줄 선택";
                                }),
                        List.of()),
                null);
        m.open(p);
    }
}
