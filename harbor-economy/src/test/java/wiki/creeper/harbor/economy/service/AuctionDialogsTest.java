package wiki.creeper.harbor.economy.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import wiki.creeper.harbor.common.content.ContentLoader;
import wiki.creeper.harbor.common.content.type.CoreContent;
import wiki.creeper.harbor.common.content.type.Messages;
import wiki.creeper.harbor.core.message.MessageManager;
import wiki.creeper.harbor.economy.content.EconomyContent;
import wiki.creeper.harbor.fishing.content.FishingContent;

class AuctionDialogsTest {
    @Test
    void listingLoreSeparatesStackPriceAndActions() {
        var loader = new ContentLoader();
        loader.register(Messages.TYPE);
        var snapshot = loader.load(Path.of("../content")).orThrow();
        var messages =
                new MessageManager(
                        () -> snapshot.single(Messages.TYPE),
                        TagResolver::empty,
                        LoggerFactory.getLogger(AuctionDialogsTest.class));
        var end = Instant.parse("2027-01-03T04:33:57Z");
        var row =
                new AuctionHouse.Row(
                        1,
                        UUID.randomUUID(),
                        "seller",
                        null,
                        "item/boat/repair_kit",
                        "선박 수리 키트",
                        "gear",
                        "common",
                        false,
                        "",
                        2,
                        24000,
                        12000,
                        0.05,
                        end,
                        end.minusSeconds(3600));
        var plain = PlainTextComponentSerializer.plainText();
        var buyer =
                AuctionMenu.listingLore(messages, row, false, false, end.minusSeconds(60)).stream()
                        .map(plain::serialize)
                        .toList();
        assertEquals("총 구매가  24,000G · 2개", buyer.getFirst());
        assertEquals("개당 가격  12,000G", buyer.get(1));
        assertTrue(buyer.getLast().contains("구매 확인"));
        var owner = AuctionMenu.listingLore(messages, row, true, false, end.minusSeconds(1));
        assertTrue(plain.serialize(owner.getLast()).contains("등록 취소"));
        assertTrue(plain.serialize(owner.get(3)).contains("1분 미만"));
        assertTrue(
                plain.serialize(
                                AuctionMenu.listingLore(
                                                messages, row, true, true, end.minusSeconds(1))
                                        .getLast())
                        .contains("매물 조회"));
        assertTrue(
                plain.serialize(AuctionMenu.listingLore(messages, row, false, false, end).getLast())
                        .contains("판매 종료"));
    }

    @Test
    void displayedGoldRoundTripsWithoutChangingTheAmount() {
        var range = new AuctionMath.Bounds(1, AuctionDialogs.MAX_PRICE);
        assertEquals("1,000", AuctionDialogs.gold(1000));
        assertEquals("1,000,000,000", AuctionDialogs.gold(AuctionDialogs.MAX_PRICE));
        for (long value : List.of(1L, 999L, 1000L, 1234567L, AuctionDialogs.MAX_PRICE)) {
            assertEquals(
                    value, AuctionDialogs.parse(AuctionDialogs.gold(value), range).orElseThrow());
        }
        for (var invalid : List.of("1,,000", "10,00", "1,000,", ",123", "1,000,000,001")) {
            assertTrue(AuctionDialogs.parse(invalid, range).isEmpty());
        }
    }

    @Test
    void listingAndCancellationAreLimitedToThePlayHarborMarketOrStaff() {
        double missing = Double.POSITIVE_INFINITY;
        assertTrue(AuctionHouse.tradingArea("play", 8, 64, false));
        assertFalse(AuctionHouse.tradingArea("play", 8, 64.01, false));
        assertTrue(AuctionHouse.tradingArea("play", 8, missing, true));
        assertFalse(AuctionHouse.tradingArea("play", 8, missing, false));
        assertFalse(AuctionHouse.tradingArea("play", 6, 49, false));
        for (var server : List.of("lobby", "island", "instance")) {
            assertFalse(AuctionHouse.tradingArea(server, 8, 0, true));
        }
    }

    @Test
    void listingInputHonorsBothTheStackRangeAndTheCommandLimit() {
        var stack = new AuctionMath.Bounds(13, 451);
        for (int price : List.of(13, 222, 451)) {
            assertEquals(price, AuctionDialogs.parse(" " + price + " ", stack).orElseThrow());
        }
        for (String invalid : List.of("", "12", "452", "-1", "+14", "2.5", "1e2", "1 5", "15G")) {
            assertTrue(AuctionDialogs.parse(invalid, stack).isEmpty(), invalid);
        }
        var expensive = new AuctionMath.Bounds(1, Long.MAX_VALUE);
        assertEquals(1_000_000_000L, AuctionDialogs.parse("1000000000", expensive).orElseThrow());
        assertTrue(AuctionDialogs.parse("1000000001", expensive).isEmpty());
        assertTrue(AuctionDialogs.parse("9".repeat(40), expensive).isEmpty());
        assertTrue(AuctionDialogs.parse("0", expensive).isEmpty());
    }

    @Test
    void noticeQuantityDoesNotAcceptASecondArgumentOrAPrice() {
        assertEquals(1, WantedEditor.quantity("1").orElseThrow());
        assertEquals(64, WantedEditor.quantity("64").orElseThrow());
        for (String invalid : List.of("", "0", "-2", "65", "999", "2 5", "2G", "2.0"))
            assertTrue(WantedEditor.quantity(invalid).isEmpty());
    }

    @Test
    void searchUsesActiveDefinitionsAndExcludesUntradeableAndNonMaterialItems() {
        var loader = new ContentLoader();
        CoreContent.register(loader);
        FishingContent.TYPES.forEach(loader::register);
        EconomyContent.TYPES.forEach(loader::register);
        var snapshot = loader.load(Path.of("../content")).orThrow();
        var choices = WantedEditor.choices(snapshot, "");
        assertEquals(choices.stream().distinct().sorted().toList(), choices);
        assertTrue(WantedEditor.choices(snapshot, "항구고 등").contains("항구 고등어"));
        assertTrue(WantedEditor.choices(snapshot, "산호조각").contains("산호 조각"));
        assertFalse(choices.contains("해구의 군주"));
        assertFalse(choices.contains("산호 카본 낚싯대"));
        assertFalse(choices.contains("야자섬유"));
        assertTrue(WantedEditor.choices(snapshot, "%_").isEmpty());
    }

    @Test
    void boardPagingPreservesMarketFiltersSortAndReadOnlyMode() {
        var market = new AuctionMenu.View("fish", "고등어", false, 3, AuctionSort.PRICE_ASC);
        var board = new WantedBoard.View(true, 0, market);
        assertEquals(board, board.at(3).at(0));
        assertEquals(market, board.at(3).market());
        assertTrue(board.at(3).lobby());
    }
}
