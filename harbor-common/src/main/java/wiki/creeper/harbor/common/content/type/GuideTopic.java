package wiki.creeper.harbor.common.content.type;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Stable IDs used in player flags, first-use links and guides.yml. Keep existing IDs across
 * renames. Only fixed, non-transactional entry points can appear on a guide's open button.
 */
public enum GuideTopic {
    FISHING("낚시 설정"),
    BAIT("미끼"),
    ROD("낚싯대"),
    TRAPS("통발"),
    GATHERING("채집"),
    SCHOOLS("어장"),
    SEA("해상"),
    COLLECTION("도감"),
    RECORDS("기록"),
    AQUARIUM("수족관"),
    USES("사용처"),
    EXHIBIT("어획전시"),
    ACHIEVEMENTS("업적"),
    CHRONICLE("연대기"),
    CHART("해도"),
    SHIPS("조선소"),
    TRADE("항해 무역"),
    AIRSHIP(),
    DUNGEON("던전"),
    BOSS("보스"),
    FIELD_NOTES("보스수첩"),
    SELL("판매"),
    MARKET("시세"),
    AUCTION("경매"),
    KITCHEN("요리"),
    CRAFTING("제작"),
    FORGE("제련"),
    MAIL("우편함"),
    TODAY("오늘"),
    JOURNEY("여정"),
    QUESTS("퀘스트"),
    REQUESTS("의뢰"),
    JOBS("직업"),
    SKILLS("스킬"),
    RESIDENTS("호감도"),
    PARTY("파티"),
    CREW("동행"),
    FLEET("선단"),
    FRIENDS("친구"),
    TALK("소라톡"),
    PROFILE("정보"),
    LETTERS("병편지"),
    DOCK("부두"),
    VISITS("부두 둘러보기"),
    BUILDING("부두 도구"),
    SHOWCASE(),
    SEASON("시즌"),
    RANKINGS("랭킹"),
    CALENDAR("달력"),
    TITLES("칭호"),
    SHOP("상점"),
    WARDROBE("보관함"),
    PASS("패스"),
    GAMES("미니게임"),
    FORTUNE("운세"),
    TUTORIAL("튜토리얼"),
    CONTEST(),
    SETTINGS("설정"),
    CAPSTONE(),
    GOLD("골드 순위"),
    NAUTILUS(),
    TREASURE("보물함"),
    FESTIVAL("축제"),
    GIFT("선물"),
    NICKNAME("닉네임"),
    PEARLS("진주"),
    MAHJONG("마작"),
    TIDE(),
    RHYTHM(),
    BOUTIQUE(),
    OX();

    private static final Map<String, GuideTopic> INDEX =
            Stream.of(values())
                    .collect(Collectors.toUnmodifiableMap(GuideTopic::id, Function.identity()));

    private final String command;

    GuideTopic() {
        this("");
    }

    GuideTopic(String command) {
        this.command = command;
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static Optional<GuideTopic> find(String id) {
        return Optional.ofNullable(INDEX.get(id));
    }

    public Optional<String> command() {
        return command.isEmpty() ? Optional.empty() : Optional.of(command);
    }
}
