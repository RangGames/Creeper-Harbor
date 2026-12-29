package wiki.creeper.harbor.core.fleet;

import java.util.List;
import java.util.Set;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.core.api.Harbor;

final class FleetText {
    private FleetText() {}

    static String empty(String cmd) {
        return switch (cmd) {
            case "목록" -> "empty_0";
            case "순위" -> "empty_1";
            case "명단" -> "empty_2";
            case "초대장" -> "empty_3";
            case "신청" -> "empty_4";
            case "내신청" -> "empty_my";
            case "보낸초대" -> "empty_sent";
            case "대화" -> "empty_5";
            case "기록" -> "empty_6";
            case "원정대" -> "empty_7";
            case "수족관" -> "empty_8";
            default -> "empty";
        };
    }

    record Entry(String syntax, String key) {}

    record Topic(String name, List<Entry> entries) {}

    static final List<Topic> TOPICS =
            List.of(
                    new Topic(
                            "시작",
                            List.of(
                                    new Entry("목록", "help_0_0"),
                                    new Entry("초대장", "help_0_1"),
                                    new Entry("수락 선단명", "help_accept"),
                                    new Entry("초대거절 선단명", "help_reject"),
                                    new Entry("내신청", "help_my"),
                                    new Entry("신청취소 선단명", "help_withdraw"),
                                    new Entry("가입 선단명", "help_0_2"),
                                    new Entry("생성 선단명", "help_0_3"),
                                    new Entry("조회 닉네임", "help_0_4"),
                                    new Entry("방문 선단명", "help_0_5"),
                                    new Entry("응원 선단명", "help_0_6"),
                                    new Entry("순위", "help_0_7"))),
                    new Topic(
                            "활동",
                            List.of(
                                    new Entry("부두", "help_1_0"),
                                    new Entry("명단", "help_1_1"),
                                    new Entry("채널 켜기", "channel_help"),
                                    new Entry("채팅 내용", "help_1_2"),
                                    new Entry("대화", "help_1_3"),
                                    new Entry("의뢰", "help_1_4"),
                                    new Entry("수족관", "help_1_5"),
                                    new Entry("기록", "help_1_6"),
                                    new Entry("탈퇴", "help_1_7"))),
                    new Topic(
                            "보급",
                            List.of(
                                    new Entry("보급고", "help_2_0"),
                                    new Entry("창고 입고 수량", "help_2_1"),
                                    new Entry("창고 출고 수량", "help_2_2"),
                                    new Entry("상점", "help_2_3"),
                                    new Entry("버프", "help_2_4"),
                                    new Entry("축제", "help_2_5"))),
                    new Topic(
                            "원정",
                            List.of(
                                    new Entry("원정대", "help_3_0"),
                                    new Entry("원정 참가", "help_3_1"),
                                    new Entry("원정 모집 목적지", "help_3_2"),
                                    new Entry("원정 종료", "help_3_3"))),
                    new Topic(
                            "운영",
                            List.of(
                                    new Entry("초대 닉네임", "help_4_0"),
                                    new Entry("보낸초대", "help_sent"),
                                    new Entry("초대취소 닉네임", "help_cancel"),
                                    new Entry("신청", "help_4_1"),
                                    new Entry("승인 닉네임", "help_4_2"),
                                    new Entry("거절 닉네임", "help_4_3"),
                                    new Entry("모집 방식", "help_4_4"),
                                    new Entry("공개 설정", "help_4_5"),
                                    new Entry("소개 내용", "help_4_6"),
                                    new Entry("공지 내용", "help_4_7"))),
                    new Topic(
                            "직책",
                            List.of(
                                    new Entry("직책 닉네임 직책", "help_5_0"),
                                    new Entry("추방 닉네임 사유", "help_5_1"),
                                    new Entry("위임 닉네임", "help_5_2"),
                                    new Entry("승계", "help_5_3"),
                                    new Entry("해산", "help_5_4"))),
                    new Topic(
                            "문양",
                            List.of(
                                    new Entry("깃발", "help_6_0"),
                                    new Entry("문양", "help_6_1"),
                                    new Entry("색 #39C5BB", "help_6_2"),
                                    new Entry("칸 번호", "help_6_3"),
                                    new Entry("추출", "help_6_4"),
                                    new Entry("지우개", "help_6_5"),
                                    new Entry("되돌리기", "help_6_6"),
                                    new Entry("초기화", "help_6_7"),
                                    new Entry("저장", "help_6_8"))));
    static final List<String> COMMANDS =
            java.util.stream.Stream.concat(
                            java.util.stream.Stream.of("도움말", "정보", "혜택", "기여도", "증표", "퀘스트"),
                            TOPICS.stream()
                                    .flatMap(t -> t.entries().stream())
                                    .map(e -> e.syntax().split(" ", 2)[0]))
                    .distinct()
                    .toList();
    static final Set<String> PAGES =
            Set.of("목록", "순위", "명단", "대화", "수족관", "기록", "신청", "초대장", "보낸초대", "내신청");

