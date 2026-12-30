package wiki.creeper.harbor.world.housing;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.content.type.GuideTopic;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.gui.MenuIcons;
import wiki.creeper.harbor.world.housing.BuildHistory.Edit;
import wiki.creeper.harbor.world.housing.FleetRights.Permission;
import wiki.creeper.harbor.world.housing.HousingManager.PlotState;

/** Only the captain standing on this fleet plot can open or operate these menus. */
record FleetBuildMenu(FleetBuild builds, PlotState state, Player p) {
    private void button(
            Menu m, int slot, Material icon, String label, Runnable action, String... lore) {
        m.button(
                slot,
                MenuIcons.of(
                        icon,
                        Component.text(label),
                        Arrays.stream(lore).map(line -> (Component) Component.text(line)).toList()),
                e ->
                        m.afterClick(
                                p,
                                () -> {
                                    if (builds.captain(p, state)) action.run();
                                    else p.closeInventory();
                                }));
    }

    private <T> void read(Menu menu, CompletableFuture<T> future, Consumer<T> done) {
        var _ =
                future.whenCompleteAsync(
                        (result, error) -> {
                            if (error != null) {
                                builds.kit.log().warn("Fleet management failed", error);
                                p.sendMessage("선단 정보를 불러오지 못했어요. 다시 시도해 주세요.");
                                return;
                            }
                            if (builds.captain(p, state))
                                menu.ifOpen(p, () -> done.accept(result)).run();
                        },
                        builds.kit.tasks().main());
    }

    void open(int page) {
        var fleet = state.info.owner();
        Map<UUID, String> names = new LinkedHashMap<>();
        state.rights.entrySet().stream()
                .sorted(Comparator.comparing(e -> e.getValue().name()))
                .forEach(e -> names.put(e.getKey(), e.getValue().name()));
        Menu menu = new Menu(Component.text("선단 건축 관리 · " + (page + 1)), 6);
        members(menu, names, page);
        menu.guide(GuideTopic.BUILDING).open(p);
        read(
                menu,
                builds.kit
                        .api()
                        .database()
                        .async(
                                c ->
                                        BuildHistory.authors(
                                                c,
                                                fleet,
                                                state.info.plotId(),
                                                System.currentTimeMillis() - BuildHistory.DAY)),
                old -> {
                    for (var actor : old) names.putIfAbsent(actor.id(), actor.name());
                    members(menu, names, page);
                });
    }

    private void members(Menu menu, Map<UUID, String> names, int page) {
        int start = page * 45;
        int i = 0;
        for (var row : names.entrySet()) {
            if (i++ < start) continue;
            if (i > start + 45) break;
            UUID id = row.getKey();
            var member = state.rights.get(id);
            String status =
                    member == null ? "이전 선원 · 기록만" : member.captain() ? "선장 · 기록만" : "권한 관리 · 기록";
            button(
                    menu,
                    i - start - 1,
                    member == null ? Material.BOOK : Material.PLAYER_HEAD,
                    row.getValue(),
                    () -> person(id, row.getValue()),
                    status);
        }
        if (page > 0) button(menu, 45, Material.ARROW, "이전", () -> open(page - 1));
        button(menu, 49, Material.BARRIER, "닫기", p::closeInventory);
        if (names.size() > start + 45) button(menu, 53, Material.ARROW, "다음", () -> open(page + 1));
    }

    private static String name(Permission key) {
        return switch (key) {
            case PLACE -> "블록 설치";
            case BREAK -> "타인 블록 파괴";
            case INSTANT -> "원터치 파괴";
        };
    }

    private void person(UUID id, String nickname) {
        Menu menu = new Menu(Component.text(nickname + " · 건축 권한 관리"), 4);
        var member = state.rights.get(id);
        long now = System.currentTimeMillis();
        if (member != null && !member.captain()) {
            for (Permission key : Permission.values()) {
                var g = member.grants().get(key);
                String time =
                        g == null || now >= g.until()
                                ? "직급 기본값"
                                : g.until() == Long.MAX_VALUE
                                        ? "상시"
                                        : "남은 시간 " + ((g.until() - now + 59999) / 60000) + "분";
                boolean ok = member.allows(key, now);
                button(
                        menu,
                        switch (key) {
                            case PLACE -> 10;
                            case BREAK -> 13;
                            case INSTANT -> 16;
                        },
                        ok ? Material.LIME_DYE : Material.GRAY_DYE,
                        name(key) + " · " + (ok ? "허용" : "차단"),
                        () -> grant(id, member, key),
                        time,
                        "눌러서 변경");
            }
        }
        button(
                menu,
                22,
                Material.WRITABLE_BOOK,
                "최근 기록 · 개인별 롤백",
                () -> history(menu, id, nickname, 1440, false),
                "최근 24시간 · 아직 되돌리지 않은 기록");
        button(menu, 31, Material.ARROW, "돌아가기", () -> open(0));
        menu.guide(GuideTopic.BUILDING).open(p);
    }

