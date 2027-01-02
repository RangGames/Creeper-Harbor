package wiki.creeper.harbor.support;

import java.util.*;
import java.util.concurrent.*;
import org.bukkit.Bukkit;
import wiki.creeper.harbor.common.ledger.Gold;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.core.api.*;
import wiki.creeper.harbor.quest.api.*;

record Records(HarborApi api, Executor main) implements SupportApi.Reader {
    @Override
    public Map<String, Object> read(
            UUID player, String scope, String currency, String key, String session)
            throws Exception {
        return CompletableFuture.completedFuture(player)
                .thenComposeAsync(
                        ignored -> {
                            if (scope.equals("ledger")) {
                                var unit =
                                        switch (currency) {
                                            case "gold" -> Currency.GOLD;
                                            case "mulbineul" -> Currency.MULBINEUL;
                                            default -> throw new IllegalArgumentException();
                                        };
                                return api.currency()
                                        .history(player, unit, 20)
                                        .thenApply(
                                                rows ->
                                                        Map.<String, Object>of(
                                                                "source",
                                                                "ledger",
                                                                "currency",
                                                                currency,
                                                                "limit",
                                                                20,
                                                                "rows",
                                                                rows.stream()
                                                                        .map(Records::transaction)
                                                                        .toList()));
                            }
                            return quests(player, key, session);
                        },
                        main)
                .get(3, TimeUnit.SECONDS);
    }

    private CompletableFuture<Map<String, Object>> quests(UUID id, String key, String session) {
        var service = api.service(QuestService.class).orElseThrow();
        var p = Bukkit.getPlayer(id);
        var live = new LinkedHashMap<String, Map<String, Object>>();
        if (p != null && p.isOnline() && api.players().get(id).isPresent()) {
            var views = service.active(id);
            var cards = api.service(QuestHudService.class).map(h -> h.cards(p)).orElse(List.of());
            for (var v : views) {
                if (!visible(v.quest().toString()) || !v.state().open()) continue;
                var row = new HashMap<String, Object>();
                row.put("name", v.name());
                row.put("state", v.state().key());
                row.put("source", "live");
                var matches =
                        cards.stream()
                                .filter(
                                        c ->
                                                c.name().equals(v.name())
                                                        && c.main() == v.type().equals("main"))
                                .toList();
                if (matches.size() == 1
                        && views.stream().filter(o -> o.name().equals(v.name())).count() == 1) {
                    row.put(
                            "objectives",
                            matches.getFirst().goals().stream()
                                    .map(
                                            g ->
                                                    Map.of(
                                                            "label", g.text(), "current", g.value(),
                                                            "goal", g.total()))
                                    .toList());
                }
                live.put(v.quest().toString(), row);
            }
        }
        return service.storedQuests(id)
                .thenApplyAsync(
                        saved -> {
                            if (p != null && !p.isOnline()) live.clear();
                            for (var r : saved) {
                                String q = r.quest().toString();
                                if (!visible(q) || live.containsKey(q) || !r.state().stored())
                                    continue;
                                var name = ContentNames.plain(r.quest().id());
                                if (name.equals("…")) continue;
                                live.put(
                                        q,
                                        Map.of(
                                                "source",
                                                "stored",
                                                "name",
                                                name,
                                                "state",
                                                r.state().key(),
                                                "updated_at",
                                                r.updatedAt().toString()));
                            }
                            var rows = new ArrayList<Map<String, Object>>();
                            live.forEach(
                                    (q, row) -> {
                                        String k = Links.digest(session + "/" + q).substring(0, 24);
                                        if (key.isEmpty() || key.equals(k)) {
                                            var out = new HashMap<>(row);
                                            out.put("quest_key", k);
                                            rows.add(out);
                                        }
                                    });
                            return Map.<String, Object>of("rows", rows);
                        },
                        main);
    }

    static boolean visible(String id) {
        return id.matches("harbor:quest/(main|region|daily|weekly|collect|job|event)/.+");
    }

    static Map<String, String> transaction(LedgerRecord r) {
        String label =
                switch (r.reason()) {
                    case "FORGE" -> "강화 비용";
                    case "FISH_SELL" -> "물고기 판매";
                    case "AUCTION_BUY" -> "경매장 구매";
                    case "AUCTION_SALE" -> "경매장 판매";
                    case "AUCTION_FEE" -> "경매장 수수료";
                    case "AUCTION_LIST_FEE" -> "경매장 등록비";
                    case "QUEST_REWARD" -> "퀘스트 보상";
                    case "ITEM_SELL" -> "아이템 판매";
                    case "SHOP_BUY" -> "상점 구매";
                    case "REPAIR" -> "수리";
                    case "MAIL_GOLD" -> "우편";
                    case "CRAFT_COST" -> "제작 비용";
                    case "DAILY_PLAY" -> "접속 보상";
                    case "LEVEL_UP" -> "레벨 상승";
                    default -> "기타 거래";
                };
        return Map.of(
                "at",
                r.createdAt().toString(),
                "delta",
                r.exactDelta().toPlainString(),
                "balance_after",
                Gold.decimal(r.balanceAfter(), r.balanceCents()).toPlainString(),
                "label",
                label);
    }
}
