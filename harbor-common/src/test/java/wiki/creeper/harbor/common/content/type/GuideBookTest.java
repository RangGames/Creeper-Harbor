package wiki.creeper.harbor.common.content.type;

import static org.junit.jupiter.api.Assertions.*;

import java.io.StringReader;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.ContentLoader;
import wiki.creeper.harbor.common.content.ParseContext;
import wiki.creeper.harbor.common.util.ValidationErrors;
import wiki.creeper.harbor.common.yaml.YamlNode;

class GuideBookTest {
    private static final String SAMPLE =
            """
        sections:
          - title: 거래
            guides:
              - id: auction
                name: 경매장
                first: 경매장을 처음 이용하셨어요!
                aliases: [경매, 내 물건]
                pages:
                  - title: 팔기
                    steps: [가격을 적으세요., 수량을 확인하세요.]
                    tip: 묶음 전체의 가격이에요.
        """;

    private static GuideBook read(String source, ValidationErrors errors) {
        var yaml = YamlNode.parse("guides.yml", new StringReader(source), errors).orElseThrow();
        return GuideBook.parse(yaml, new ParseContext());
    }

    @Test
    void everyBundledTopicHasOnePageSetAndAnUnambiguousRoute() {
        var loader = new ContentLoader();
        loader.register(GuideBook.TYPE);
        loader.register(HelpBook.TYPE);
        var snapshot = loader.load(Path.of("../content")).orThrow();
        var book = snapshot.single(GuideBook.TYPE);
        var help = snapshot.single(HelpBook.TYPE);
        assertFalse(help.sections().isEmpty());
        for (var section : help.sections()) {
            for (var entry : section.entries()) {
                assertTrue(book.exact(entry.root()).isPresent(), entry::command);
            }
        }
        assertEquals(8, book.sections().size());
        var all = book.sections().stream().flatMap(s -> s.entries().stream()).toList();
        assertEquals(GuideTopic.values().length, all.size());
        for (GuideTopic topic : GuideTopic.values()) {
            var entry = book.find(topic).orElseThrow();
            assertEquals(entry, book.exact(topic.id()).orElseThrow());
            assertEquals(entry, book.exact(entry.name()).orElseThrow());
            assertFalse(entry.pages().isEmpty());
            assertEquals(0, entry.startPage(topic.id()));
            for (int i = 0; i < entry.pages().size(); i++) {
                for (String query : entry.pages().get(i).aliases()) {
                    assertEquals(entry, book.exact(query).orElseThrow());
                    assertEquals(entry, book.search(query).getFirst());
                    assertEquals(i, entry.startPage("/" + query));
                }
            }
            assertTrue(entry.first().contains("처음") || entry.first().contains("첫"));
            for (String alias : entry.aliases()) {
                assertEquals(entry, book.search("/" + alias).getFirst());
            }
            topic.command().ifPresent(cmd -> assertTrue(cmd.matches("[가-힣]+( [가-힣]+)*")));
        }
        assertEquals(GuideTopic.AUCTION, book.exact(" /경 매 ").orElseThrow().topic());
        assertEquals(GuideTopic.AUCTION, book.exact("Auction").orElseThrow().topic());
        assertEquals("물건 팔기", book.search("경매").getFirst().pages().getFirst().title());
        assertEquals(GuideTopic.PARTY, book.search("파티").getFirst().topic());
        assertTrue(book.search("예상 판매가").stream().anyMatch(e -> e.topic() == GuideTopic.USES));
        assertEquals(1, book.exact("경매주문").orElseThrow().startPage("경매 주문"));
        assertTrue(book.search(" / ").isEmpty());
        assertTrue(book.search("없는가이드xyz").isEmpty());
    }

    @Test
    void optionalEmptyFileDisablesHintsAndLoadedPagesAreImmutable() {
        var errors = new ValidationErrors();
        assertTrue(read("{}", errors).sections().isEmpty());
        var book = read(SAMPLE, errors);
        assertTrue(errors.isEmpty(), errors.format());
        assertEquals(List.of("경매", "내 물건"), book.exact("내물건").orElseThrow().aliases());
        assertTrue(book.find(GuideTopic.FISHING).isEmpty());
        assertThrows(UnsupportedOperationException.class, () -> book.sections().clear());
        var entry = book.find(GuideTopic.AUCTION).orElseThrow();
        assertThrows(
                UnsupportedOperationException.class,
                () -> entry.pages().getFirst().steps().clear());
        assertThrows(UnsupportedOperationException.class, () -> entry.aliases().clear());
    }

    @Test
    void malformedContentCannotChangeTheCommandOrBreakNavigation() {
        for (String invalid :
                Set.of(
                        SAMPLE.replace("auction", "fake"),
                        SAMPLE.replace("경매장\n", "경매\n"),
                        SAMPLE.replace("id: auction", "id: auction\n        command: op"),
                        SAMPLE.replace("내 물건", "경 매"),
                        SAMPLE.replace("steps: [", "aliases: [경 매]\n            steps: ["),
                        SAMPLE.replace("가격을 적으세요., ", ""),
                        SAMPLE.replace("묶음 전체의 가격이에요.", "s".repeat(49)),
                        SAMPLE.replace("묶음 전체의 가격이에요.", "\"one\\ntwo\""),
                        SAMPLE + SAMPLE.substring(SAMPLE.indexOf("      - id:")),
                        SAMPLE
                                + SAMPLE.substring(SAMPLE.indexOf("      - id:"))
                                        .replace("auction", "party"),
                        "sections: [{title: 거래, guides: []}]")) {
            var errors = new ValidationErrors();
            read(invalid, errors);
            assertFalse(errors.isEmpty(), invalid);
        }
    }
}