    private void grant(UUID id, FleetRights.Member member, Permission key) {
        Menu menu = new Menu(Component.text(member.name() + " · " + name(key)), 3).oneShot();
        int[] durations = {10, 30, 60, -1, 0};
        String[] labels = {"10분 허용", "30분 허용", "1시간 허용", "상시 허용", "권한 회수"};
        for (int i = 0; i < durations.length; i++) {
            int minutes = durations[i];
            button(
                    menu,
                    11 + i,
                    minutes == 0 ? Material.BARRIER : Material.CLOCK,
                    labels[i],
                    () -> {
                        long until =
                                minutes <= 0
                                        ? Long.MAX_VALUE
                                        : System.currentTimeMillis() + minutes * 60_000L;
                        var fleet = state.info.owner();
                        UUID captain = p.getUniqueId();
                        p.closeInventory();
                        var _ =
                                builds.kit
                                        .api()
                                        .database()
                                        .async(
                                                c ->
                                                        FleetRights.set(
                                                                c,
                                                                fleet,
                                                                captain,
                                                                id,
                                                                member.joined(),
                                                                key,
                                                                minutes != 0,
                                                                until))
                                        .whenCompleteAsync(
                                                (ok, error) -> {
                                                    if (error != null)
                                                        builds.kit
                                                                .log()
                                                                .warn(
                                                                        "Failed to change fleet grant",
                                                                        error);
                                                    if (Boolean.TRUE.equals(ok)) {
                                                        builds.store.refreshFleet(
                                                                state.info.plotId());
                                                        p.sendMessage(
                                                                member.name()
                                                                        + " 님의 "
                                                                        + name(key)
                                                                        + " 권한을 변경했어요.");
                                                    } else
                                                        p.sendMessage(
                                                                "권한을 바꾸지 못했어요. 선원 목록을 다시 확인해 주세요.");
                                                },
                                                builds.kit.tasks().main());
                    },
                    minutes == 0 ? "다시 허용할 때까지 차단" : "기간이 끝나면 직급 기본 권한으로 돌아가요.");
        }
        button(menu, 22, Material.ARROW, "돌아가기", () -> person(id, member.name()));
        menu.guide(GuideTopic.BUILDING).open(p);
    }

    private void history(Menu from, UUID id, String nickname, int minutes, boolean confirm) {
        long since = System.currentTimeMillis() - minutes * 60_000L;
        var plot = state.info;
        read(
                from,
                builds.recorded()
                        .thenCompose(
                                ignored ->
                                        builds.kit
                                                .api()
                                                .database()
                                                .async(
                                                        c ->
                                                                BuildHistory.read(
                                                                        c,
                                                                        plot.owner(),
                                                                        plot.plotId(),
                                                                        id,
                                                                        since,
                                                                        confirm
                                                                                ? BuildHistory.LIMIT
                                                                                : 36))),
                rows -> {
                    if (confirm) {
                        confirm(id, nickname, minutes, rows);
                        return;
                    }
                    Menu menu = new Menu(Component.text(nickname + " · 최근 24시간"), 6);
                    int slot = 0;
                    for (var edit : rows) {
                        boolean removed = edit.after().equals("minecraft:air");
                        String data = removed ? edit.before() : edit.after();
                        var material = Material.matchMaterial(data.split("\\[", 2)[0]);
                        Component label =
                                Component.text(removed ? "파괴 · " : "설치 · ")
                                        .append(
                                                material == null
                                                        ? Component.text("블록")
                                                        : Component.translatable(
                                                                material.translationKey()));
                        menu.button(
                                slot++,
                                MenuIcons.of(
                                        material != null && material.isItem()
                                                ? material
                                                : Material.PAPER,
                                        label,
                                        List.of(
                                                Component.text(
                                                        (System.currentTimeMillis() - edit.time())
                                                                        / 60000
                                                                + "분 전"),
                                                Component.text(
                                                        "위치 " + edit.x() + ", " + edit.y() + ", "
                                                                + edit.z()))),
                                null);
                    }
                    if (rows.isEmpty())
                        menu.button(
                                22,
                                MenuIcons.of(Material.MAP, Component.text("기록이 없어요."), List.of()),
                                null);
                    for (int period : List.of(10, 60, 1440)) {
                        button(
                                menu,
                                period == 10 ? 38 : period == 60 ? 40 : 42,
                                Material.CLOCK,
                                period(period) + " 롤백",
                                () -> history(menu, id, nickname, period, true),
                                "최근 1,000건까지 · 확인 후 시작");
                    }
                    button(menu, 49, Material.ARROW, "돌아가기", () -> person(id, nickname));
                    menu.guide(GuideTopic.BUILDING).open(p);
                });
    }

    private static String period(int minutes) {
        return minutes == 10 ? "10분" : minutes / 60 + "시간";
    }

    private void confirm(UUID id, String nickname, int minutes, List<Edit> rows) {
        Menu menu =
                new Menu(Component.text(nickname + " · " + period(minutes) + " 롤백"), 3).oneShot();
        if (!rows.isEmpty())
            button(
                    menu,
                    11,
                    Material.LIME_DYE,
                    "대상 " + rows.size() + "건 · 복구 시작",
                    () -> {
                        p.closeInventory();
                        builds.run(p, state, rows);
                    },
                    "파괴 복구 시 내 인벤토리에서 같은 자재를 사용해요.",
                    "일반 자재는 설치자의 부두 가방에 돌려줘요.",
                    "반환이 어렵거나 이후 변경된 칸은 건너뛰어요.");
        else
            menu.button(
                    11, MenuIcons.of(Material.MAP, Component.text("대상 기록이 없어요."), List.of()), null);
        button(menu, 15, Material.BARRIER, "취소", () -> person(id, nickname));
        menu.open(p);
    }
}
