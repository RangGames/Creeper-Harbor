package wiki.creeper.harbor.web.http;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import wiki.creeper.harbor.collection.api.CollectionCell;
import wiki.creeper.harbor.collection.api.CollectionEntry;
import wiki.creeper.harbor.collection.api.CollectionScope;
import wiki.creeper.harbor.collection.api.CollectionService;
import wiki.creeper.harbor.collection.api.RecordEntry;
import wiki.creeper.harbor.collection.api.RecordService;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.id.FishId;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.SkillId;
import wiki.creeper.harbor.economy.api.AuctionListingInfo;
import wiki.creeper.harbor.economy.api.AuctionPage;
import wiki.creeper.harbor.economy.api.AuctionService;
import wiki.creeper.harbor.economy.api.AuctionTrades;
import wiki.creeper.harbor.economy.api.PriceService;
import wiki.creeper.harbor.jobs.api.JobsService;
import wiki.creeper.harbor.quest.api.QuestRecord;
import wiki.creeper.harbor.quest.api.QuestService;
import wiki.creeper.harbor.season.api.League;
import wiki.creeper.harbor.season.api.RankEntry;
import wiki.creeper.harbor.season.api.RankingBoard;
import wiki.creeper.harbor.season.api.RankingService;
import wiki.creeper.harbor.web.relay.EventRelay;

/**
 * Routes that use module services (market, auctions, records, rankings, player collection and
 * quests): only module api calls, never module tables. Each register (or handler) is used only when
 * its module is enabled (loading the class without the module api only fails at the references in
 * method bodies, so check {@link CoreRoutes#enabled} before calling).
 *
 * <p>Module records are mapped to explicit snake_case maps here (never serialized as-is), with
 * enum-like values as lowercase keys.
 */
public final class ModuleRoutes {

    static final List<String> CATEGORIES =
            List.of("all", "fish", "gear", "bait", "material", "food", "other");
    static final List<String> LEAGUES = List.of("bronze", "silver", "gold", "all");

    /** Maximum auctions per page. */
    static final int AUCTION_MAX = 200;

    private ModuleRoutes() {}

    // ------------------------------------------------------------------ Economy

    public static void economy(Router router, Calls calls) {
        router.get("market/quote", "길이별 품질 1~5 한 마리 견적", r -> quote(calls, r));
        router.get(
                "market/forecast/{uuid}",
                "이번 시즌 시세 예측",
                "market_forecast",
                r -> forecast(calls, r.param("uuid")));
        router.get("market", "어종 시세와 품질별 한 마리 판매가 (개인 보너스 제외)", r -> market(calls));
        router.get(
                "auctions/trades",
                "진행 중인 매물과 같은 조건의 체결 내역과 통계 (?listing_id=…&days=7|30)",
                r -> {
                    long id = r.queryLong("listing_id", 0, 0, Long.MAX_VALUE);
                    if (id < 1)
                        throw Router.ApiException.badParameter(
                                "listing_id", "매물 번호가 필요해요", List.of());
                    int days = Integer.parseInt(r.queryChoice("days", "7", List.of("7", "30")));
                    AuctionService auctions = service(calls, AuctionService.class);
                    var trades =
                            calls.await(auctions.trades(id, days))
                                    .orElseThrow(
                                            () ->
                                                    new Router.ApiException(
                                                            404,
                                                            "listing_not_found",
                                                            "진행 중인 매물이 없어요"));
                    return auctionTrades(trades);
                });
        router.get(
                "auctions",
                "경매 진행 중 목록, 최신순 (?category=all|fish|gear|bait|material|food|other&limit=50&cursor=<next>)",
                r ->
                        auctions(
                                calls,
                                r.queryChoice("category", "all", CATEGORIES),
                                r.queryInt("limit", 50, 1, AUCTION_MAX),
                                r.queryLong("cursor", 0, 0, Long.MAX_VALUE)));
    }

    private static Object market(Calls calls) throws Router.ApiException {
        PriceService prices = service(calls, PriceService.class);
        List<FishDef> fish =
                calls.api().content().snapshot().all(FishDef.TYPE).values().stream()
                        .sorted(Comparator.comparingInt(FishDef::no))
                        .toList();
        return calls.main(
                () -> {
                    List<Map<String, Object>> out = new ArrayList<>();
                    for (FishDef f : fish) {
                        out.add(marketRow(prices, f, (f.sizeMin() + f.sizeMax()) / 2));
                    }
                    return out;
                });
    }

    static double trophyMax(FishDef f) {
        return f.sizeMax() > f.sizeMin() ? Math.floor(f.sizeMax() * 1.20 * 10) / 10 : f.sizeMax();
    }