    static Component line(String key, Object... args) {
        TagResolver[] tags = new TagResolver[args.length];
        for (int i = 0; i < args.length; i++)
            tags[i] = Placeholder.unparsed("arg" + i, String.valueOf(args[i]));
        return Harbor.api()
                .messages()
                .get("fleet." + key, tags)
                .colorIfAbsent(TextColor.color(0xD3D3D3));
    }

    static Component plain(String text) {
        return Component.text(text, TextColor.color(0xD3D3D3));
    }

    static String text(String key, Object... args) {
        return PlainTextComponentSerializer.plainText().serialize(line(key, args));
    }

    static List<String> choices(String input) {
        String[] parts = input.split(" ", -1);
        if (parts.length == 1) return COMMANDS;
        if (parts.length == 3 && parts[0].equals("직책")) return FleetRules.RANKS.subList(0, 4);
        if (parts.length == 3 && List.of("생성", "위임").contains(parts[0])) return List.of("확인");
        if (parts.length != 2) return List.of();
        return switch (parts[0]) {
            case "채널", "채팅" -> FleetChannel.MODES;
            case "도움말" -> TOPICS.stream().map(Topic::name).toList();
            case "모집" -> List.of("자유", "승인", "초대");
            case "공개" -> List.of("켜기", "끄기");
            case "버프" -> FleetPlay.BUFFS;
            case "원정" -> List.of("참가", "모집", "종료");
            case "창고" -> List.of("입고", "출고");
            case "상점" -> FleetRewards.options();
            case "탈퇴", "승계" -> List.of("확인");
            case "해산" -> List.of("예약", "취소", "확정");
            default -> List.of();
        };
    }

    static List<String> suggestions(String input) {
        String last = input.substring(input.lastIndexOf(' ') + 1);
        return choices(input).stream().filter(v -> v.startsWith(last)).toList();
    }

    static void help(Player p, String key) {

        Component nav = Component.empty();
        for (Topic topic : TOPICS)
            nav =
                    nav.append(
                            FleetBadge.link(
                                    "[" + topic.name() + "] ", "도움말 " + topic.name(), false));

        Topic topic =
                TOPICS.stream()
                        .filter(t -> t.name().equals(key))
                        .findFirst()
                        .orElse(TOPICS.getFirst());
        p.sendMessage(line("help_title", topic.name()));
        p.sendMessage(nav);
        p.sendMessage(
                line(
                        topic.name().equals("운영") || topic.name().equals("직책")
                                ? "admin_tip"
                                : "help_tip"));
        for (Entry e : topic.entries()) {

            String cmd = suggestion(e.syntax());
            p.sendMessage(
                    FleetBadge.link(
                                    "/선단 " + e.syntax() + "  ",
                                    cmd,
                                    cmd.endsWith(" ") || !FleetViews.READ.contains(cmd))
                            .append(line(e.key())));
        }
    }

    static String suggestion(String syntax) {
        if (syntax.equals("원정 참가") || syntax.equals("원정 종료") || syntax.equals("채널 켜기"))
            return syntax;
        if (syntax.startsWith("원정 모집 ") || syntax.startsWith("창고 "))
            return syntax.substring(0, syntax.lastIndexOf(' ') + 1);
        int at = syntax.indexOf(' ');
        return at < 0 ? syntax : syntax.substring(0, at + 1);
    }

    static void usage(Player p, String command) {
        for (Topic topic : TOPICS)
            for (Entry e : topic.entries())
                if (e.syntax().split(" ", 2)[0].equals(command)) {
                    p.sendMessage(line("missing", e.syntax()));
                    p.sendMessage(FleetBadge.link("[" + text("insert") + "]", command + " ", true));
                    return;
                }
        p.sendMessage(line("unknown"));
    }
}
