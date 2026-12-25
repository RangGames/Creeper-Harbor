package wiki.creeper.harbor.social.hud;

import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.ActivityFeed.Entry;

// Only single-layer inventory sprites. Advance includes the bitmap font's trailing pixel.
record ActivityIcon(char glyph, int advance) {
    static @Nullable ActivityIcon forItem(Entry entry) {
        if (entry.count() <= 0) return null;
        return switch (entry.category()) {
            case "구매", "판매", "획득", "채집", "협동" ->
                    switch (entry.text()) {
                        case "보스 비늘" -> new ActivityIcon('\ue400', 11);
                        case "발광 먹물 주머니" -> new ActivityIcon('\ue401', 10);
                        case "산호 조각" -> new ActivityIcon('\ue402', 10);
                        case "심해 결정" -> new ActivityIcon('\ue403', 11);
                        case "생선구이" -> new ActivityIcon('\ue404', 11);
                        case "항구식 매운탕" -> new ActivityIcon('\ue405', 10);
                        case "모둠회 한 접시" -> new ActivityIcon('\ue406', 11);
                        case "협만 생선 수프" -> new ActivityIcon('\ue407', 11);
                        case "행운의 차" -> new ActivityIcon('\ue408', 9);
                        case "고등어 소금구이" -> new ActivityIcon('\ue409', 11);
                        case "잔잔만 전어회" -> new ActivityIcon('\ue40a', 10);
                        case "가자미 감자튀김" -> new ActivityIcon('\ue40b', 10);
                        case "멸치 맑은장국" -> new ActivityIcon('\ue40c', 10);
                        case "꼬마오징어 꼬치" -> new ActivityIcon('\ue40d', 10);
                        case "항구 우럭찜" -> new ActivityIcon('\ue40e', 10);
                        case "바삭한 빙어튀김" -> new ActivityIcon('\ue40f', 10);
                        case "늪마을 어죽" -> new ActivityIcon('\ue410', 10);
                        case "버섯 송어구이" -> new ActivityIcon('\ue411', 10);
                        case "축하연 도미회" -> new ActivityIcon('\ue412', 10);
                        case "여울 강정" -> new ActivityIcon('\ue413', 10);
                        case "군도식 전갱이회" -> new ActivityIcon('\ue414', 10);
                        case "문어 다리구이" -> new ActivityIcon('\ue415', 11);
                        case "장어 진국" -> new ActivityIcon('\ue416', 11);
                        case "연어 감자수프" -> new ActivityIcon('\ue417', 10);
                        case "먹물 한입튀김" -> new ActivityIcon('\ue418', 10);
                        case "협만 대구포" -> new ActivityIcon('\ue419', 10);
                        case "자작나무 훈제청어" -> new ActivityIcon('\ue41a', 11);
                        case "협만 훈제연어" -> new ActivityIcon('\ue41b', 10);
                        case "은대구 구이" -> new ActivityIcon('\ue41c', 10);
                        case "해구 꼼칫국" -> new ActivityIcon('\ue41d', 10);
                        case "잿불 피라미튀김" -> new ActivityIcon('\ue41e', 11);
                        case "현무암 잉어 스테이크" -> new ActivityIcon('\ue41f', 10);
                        case "별가루 멸치회" -> new ActivityIcon('\ue420', 10);
                        case "엔드 맑은차" -> new ActivityIcon('\ue421', 9);
                        case "항구 훈제포" -> new ActivityIcon('\ue422', 10);
                        case "어부의 통감자" -> new ActivityIcon('\ue423', 10);
                        case "잔잔만 해초말이" -> new ActivityIcon('\ue424', 9);
                        case "숲열매 냉차" -> new ActivityIcon('\ue425', 9);
                        case "강마을 버섯탕" -> new ActivityIcon('\ue426', 10);
                        case "갯벌 해초무침" -> new ActivityIcon('\ue427', 10);
                        case "산호 군도 꼬치" -> new ActivityIcon('\ue428', 10);
                        case "협만 흰살찜" -> new ActivityIcon('\ue429', 11);
                        case "새벽 연어구이" -> new ActivityIcon('\ue42a', 10);
                        case "해구 낙지전골" -> new ActivityIcon('\ue42b', 10);
                        case "보리의 바다 한 상" -> new ActivityIcon('\ue42c', 11);
                        case "허브" -> new ActivityIcon('\ue42d', 10);
                        case "열매" -> new ActivityIcon('\ue42e', 11);
                        case "조개" -> new ActivityIcon('\ue42f', 11);
                        case "낙지" -> new ActivityIcon('\ue430', 11);
                        case "해초" -> new ActivityIcon('\ue431', 10);
                        case "전복" -> new ActivityIcon('\ue432', 10);
                        case "성게" -> new ActivityIcon('\ue433', 11);
                        case "조개탕" -> new ActivityIcon('\ue434', 10);
                        case "허브 낙지볶음" -> new ActivityIcon('\ue435', 10);
                        case "전복 해초국" -> new ActivityIcon('\ue436', 10);
                        case "성게 해초무침" -> new ActivityIcon('\ue437', 10);
                        case "양파" -> new ActivityIcon('\ue438', 10);
                        case "양배추" -> new ActivityIcon('\ue439', 10);
                        case "토마토" -> new ActivityIcon('\ue43a', 9);
                        case "무지갯빛 산호" -> new ActivityIcon('\ue43b', 10);
                        case "유리조개" -> new ActivityIcon('\ue43c', 11);
                        case "녹슨 열쇠" -> new ActivityIcon('\ue43d', 9);
                        case "가라앉은 보물상자" -> new ActivityIcon('\ue43e', 10);
                        case "고대 석판" -> new ActivityIcon('\ue43f', 10);
                        case "유물 파편" -> new ActivityIcon('\ue440', 11);
                        case "빨간 꽃게" -> new ActivityIcon('\ue441', 11);
                        case "보물 지도" -> new ActivityIcon('\ue442', 10);
                        case "해도" -> new ActivityIcon('\ue443', 10);
                        case "감자" -> new ActivityIcon('\ue444', 10);
                        case "철 주괴" -> new ActivityIcon('\ue445', 10);
                        case "금 주괴" -> new ActivityIcon('\ue446', 10);
                        case "화약" -> new ActivityIcon('\ue447', 10);
                        case "레드스톤 가루" -> new ActivityIcon('\ue448', 10);
                        case "실" -> new ActivityIcon('\ue449', 10);
                        case "슬라임볼" -> new ActivityIcon('\ue44a', 10);
                        case "설탕" -> new ActivityIcon('\ue44b', 10);
                        case "갈색 버섯" -> new ActivityIcon('\ue44c', 10);
                        case "유리병" -> new ActivityIcon('\ue44d', 9);
                        case "마그마 크림" -> new ActivityIcon('\ue44e', 10);
                        case "후렴과" -> new ActivityIcon('\ue44f', 10);
                        default -> null;
                    };
            default -> null;
        };
    }
}
