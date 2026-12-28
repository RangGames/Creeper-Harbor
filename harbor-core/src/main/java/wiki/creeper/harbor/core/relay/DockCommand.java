package wiki.creeper.harbor.core.relay;

import java.util.Optional;
import java.util.Set;

/** Classify lobby entry points before the generic main-server relay can claim an alias. */
record DockCommand(String label, String args) {
    private static final Set<String> LABELS = Set.of("부두", "섬", "나의항구", "항구");
    private static final Set<String> SIMPLE =
            Set.of(
                    "메뉴", "성장", "통계", "정보", "경계", "확장", "방명록", "설정", "좋아요", "입구", "도구", "상점", "방문자",
                    "방문자 추가", "방문자 제거");

    static Optional<DockCommand> parse(String line) {
        String text = line.strip();
        if (text.startsWith("/")) text = text.substring(1);
        String[] parts = text.split(" +", 2);
        String label = parts[0];
        if (label.startsWith("harbor-world:")) label = label.substring("harbor-world:".length());
        String args = parts.length == 1 ? "" : parts[1];
        if (LABELS.contains(label)) return Optional.of(new DockCommand("부두", args));
        // Gallery publishing and withdrawal are not trips. Keep their existing confirmation flow.
        if (label.equals("어획전시") && (args.isEmpty() || args.equals("내기록")))
            return Optional.of(new DockCommand(label, args));
        return Optional.empty();
    }

    Optional<DockArrival> arrival() {
        if (label.equals("어획전시")) return DockArrival.gallery(args);
        if (args.isEmpty() || args.equals("이동")) return Optional.of(DockArrival.PERSONAL);
        String normalized = args.replaceAll(" +", " ");
        if (DockArrival.visitAction(normalized.split(" ", 2)[0]))
            return DockArrival.visit(normalized);
        return DockArrival.action(args);
    }

    // Validate again when consuming a ticket. The destination dispatches as the player.
    static boolean validAction(String args) {
        if (args.isBlank() || args.length() > 256 || args.chars().anyMatch(Character::isISOControl))
            return false;
        return SIMPLE.contains(args)
                || args.matches("(?:시간) +(?:새벽|낮|노을|밤|기본)")
                || args.matches("날씨 +(?:맑음|비|기본)")
                || args.matches("(?:추방|차단|차단해제|방문자 +(?:추가|제거)) +[A-Za-z0-9_]{1,16}")
                || args.matches("(?:이름|인사말|방명록 +쓰기) +\\S.*");
    }
}