    static Map<String, Object> marketRow(PriceService prices, FishDef f, double size) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("fish", f.id().toString());
        m.put("no", f.no());
        m.put("name", f.name());
        m.put("grade", f.grade().key());
        m.put("region", f.region().id().toString());
        m.put("size_min_cm", f.sizeMin());
        m.put("size_max_cm", f.sizeMax());
        m.put("trophy_max_cm", trophyMax(f));
        m.put("size_cm", size);
        m.put("coefficient", round(prices.coefficient(f.id())));
        m.put("base_price", f.basePrice());
        List<Long> cents = prices.referenceCents(f, size);
        m.put("sellable", f.sellable() && !f.releaseOnly());
        m.put("prices_by_quality", cents.stream().map(v -> v / 100).toList());
        m.put("prices_by_quality_cents", cents);
        prices.marketHour(f.id()).ifPresent(hour -> m.put("market_hour", hour.toString()));
        prices.previousCoefficient(f.id())
                .ifPresent(value -> m.put("coefficient_24h_ago", round(value)));
        return m;
    }

    static double parseSize(String raw, double min, double max) throws Router.ApiException {
        if (raw.matches("[0-9]{1,9}([.][0-9])?")) {
            double value = Double.parseDouble(raw);
            if (value >= min && value <= max) return value;
        }
        throw Router.ApiException.badParameter(
                "size_cm", min + "~" + max + " cm, 0.1 cm 단위", List.of());
    }

    private static Object quote(Calls calls, Router.Request r) throws Router.ApiException {
        var id =
                HarborId.tryParse(r.query("fish", ""))
                        .orElseThrow(
                                () ->
                                        Router.ApiException.badParameter(
                                                "fish", "어종 ID가 필요합니다", List.of()));
        FishDef fish =
                calls.api()
                        .content()
                        .snapshot()
                        .get(FishDef.TYPE, id)
                        .orElseThrow(
                                () -> new Router.ApiException(404, "not_found", "등록되지 않은 어종입니다"));
        double size = parseSize(r.query("size_cm", ""), fish.sizeMin(), trophyMax(fish));
        PriceService prices = service(calls, PriceService.class);
        return calls.main(() -> marketRow(prices, fish, size));
    }

    private static Object forecast(Calls calls, String raw) throws Router.ApiException {
        UUID player;
        try {
            player = UUID.fromString(raw);
            if (!player.toString().equalsIgnoreCase(raw)) throw new IllegalArgumentException();
        } catch (IllegalArgumentException e) {
            throw Router.ApiException.badParameter("uuid", "UUID 형식이 올바르지 않습니다", List.of());
        }
        if (!CoreRoutes.enabled("Harbor-Jobs")) {
            throw new Router.ApiException(503, "unavailable", "직업 서비스가 없습니다");
        }
        var jobs = service(calls, JobsService.class);
        var skill = SkillId.parse("skill/economy_3/market_forecast");
        int rank = calls.await(calls.main(() -> jobs.storedRank(player, skill)));
        PriceService prices = service(calls, PriceService.class);
        return calls.main(
                () ->
                        forecastRows(
                                rank,
                                prices,
                                calls.api().content().snapshot().all(FishDef.TYPE).values()));
    }

    static Map<String, Object> forecastRows(int rank, PriceService prices, Iterable<FishDef> fish) {
        if (rank < 1) return Map.of("can_forecast", false);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (FishDef f : fish) {
            if (!f.sellable() || f.releaseOnly()) continue;
            var next = prices.nextCoefficient(f.id());
            var hour = prices.marketHour(f.id());
            if (next.isPresent() && hour.isPresent()) {
                rows.add(
                        Map.of(
                                "fish",
                                f.id().toString(),
                                "next",
                                round(next.getAsDouble()),
                                "market_hour",
                                hour.get().toString()));
            }
        }
        return Map.of("can_forecast", true, "items", rows);
    }

    /**
     * Active, unexpired listings newest first (id descending) through Economy {@link
     * AuctionService#activePage} (read from the DB, no cache) so pages can go past the in-game
     * screen's 45-row page. Keyset pagination: cursor = the previous page's next (a listing id;
     * listings with a smaller id follow). next is absent on the last page.
     */
    private static Object auctions(Calls calls, String category, int limit, long cursor)
            throws Router.ApiException {
        AuctionService auctions = service(calls, AuctionService.class);
        AuctionPage page = calls.await(auctions.activePage(category, cursor, limit));
        return auctionPage(page);
    }

    static Map<String, Object> auctionTrades(AuctionTrades data) {
        return Map.of(
                "item_id", data.itemId(),
                "as_of", data.asOf().toString(),
                "days", data.days(),
                "comparable", data.comparable(),
                "lore", data.lore(),
                "items",
                        data.sales().stream()
                                .map(
                                        s ->
                                                Map.of(
                                                        "sold_at",
                                                        s.soldAt().toString(),
                                                        "amount",
                                                        s.amount(),
                                                        "price",
                                                        s.price()))
                                .toList(),
                "series",
                        data.series().stream()
                                .map(
                                        b ->
                                                Map.of(
                                                        "days_ago",
                                                        b.daysAgo(),
                                                        "trade_count",
                                                        b.trades(),
                                                        "volume",
                                                        b.volume(),
                                                        "total_price",
                                                        b.total(),
                                                        "min_unit_cents",
                                                        b.minUnitCents(),
                                                        "max_unit_cents",
                                                        b.maxUnitCents()))
                                .toList());
    }

    static Map<String, Object> auctionPage(AuctionPage page) {
        Map<String, Object> out = new LinkedHashMap<>();
        OptionalLong next = page.next();
        if (next.isPresent()) {
            out.put("next", String.valueOf(next.getAsLong()));
        }
        out.put("items", page.items().stream().map(ModuleRoutes::auctionRow).toList());
        if (page.refreshAt() > 0) {
            out.put(
                    "featured",
                    page.featured().stream()
                            .map(
                                    pick -> {
                                        var row = auctionRow(pick.listing());
                                        row.put(
                                                "featured_tier",
                                                pick.tier() == 2 ? "premium_plus" : "premium");
                                        return row;
                                    })
                            .toList());
            out.put(
                    "featured_refresh_at",
                    java.time.Instant.ofEpochSecond(page.refreshAt()).toString());
        }
        return out;
    }

    private static Map<String, Object> auctionRow(AuctionListingInfo l) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", l.id());
        m.put("seller", l.seller().toString());
        m.put("seller_name", l.sellerName());
        m.put("item_id", l.itemId());
        m.put("item_name", l.itemName());
        if (l.iconKey() != null) m.put("icon_key", l.iconKey());
        m.put("category", l.category());
        m.put("amount", l.amount());
        m.put("price", l.price());
        m.put("created_at", l.createdAt().toString());
        m.put("expires_at", l.expiresAt().toString());
        return m;
    }

    // ------------------------------------------------------------------ Collection

    public static void collection(Router router, Calls calls) {
        router.get(
                "records",
                "어종 서버 기록 (?fish=<어종 ID>&league=bronze|silver|gold|all&limit=10)",
                r ->
                        records(
                                calls,
                                r.query("fish", ""),
                                r.queryChoice("league", "all", LEAGUES),
                                r.queryInt("limit", 10, 1, 10)));
    }

    /**
     * players/{id}/collection: stored cells through Collection {@link
     * CollectionService#storedEntries} (registered at the CoreRoutes position when Collection is
     * enabled).
     */
    static Object playerCollection(Calls calls, String id, String scope)
            throws Router.ApiException {
        UUID uuid = CoreRoutes.resolve(calls, id);
        boolean season = scope.equals("season");
        int seasonNo = calls.api().infra().season().value();
        int total = calls.api().content().snapshot().all(FishDef.TYPE).size();
        CollectionService collection = service(calls, CollectionService.class);
        List<CollectionCell> cells =
                calls.await(
                        collection.storedEntries(
                                uuid, season ? CollectionScope.SEASON : CollectionScope.TOTAL));
        List<Map<String, Object>> entries = new ArrayList<>();
        for (CollectionCell cell : cells) {
            CollectionEntry e = cell.entry();
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("fish", cell.fish().toString());
            m.put("first_caught", e.firstCaught().toString());
            m.put("max_size", e.maxSize());
            m.put("best_quality", e.bestQuality());
            m.put("catch_count", e.count());
            EventRelay.contentName(calls.api(), cell.fish().id())
                    .ifPresent(n -> m.put("fish_name", n));
            entries.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("scope", scope);
        if (season) {
            out.put("season", seasonNo);
        }
        out.put("registered", entries.size());
        out.put("total", total);
        out.put("percent", total == 0 ? 0 : Math.round(entries.size() * 1000.0 / total) / 10.0);
        out.put("entries", entries);
        return out;
    }

    private static Object records(Calls calls, String fish, String league, int limit)
            throws Router.ApiException {
        Optional<HarborId> id = HarborId.tryParse(fish).filter(h -> h.hasPrefix(FishId.PREFIX));
        if (id.isEmpty()
                || calls.api().content().snapshot().get(FishDef.TYPE, id.get()).isEmpty()) {
            throw new Router.ApiException(404, "fish_not_found", "없는 어종입니다: " + fish);
        }
        RecordService records = service(calls, RecordService.class);
        FishId fishId = new FishId(id.get());
        List<RecordEntry> top = calls.main(() -> records.serverTop(fishId, league, limit));
        List<Map<String, Object>> out = new ArrayList<>();
        int rank = 0;
        for (RecordEntry e : top) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("rank", ++rank);
            m.put("player", e.player().toString());
            m.put("name", e.name());
            m.put("size", e.size());
            m.put("caught_at", e.caughtAt().toString());
            out.add(m);
        }
        return out;
    }

    // ------------------------------------------------------------------ Quest

    /**
     * players/{id}/quests through Quest {@link QuestService#storedQuests}: current season rows plus
     * main quests carried over from earlier seasons, one per quest (latest season's row, as in the
     * game), sorted by quest ID.
     */
    static Object playerQuests(Calls calls, String id) throws Router.ApiException {
        UUID uuid = CoreRoutes.resolve(calls, id);
        int season = calls.api().infra().season().value();
        QuestService quests = service(calls, QuestService.class);
        List<QuestRecord> records = calls.await(quests.storedQuests(uuid));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (QuestRecord r : records) {
            Map<String, Object> q = new LinkedHashMap<>();
            q.put("quest", r.quest().toString());
            q.put("main", r.main());
            q.put("season", r.season());
            q.put("state", r.state().name().toLowerCase(Locale.ROOT));
            q.put("updated_at", r.updatedAt().toString());
            EventRelay.contentName(calls.api(), r.quest().id())
                    .ifPresent(n -> q.put("quest_name", n));
            rows.add(q);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("season", season);
        out.put("quests", rows);
        return out;
    }

    // ------------------------------------------------------------------ Season

    public static void season(Router router, Calls calls) {
        router.get("rankings", "랭킹 보드 목록", r -> boards(calls));
        router.get(
                "rankings/{board}",
                "랭킹 순위표 (?league=bronze|silver|gold|all, 보드별 주기 집계 캐시)",
                r -> board(calls, r.param("board"), r.queryChoice("league", "all", LEAGUES)));
    }

    private static Object boards(Calls calls) throws Router.ApiException {
        RankingService rankings = service(calls, RankingService.class);
        return calls.main(
                () ->
                        rankings.boards().stream()
                                .map(
                                        b -> {
                                            Map<String, Object> m = new LinkedHashMap<>();
                                            m.put("id", b.id());
                                            m.put("name", b.name());
                                            m.put(
                                                    "leagues",
                                                    b.leagues().stream().map(League::key).toList());
                                            m.put("size", b.size());
                                            return m;
                                        })
                                .toList());
    }

    private static Object board(Calls calls, String board, String leagueKey)
            throws Router.ApiException {
        RankingService rankings = service(calls, RankingService.class);
        Optional<League> league = League.parse(leagueKey);
        if (league.isEmpty()) {
            throw Router.ApiException.badParameter(
                    "league", "league는 " + String.join(", ", LEAGUES) + " 중 하나여야 합니다", LEAGUES);
        }
        League chosen = league.get();
        if (calls.main(() -> rankings.boardDef(board).isEmpty())) {
            throw new Router.ApiException(404, "board_not_found", "없는 보드입니다: " + board);
        }
        var allowed =
                calls.main(
                        () ->
                                rankings.boardDef(board).orElseThrow().leagues().stream()
                                        .map(League::key)
                                        .toList());
        if (!allowed.contains(chosen.key()))
            throw Router.ApiException.badParameter(
                    "league", "이 보드에서 지원하는 리그는 " + String.join(", ", allowed) + "입니다", allowed);
        RankingBoard b = calls.main(() -> rankings.board(board, chosen));
        return boardJson(b);
    }

    /** RankingBoard → snake_case map (league as lowercase key). */
    static Map<String, Object> boardJson(RankingBoard b) {
        List<Map<String, Object>> entries = new ArrayList<>();
        for (RankEntry e : b.entries()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("rank", e.rank());
            var uuid = e.uuid();
            if (uuid != null) {
                m.put("uuid", uuid.toString());
            }
            m.put("name", e.name());
            m.put("value", e.value());
            m.put("secondary", e.secondary());
            m.put("achieved_at", e.achievedAt().toString());
            m.put("members", e.members());
            entries.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("board", b.board());
        out.put("league", b.league().key());
        out.put("season", b.season());
        out.put("computed_at", b.computedAt().toString());
        out.put("entries", entries);
        return out;
    }

    // ------------------------------------------------------------------ helpers

    private static <T> T service(Calls calls, Class<T> type) throws Router.ApiException {
        return calls.api()
                .service(type)
                .orElseThrow(
                        () ->
                                new Router.ApiException(
                                        503, "unavailable", type.getSimpleName() + " 서비스가 없습니다"));
    }

    private static double round(double v) {
        return Math.round(v * 1000) / 1000.0;
    }
}
