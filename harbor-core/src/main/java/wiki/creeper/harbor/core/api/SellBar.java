package wiki.creeper.harbor.core.api;

import org.jspecify.annotations.Nullable;

/** Shared bounds of the painted controls and the sell chest's physical slots. */
public enum SellBar {
    FILL(45, 45, "deposit", "b"),
    INFO(46, 46, "guide", "b"),
    KEEP(47, 48, "sell_keep", "d"),
    SELL(49, 50, "sell", "a"),
    RETURN_PROTECTED(51, 52, "sell_protected", "b"),
    CLOSE(53, 53, "close", "b");

    private final int first;
    private final int last;
    private final String label;
    private final String style;

    SellBar(int first, int last, String label, String style) {
        this.first = first;
        this.last = last;
        this.label = label;
        this.style = style;
    }

    public int first() {
        return first;
    }

    public int last() {
        return last;
    }

    public String label() {
        return label;
    }

    public String style() {
        return style;
    }

    public static @Nullable SellBar at(int raw) {
        for (var control : values()) {
            if (raw >= control.first && raw <= control.last) return control;
        }
        return null;
    }
}
