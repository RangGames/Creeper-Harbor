package wiki.creeper.harbor.quest.service;

/** Put the visible speaker before any location or instructions that may be clipped. */
final class TalkLabel {
    private TalkLabel() {}

    static String format(String name, String text, String quest) {
        if (name.isBlank() || name.startsWith("npc/")) return text;
        char last = name.charAt(name.length() - 1);
        boolean consonant = last >= '가' && last <= '힣' && (last - '가') % 28 != 0;
        String heading = name + (consonant ? "과 대화" : "와 대화");
        String detail = text.strip();
        if (detail.endsWith(" · " + quest)) {
            detail = detail.substring(0, detail.length() - quest.length() - 3);
        }
        if (detail.startsWith("NPC " + name)) detail = detail.substring(4);
        for (String particle : new String[] {"에게 ", "와 ", "과 ", "을 ", "를 "}) {
            String speaker = name + particle;
            int at = detail.indexOf(speaker);
            if (at < 0 || (at > 0 && detail.charAt(at - 1) != ' ')) continue;
            String action = detail.substring(at + speaker.length());
            if (action.equals("대화") || action.equals("대화하기") || action.equals("대화하세요.")) {
                action = "";
            } else if (action.startsWith("대화해 ")) {
                action = action.substring(4);
            }
            String prefix = detail.substring(0, at).strip();
            prefix =
                    switch (prefix) {
                        case "항구의", "항구", "항구장" -> "항구 ·";
                        case "어부 길드의" -> "어부 길드 ·";
                        case "수족관 관장" -> "수족관 ·";
                        case "조선공", "선박 수리공" -> "";
                        case "조선소" -> "조선소 ·";
                        case "어시장", "산호 식당" -> prefix + " ·";
                        case "낚시용품상" -> "낚시용품점 ·";
                        case "항구로 돌아와 족장" -> "항구로 돌아와";
                        case "등대지기" -> "";
                        default -> prefix;
                    };
            detail = (prefix + " " + action).strip().replaceFirst(" ·$", "");
            break;
        }
        if (detail.isEmpty() || detail.equals(name + "와(과) 대화")) return heading;
        return heading + " · " + detail;
    }
}
