package wiki.creeper.harbor.jobs.ui;

import java.math.BigDecimal;
import wiki.creeper.harbor.core.api.Modifier;
import wiki.creeper.harbor.jobs.content.SkillNode;

/** Display units are independent of the modifier values used in gameplay. */
record SkillEffectText(String label, String value) {
    static SkillEffectText of(SkillNode.Effect effect, String fallback) {
        String key = effect.stat().key();
        String label =
                switch (key) {
                    case "anchor_tension_limit" -> "앵커 장력 한도";
                    case "auction_fee" -> "경매 판매 수수료";
                    case "auction_list_fee" -> "경매 등록 수수료";
                    case "auction_slots" -> "경매 등록 칸";
                    case "bait_craft_bonus" -> "미끼 제작 수량";
                    case "bait_save_chance" -> "미끼 절약 확률";
                    case "bite_wait" -> "입질 대기 시간";
                    case "boat_damage" -> "선체 피해";
                    case "boat_speed" -> "항해 속도";
                    case "bulk_sell_slip" -> "대량 판매 가격 하락폭";
                    case "cast_distance" -> "캐스팅 거리";
                    case "chart_reward_gold" -> "해도 보상 골드";
                    case "craft_material_save" -> "제작 재료 절약";
                    case "debuff_duration" -> "환경 약화 지속 시간";
                    case "epic_weight" -> "영웅 어종 출현 가중치";
                    case "trap_count" -> "통발 설치 수";
                    case "debuff_damage" -> "환경 피해";
                    case "event_forewarn_s" -> "이벤트 사전 알림 시간";
                    case "event_spawn_bonus" -> "이벤트 해역 희귀 이상 출현";
                    case "feast_share" -> "연회 효과 공유";
                    case "feature_condition_hint" -> "출현 조건 힌트";
                    case "feature_deep_trap" -> "심해 통발";
                    case "feature_hidden_spot" -> "숨은 낚시터 감지";
                    case "feature_legend_bait_recipe" -> "전설 미끼 제작법";
                    case "feature_market_forecast" -> "시세 예측";
                    case "feature_school_radar" -> "물고기 떼 감지";
                    case "feature_shadow_grade" -> "그림자 등급 감별";
                    case "feature_storm_sailing" -> "폭풍 항해";
                    case "first_catch_exp_bonus" -> "첫 어획 경험치 배율";
                    case "food_buff_duration" -> "음식 효과 지속 시간";
                    case "legend_chance" -> "전설 출현 확률";
                    case "legend_pity_start" -> "전설 확률 보정 시작";
                    case "market_info" -> "시세 정보";
                    case "mythic_chance" -> "신화 출현 확률";
                    case "pattern_warn" -> "패턴 예고 시간";
                    case "rare_weight" -> "희귀 어종 출현 가중치";
                    case "reel_speed" -> "릴 감기 속도";
                    case "repair_cost" -> "수리 비용";
                    case "reputation_gain" -> "평판 획득량";
                    case "sell_price" -> "판매 가격";
                    case "shop_buy_price" -> "상점 구매 가격";
                    case "size_luck" -> "대어 운";
                    case "tension_safe_zone" -> "장력 안전 구간";
                    case "tension_safe_zone_long_cast" -> "원거리 장력 안전 구간";
                    case "trap_cycle_hours" -> "통발 수확 주기";
                    case "trap_extra_chance" -> "통발 추가 어획 확률";
                    case "trap_slots" -> "통발당 수확 칸";
                    case "treasure_map_chance" -> "보물지도 획득 확률";
                    case "uncaught_weight" -> "미획득 어종 출현 가중치";
                    case "waypoint_range" -> "탐지 거리";
                    default -> fallback;
                };
        BigDecimal amount = BigDecimal.valueOf(effect.valuePerRank()).stripTrailingZeros();
        if (effect.op() == Modifier.Op.MULTIPLY) {
            return new SkillEffectText(label, "×" + amount.toPlainString());
        }
        if (key.equals("feature_condition_hint") || key.equals("feature_storm_sailing")) {
            return new SkillEffectText(label, "+" + amount.toPlainString() + "단계");
        }
        if (key.startsWith("feature_")) {
            return new SkillEffectText(label, "해금");
        }
        String unit =
                switch (key) {
                    case "pattern_warn", "event_forewarn_s" -> "초";
                    case "trap_cycle_hours" -> "시간";
                    case "auction_slots" -> "칸";
                    case "trap_slots" -> "칸";
                    case "trap_count", "bait_craft_bonus" -> "개";
                    case "legend_pity_start" -> "회";
                    case "market_info", "feast_share" -> "단계";
                    case "first_catch_exp_bonus" -> "배";
                    default -> "%";
                };
        if (unit.equals("%")) {
            amount = amount.movePointRight(2);
        }
        return new SkillEffectText(
                label, (amount.signum() >= 0 ? "+" : "") + amount.toPlainString() + unit);
    }
}
