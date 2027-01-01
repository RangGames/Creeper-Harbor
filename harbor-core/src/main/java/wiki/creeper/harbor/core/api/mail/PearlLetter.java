package wiki.creeper.harbor.core.api.mail;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;

final class PearlLetter {
    private PearlLetter() {}

    private static final Pattern DETAILS =
            Pattern.compile("(?m)^(?:결제|환불) 금액 ([0-9,]+원)\\n[^\\n]*?진주 ([0-9,]+개)");
    private static final Pattern ORDER = Pattern.compile("\\n주문 번호 (od_[A-Za-z0-9_-]{8})$");
    private static final Pattern REASON = Pattern.compile("(?m)^거절 사유: (.+)$");

    private record Style(String label, String note, NamedTextColor color) {}

    static List<Component> render(String source, String sender, String body, String date) {
        List<Component> pages = new ArrayList<>();
        Style style =
                switch (source) {
                    case "pearl_receipt" -> new Style("지급", "후원 감사합니다!", NamedTextColor.DARK_GREEN);
                    case "pearl_hold" -> new Style("잠금", "처리 중 사용 불가", NamedTextColor.DARK_PURPLE);
                    case "pearl_refund" -> new Style("회수", "환불이 완료됐어요.", NamedTextColor.DARK_RED);
                    case "pearl_release" ->
                            new Style(
                                    "잠금 해제",
                                    "다시 사용 가능",
                                    sender.endsWith("거절")
                                            ? NamedTextColor.DARK_RED
                                            : NamedTextColor.DARK_AQUA);
                    default -> null;
                };
        if (style == null || !sender.startsWith("크리퍼 랜드 · ")) return pages;
        String text = LetterText.normalize(body);
        var details = DETAILS.matcher(text);
        var order = ORDER.matcher(text);
        var reason = REASON.matcher(text);
        boolean rejected = sender.endsWith("거절");
        if (!details.find() || !order.find() || (rejected && !reason.find())) return pages;
        var title =
                Component.text(
                                sender.substring(sender.indexOf('·') + 1).strip(),
                                style.color(),
                                TextDecoration.BOLD)
                        .append(Component.newline());
        var header =
                Component.empty()
                        .append(title)
                        .append(Component.text(date + "\n\n", NamedTextColor.DARK_GRAY));
        String amount = source.equals("pearl_refund") ? "환불" : "결제";
        pages.add(
                header.append(Component.text(amount + "  ", NamedTextColor.DARK_GRAY))
                        .append(Component.text(details.group(1) + "\n", NamedTextColor.BLACK))
                        .append(Component.text(style.label() + "  ", NamedTextColor.DARK_GRAY))
                        .append(Component.text(details.group(2) + "\n", style.color()))
                        .append(Component.text(style.note() + "\n\n", NamedTextColor.BLACK))
                        .append(Component.text("주문 번호\n", NamedTextColor.DARK_GRAY))
                        .append(Component.text(order.group(1), NamedTextColor.DARK_BLUE))
                        .append(
                                rejected
                                        ? Component.text("\n다음 쪽 · 거절 사유", NamedTextColor.DARK_RED)
                                        : Component.empty()));
        if (rejected)
            for (String part : LetterText.pages(reason.group(1))) {
                pages.add(
                        header.append(Component.text("거절 사유\n", NamedTextColor.DARK_RED))
                                .append(Component.text(part, NamedTextColor.BLACK)));
            }
        return pages;
    }
}
