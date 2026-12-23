package wiki.creeper.harbor.quest.ui;

import java.sql.Timestamp;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.gui.MenuIcons;
import wiki.creeper.harbor.quest.service.QuestServices;

final class HarborExhibit {
    private HarborExhibit() {}

    private static final List<String> TRACES =
            List.of("반달 조개껍데기", "물결무늬 돌", "게의 작은 발자국", "청록빛 바다 유리", "모래별", "꼬인 고둥 껍데기");

    private record Donor(String name, boolean mine) {}

    static void show(HarborApi api, QuestServices q, Player p, Menu source) {
        var start = api.time().nextWeeklyReset().minusWeeks(1);
        int week =
                (int)
                        ChronoUnit.WEEKS.between(
                                java.time.LocalDate.of(2020, 1, 6), start.toLocalDate());
        var fish =
                api.content().snapshot().all(FishDef.TYPE).values().stream()
                        .filter(f -> f.region().id().name().equals("harbor") && f.no() <= 12)
                        .sorted(java.util.Comparator.comparingInt(FishDef::no))
                        .toList();
        var selected = new ArrayList<FishDef>();
        if (fish.size() >= 4)
            for (int i = 0; i < 4; i++)
                selected.add(fish.get(Math.floorMod(week + i * 3, fish.size())));
        int season = q.engine().season();
        UUID player = p.getUniqueId();
        var _ =
                api.database()
                        .async(
                                c -> {
                                    Map<String, Donor> panel = new LinkedHashMap<>();
                                    try (var ps =
                                            c.prepareStatement(
                                                    "SELECT d.fish_id,p.name,d.uuid FROM aquarium_donation d JOIN players p ON p.uuid=d.uuid WHERE d.season=? AND d.donated_at>=? AND d.donated_at<? AND d.fish_id IN (?,?,?,?) ORDER BY d.id")) {
                                        if (selected.size() != 4) return panel;
                                        ps.setInt(1, season);
                                        ps.setTimestamp(2, Timestamp.from(start.toInstant()));
                                        ps.setTimestamp(
                                                3, Timestamp.from(start.plusWeeks(1).toInstant()));
                                        for (int i = 0; i < 4; i++)
                                            ps.setString(i + 4, selected.get(i).id().toString());
                                        try (var rows = ps.executeQuery()) {
                                            while (rows.next()) {
                                                var id = rows.getString(1);
                                                var first = panel.get(id);
                                                boolean mine =
                                                        player.toString().equals(rows.getString(3));
                                                if (first == null)
                                                    panel.put(
                                                            id, new Donor(rows.getString(2), mine));
                                                else if (mine && !first.mine())
                                                    panel.put(id, new Donor(first.name(), true));
                                            }
                                        }
                                    }
                                    return panel;
                                })
                        .handleAsync(
                                (panel, err) -> {
                                    if (!source.showing(p)) return null;
                                    if (err != null || panel == null) {
                                        p.sendMessage(
                                                Component.text(
                                                        "이슬 » 기증 장부를 펼치지 못했어요. 잠시 후 다시 찾아 주세요."));
                                        return null;
                                    }
                                    var m =
                                            new Menu(
                                                    Component.text(
                                                            "이슬의 주간 특별전 · " + panel.size() + "/4"),
                                                    5);
                                    boolean lobby = q.engine().isViewOnly();
                                    m.button(
                                            4,
                                            MenuIcons.of(
                                                    Material.TROPICAL_FISH_BUCKET,
                                                    Component.text(
                                                            panel.size() == 4
                                                                    ? "네 마리가 모인 바다"
                                                                    : "항구에서 만난 네 친구",
                                                            NamedTextColor.GOLD),
                                                    List.of(
                                                            Component.text(
                                                                    "이번 주 처음 기증한 선원의 이름이 남아요."),
                                                            Component.text(
                                                                    lobby
                                                                            ? "기증은 항구 수족관에서 해요."
                                                                            : "아래 어종을 눌러 수족관으로 이동해요."))),
                                            null);
                                    int slot = 10;
                                    for (var f : selected) {
                                        var first = panel.get(f.id().toString());
                                        m.selected(slot, first != null);
                                        var details = new ArrayList<Component>();
                                        details.add(
                                                Component.text(
                                                        first == null
                                                                ? "첫 기증을 기다려요."
                                                                : "첫 기증 · " + first.name(),
                                                        NamedTextColor.GRAY));
                                        if (first != null && first.mine())
                                            details.add(
                                                    Component.text(
                                                            "나도 이 전시에 기여했어요!",
                                                            NamedTextColor.AQUA));
                                        m.button(
                                                slot,
                                                MenuIcons.of(
                                                        first == null
                                                                ? Material.GLASS_BOTTLE
                                                                : Material.TROPICAL_FISH,
                                                        Component.text(f.name()),
                                                        details),
                                                e ->
                                                        m.afterClick(
                                                                p,
                                                                () -> {
                                                                    p.closeInventory();
                                                                    p.performCommand("수족관");
                                                                }));
                                        slot += 2;
                                    }
                                    int count = 0;
                                    for (int i = 0; i < TRACES.size(); i++) {
                                        boolean owned =
                                                api.flags().hasPlayer(player, "shore_sample/s" + i);
                                        if (owned) count++;
                                        m.button(
                                                28 + i,
                                                MenuIcons.of(
                                                        owned
                                                                ? Material.NAUTILUS_SHELL
                                                                : Material.GRAY_DYE,
                                                        Component.text(
                                                                owned
                                                                        ? TRACES.get(i)
                                                                        : "아직 찾지 못한 흔적"),
                                                        List.of(
                                                                Component.text(
                                                                        "썰물에 직접 갈퀴로 캐면 표본을 기록해요."))),
                                                null);
                                    }
                                    m.button(
                                            40,
                                            MenuIcons.of(
                                                    Material.BOOK,
                                                    Component.text(
                                                            "갯벌 표본첩 · " + count + "/6",
                                                            NamedTextColor.GOLD),
                                                    List.of(
                                                            Component.text(
                                                                    lobby
                                                                            ? "표본은 항구 서쪽 갯벌에서 찾아요."
                                                                            : "눌러서 다음 물때 확인"))),
                                            lobby
                                                    ? null
                                                    : e ->
                                                            m.afterClick(
                                                                    p,
                                                                    () -> {
                                                                        p.closeInventory();
                                                                        p.performCommand("채집");
                                                                    }));
                                    m.open(p);
                                    return null;
                                },
                                q.engine().mainExecutor());
    }
}
