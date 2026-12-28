package wiki.creeper.harbor.core.relay;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import java.util.List;

/** Client-visible grammar matching the Island HousingArgs entry points. */
record DockTree<S>(Command<S> run, SuggestionProvider<S> visits, SuggestionProvider<S> players) {
    private LiteralArgumentBuilder<S> literal(String name) {
        return LiteralArgumentBuilder.literal(name);
    }

    private LiteralArgumentBuilder<S> page(String name) {
        return literal(name)
                .executes(run)
                .then(
                        RequiredArgumentBuilder.<S, Integer>argument(
                                        "페이지", IntegerArgumentType.integer(1))
                                .executes(run));
    }

    private LiteralArgumentBuilder<S> text(String name) {
        return literal(name)
                .then(
                        RequiredArgumentBuilder.<S, String>argument(
                                        "내용", StringArgumentType.greedyString())
                                .executes(run));
    }

    private LiteralArgumentBuilder<S> player(String name, SuggestionProvider<S> provider) {
        return literal(name)
                .then(
                        RequiredArgumentBuilder.<S, String>argument("이름", StringArgumentType.word())
                                .suggests(provider)
                                .executes(run));
    }

    private LiteralArgumentBuilder<S> choice(String name, String... options) {
        var node = literal(name);
        for (String option : options) node.then(literal(option).executes(run));
        return node;
    }

    LiteralArgumentBuilder<S> root() {
        var root = literal("부두").executes(run);
        for (String name :
                List.of(
                        "이동", "성장", "통계", "목록", "메뉴", "정보", "경계", "확장", "랜덤", "설정", "좋아요", "입구",
                        "도구", "상점", "나가기")) root.then(literal(name).executes(run));
        for (String name : List.of("순위", "협업", "최근", "추천목록")) root.then(page(name));
        var browse = page("둘러보기");
        for (String sort : List.of("주간", "인기", "방문", "새", "성장", "협업", "최근", "추천"))
            browse.then(page(sort));
        root.then(browse)
                .then(text("검색").executes(run))
                .then(text("이름"))
                .then(text("인사말"))
                .then(literal("방명록").executes(run).then(text("쓰기")))
                .then(choice("시간", "새벽", "낮", "노을", "밤", "기본"))
                .then(choice("날씨", "맑음", "비", "기본"))
                .then(player("방문", visits).executes(run));
        for (String name : List.of("추방", "차단", "차단해제")) root.then(player(name, players));
        return root.then(
                literal("방문자")
                        .executes(run)
                        .then(player("추가", players).executes(run))
                        .then(player("제거", players).executes(run)));
    }
}
