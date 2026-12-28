package wiki.creeper.harbor.core.relay;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import java.util.List;
import java.util.Locale;
import wiki.creeper.harbor.core.api.PartyRoles;

/** Only player commands absent from the lobby. Never mirror the raw server command map. */
record LobbyRoutes<S>(Command<S> run, RouteNames names) {
    static final List<String> LABELS =
            List.of(
                    "가방", "낚시", "낚싯대", "노틸러스", "달력", "대회기록", "던전", "무인도", "물고기떼", "미끼", "벌목", "보스",
                    "보스수첩", "비행선", "사용처", "선박", "수리", "어장", "어획전시", "여정", "요리", "요리납품", "요리책",
                    "요리판매", "유목", "의뢰", "이벤트", "일정", "잠금", "제련", "제련소", "제작", "조선소", "지도", "채집",
                    "철제련", "큰손", "탈출", "통발", "판매", "항해", "항해지도", "해도", "해상", "해상이벤트");
    private static final List<String> TOPICS =
            List.of(
                    "1장", "2장", "3장", "4장", "남은", "주민", "실습", "전직", "제작", "도감", "선박", "통발", "난파선",
                    "불꽃", "항구", "생활", "교류", "기록", "빙해", "알림");

    private LiteralArgumentBuilder<S> literal(String word) {
        return LiteralArgumentBuilder.literal(word);
    }

    private void children(LiteralArgumentBuilder<S> parent, String... options) {
        for (String option : options) parent.then(literal(option).executes(run));
    }

    private RequiredArgumentBuilder<S, String> argument(String key, List<String> choices) {
        return RequiredArgumentBuilder.<S, String>argument(
                        key,
                        key.equals("지역")
                                ? StringArgumentType.word()
                                : StringArgumentType.greedyString())
                .suggests(
                        (ctx, b) -> {
                            String prefix = b.getRemainingLowerCase();
                            for (String choice : choices) {
                                String lower = choice.toLowerCase(Locale.ROOT);
                                if (lower.startsWith(prefix)) b.suggest(choice);
                                if (key.equals("기록 대상")
                                        && prefix.startsWith(lower + " ")
                                        && (lower + " 전체").startsWith(prefix))
                                    b.suggest(choice + " 전체");
                            }
                            return b.buildFuture();
                        })
                .executes(run);
    }

    LiteralArgumentBuilder<S> root(String label) {
        var root = literal(label).executes(run);
        switch (label) {
            case "낚시" -> children(root, "날씨", "설정", "요약");
            case "판매" -> children(root, "손", "전부");
            case "선박" -> children(root, "소환", "회수", "화물", "정보");
            case "항해", "해도", "비행선" -> {
                if (label.equals("항해"))
                    children(root, "무역", "무인도", "탐사", "용암", "공허", "귀항", "건너뛰기", "취소");
                if (label.equals("해도"))
                    root.then(literal("지도").then(argument("지역", names.regions())));
                if (label.equals("비행선")) children(root, "취소");
                root.then(argument("지역", names.regions()));
            }
            case "어장", "물고기떼" ->
                    root.then(
                            RequiredArgumentBuilder.<S, String>argument(
                                            "위치", StringArgumentType.word())
                                    .executes(run));
            case "어획전시" -> {
                children(root, "내기록", "철회");
                root.then(
                        literal("등록")
                                .then(
                                        RequiredArgumentBuilder.<S, String>argument(
                                                        "이야기", StringArgumentType.greedyString())
                                                .executes(run)));
            }
            case "여정" -> root.then(argument("주제", TOPICS));
            case "던전" -> {
                children(root, "나가기", "갈림길");
                for (String action : List.of("입장", "정보", "기록"))
                    root.then(
                            literal(action).executes(run).then(argument("던전명", names.dungeons())));
            }
            case "보스" -> {
                children(root, "보상", "카메라");
                root.then(literal("정보").executes(run).then(argument("보스명", names.bosses())));
                root.then(literal("입장").executes(run).then(argument("공격대", names.raids())));
                root.then(literal("기록").executes(run).then(argument("기록 대상", names.bosses())));
                root.then(
                        literal("역할")
                                .then(
                                        argument(
                                                "역할명",
                                                PartyRoles.ROLES.stream()
                                                        .map(PartyRoles::label)
                                                        .toList())));
            }
            default -> {}
        }
        return root;
    }
}
