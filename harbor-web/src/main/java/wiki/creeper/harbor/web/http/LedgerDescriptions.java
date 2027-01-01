package wiki.creeper.harbor.web.http;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.content.type.RegionDef;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.ledger.LedgerReason;

/** Read-only display fields. Never echo arbitrary references into player-facing text. */
final class LedgerDescriptions {
    private LedgerDescriptions() {}

    static String label(String key) {
        LedgerReason reason;
        try {
            reason = LedgerReason.valueOf(key.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return "기타 거래";
        }
        return switch (reason) {
            case ADMIN_GRANT -> "운영진 지급";
            case DAILY_PLAY -> "일일 접속 시간 보상";
            case ADMIN_TAKE -> "운영진 회수";
            case FLEET_FOUND -> "선단 창설 비용";
            case SEASON_RESET -> "시즌 전환 잔액 정산";
            case SCRIPT_GRANT -> "이벤트 지급";
            case SCRIPT_TAKE -> "이벤트 차감";
            case LEVEL_UP -> "레벨 달성 보상";
            case JOB_ADVANCE -> "전직 비용";
            case LINE_CHANGE -> "직업 계열 변경 비용";
            case SKILL_INVEST -> "스킬 등급 상승 비용";
            case SKILL_REFUND -> "스킬 투자금 환급";
            case SKILL_RESET -> "스킬 초기화 비용";
            case TIER_FIRST_QUALITY -> "첫 고품질 물고기 포획 보상";
            case CODEX_FIRST_CATCH -> "어종 도감 첫 등록 보상";
            case CODEX_REWARD -> "지역 어류 도감 완성 보상";
            case QUEST_REWARD -> "퀘스트 완료 보상";
            case FISH_SELL -> "물고기 판매 대금";
            case ITEM_SELL -> "아이템 판매 대금";
            case SHOP_BUY -> "상점 상품 구매";
            case CRAFT_COST -> "아이템 제작 비용";
            case REPAIR -> "수리 비용";
            case AUCTION_LIST_FEE -> "경매장 출품 등록비";
            case AUCTION_BUY -> "경매장 구매 대금";
            case AUCTION_SALE -> "경매장 판매 대금";
            case AUCTION_FEE -> "경매장 판매 수수료";
            case BIG_DEAL_SELL -> "큰손 거래 물고기 판매 대금";
            case MAIL_GOLD -> "우편 첨부 골드 수령";
            case TRAP_SLOT_EXPAND -> "통발 보관 칸 확장 비용";
            case ROD_ENCHANT -> "낚싯대 인챈트 비용";
            case FORGE -> "장비 제련 비용";
            case RPG_HUNT -> "몬스터 사냥 보상";
            case TREASURE -> "보물 발견 보상";
            case HOUSING_DECOR -> "하우징 장식 구매";
            case HOUSING_EXPAND -> "하우징 부지 확장 비용";
            case SHIP_PURCHASE -> "조선소 선박 구매";
            case SHIP_UPGRADE -> "선박 강화 비용";
            case CHART_REWARD -> "해도 탐사 단계 보상";
            case SEA_TRADE -> "해상 무역 정산";
            case TOURNAMENT_REWARD -> "낚시 대회 순위 보상";
            case FORTUNE -> "오늘의 행운 어종 포획 보상";
            case BOSS_REWARD -> "월드 보스 토벌 보상";
            case DUNGEON_REWARD -> "해저 유적 던전 보상";
            case TOPUP -> "진주 충전";
            case SUBSCRIPTION_MONTHLY -> "정기 후원 보상";
            case DONOR_MONTHLY -> "월간 후원 보상";
            case PASS_REWARD -> "항해 일지 단계 보상";
            case PASS_PREMIUM -> "항해 일지 프리미엄 구매";
            case PASS_LEVEL_BUY -> "항해 일지 단계 구매";
            case CHEST_OPEN -> "보물함 열기";
            case NAME_CHANGE -> "닉네임 변경";
            case GIFT -> "선물";
            case REFUND_REVERSAL -> "환불 회수";
            case CHARGEBACK_REVERSAL -> "지불 거절 회수";
            case CHARGEBACK_RESTORE -> "지불 거절 복구";
            case SHOP_RETURN -> "상품 청약철회 환급";
        };
    }

    static void add(
            Map<String, Object> row,
            ContentSnapshot snapshot,
            String currency,
            BigDecimal amount,
            String code,
            @Nullable String ref) {
        String key = code.toLowerCase(Locale.ROOT);
        String label = label(key);
        if (amount.signum() > 0 && (key.equals("repair") || key.equals("rod_enchant")))
            label = label.replace("비용", "비용 환급");
        String context = context(snapshot, key, ref == null ? "" : ref);
        String unit = currency.equalsIgnoreCase("gold") ? "골드" : "물비늘";
        String value =
                String.format(
                        Locale.KOREA,
                        "%,." + Math.max(0, amount.stripTrailingZeros().scale()) + "f",
                        amount.abs());
        String direction = amount.signum() > 0 ? "지급" : amount.signum() < 0 ? "차감" : "변동 없음";
        row.put("reason_label", label);
        row.put(
                "reason_detail",
                label
                        + (context.isEmpty() ? "" : " · " + context)
                        + " · "
                        + unit
                        + " "
                        + value
                        + " "
                        + direction);
    }

    private static String context(ContentSnapshot s, String key, String ref) {
        String[] p = ref.split(":", -1);
        String last = p[p.length - 1];
        boolean numeric = last.matches("[0-9]{1,18}");
        return switch (key) {
            case "level_up", "job_advance", "tier_first_quality" -> {
                String prefix =
                        switch (key) {
                            case "level_up" -> "lvl";
                            case "job_advance" -> "adv";
                            default -> "tfq";
                        };
                if (p.length != 4 || !p[0].equals(prefix) || !p[1].matches("[0-9]+") || !numeric)
                    yield "";
                yield "시즌 "
                        + p[1]
                        + " · "
                        + switch (key) {
                            case "level_up" -> "레벨 " + last;
                            case "job_advance" -> last + "차 전직";
                            default -> last + "성";
                        };
            }
            case "skill_refund" ->
                    switch (p[0]) {
                        case "rst" -> "스킬 초기화";
                        case "line" -> "직업 계열 변경";
                        case "removed" -> "삭제된 스킬";
                        case "adm" -> "운영진 초기화";
                        default -> "";
                    };
            case "daily_play" ->
                    p.length == 3
                                    && p[0].equals("daily")
                                    && p[1].matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")
                                    && last.matches("[0-9]{1,4}")
                            ? p[1] + " · " + (Integer.parseInt(last) + 1) + "단계"
                            : "";
            case "auction_buy", "auction_sale", "auction_fee" ->
                    p.length == 2 && p[0].equals("auction") && numeric ? "거래 #" + last : "";
            case "mail_gold" ->
                    p.length == 2 && p[0].equals("mail") && numeric ? "우편 #" + last : "";
            case "item_sell" -> p[0].equals("inn") ? "여관 주문 납품" : "";
            case "repair" -> p[0].equals("shiprepair") ? "선박" : "장비";
            case "trap_slot_expand" ->
                    p.length == 3 && p[0].equals("trapslot") && numeric ? "추가 " + last + "칸째" : "";
            case "ship_upgrade" -> {
                if (p.length != 4 || !p[0].equals("shipup") || !numeric) yield "";
                String path =
                        switch (p[2]) {
                            case "speed" -> "속도";
                            case "cargo" -> "적재량";
                            case "hull" -> "선체";
                            default -> "";
                        };
                yield path.isEmpty() ? "" : path + " " + last + "단계";
            }
            case "codex_first_catch" ->
                    p.length == 4 && p[0].equals("codex1")
                            ? HarborId.tryParse("fish/" + last)
                                    .flatMap(id -> s.get(FishDef.TYPE, id))
                                    .map(FishDef::name)
                                    .orElse("")
                            : "";
            case "codex_reward", "chart_reward" -> {
                if (p.length != 4 || !p[0].equals(key.equals("chart_reward") ? "chart" : "codexr"))
                    yield "";
                String region =
                        HarborId.tryParse("region/" + p[2])
                                .flatMap(id -> s.get(RegionDef.TYPE, id))
                                .map(RegionDef::name)
                                .orElse("");
                yield p[0].equals("chart") && numeric
                        ? (region.isEmpty() ? "" : region + " · ") + last + "단계"
                        : region;
            }
            case "quest_reward" -> {
                if (p[0].equals("recap") && p.length == 4 && numeric)
                    yield "연대기 " + last + "장 다시보기";
                if (!p[0].equals("q") || p.length < 4) yield "";
                var id = HarborId.tryParse("quest/" + p[1]);
                if (id.isEmpty() || !s.has("quest", id.get())) yield "";
                yield s.get(wiki.creeper.harbor.quest.content.QuestDef.TYPE, id.get())
                        .map(q -> q.name())
                        .orElse("");
            }
            default -> "";
        };
    }
}
