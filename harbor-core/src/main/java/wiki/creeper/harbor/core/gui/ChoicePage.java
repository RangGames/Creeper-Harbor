package wiki.creeper.harbor.core.gui;

/** Six-row illustrated sheets. Row one holds the crest and row five the navigation. */
record ChoicePage(int size, int page) {
    static final int CAPACITY = 12;

    int start() {
        return page * CAPACITY;
    }

    int count() {
        return Math.min(CAPACITY, size - start());
    }

    int rows() {
        return 6;
    }

    int slot(int i, String theme) {
        int n = count();
        if (i < 0 || i >= n) throw new IllegalArgumentException("Choice outside page");
        if (theme.equals("SCORES") && n <= 10) {
            if (i < 3)
                return switch (i) {
                    case 0 -> 22;
                    case 1 -> 29;
                    default -> 33;
                };
            return MenuGrid.slot(i - 3, n - 3, 4, 1, 7);
        }
        if (theme.equals("MAHJONG") && n == 8) return new int[] {20, 22, 24, 29, 33, 38, 40, 42}[i];
        if (theme.equals("FRIEND") && size == 4) return new int[] {29, 31, 33, 49}[i];
        if (theme.equals("PRAISE") && n == 5) return new int[] {28, 21, 31, 23, 34}[i];
        if (theme.equals("HOUSE") && n == 3) return new int[] {28, 31, 34}[i];
        if (theme.equals("BOARD") && n == 2) return i == 0 ? 29 : 33;
        if (size <= CAPACITY
                && (theme.equals("ROD")
                        || theme.equals("DETAIL")
                        || theme.equals("AVAILABLE")
                        || theme.equals("COMPLETED"))) {
            if (start() + i == size - 1) return 49;
            if (start() + n == size) n--;
        }
        if (theme.equals("AIRSHIP") && n <= 5) {
            return switch (n) {
                case 5 -> new int[] {28, 39, 31, 23, 34}[i];
                case 4 -> new int[] {28, 39, 32, 25}[i];
                case 3 -> new int[] {29, 22, 33}[i];
                default -> n == 1 ? 31 : 29 + 4 * i;
            };
        }
        if (n <= 4) {
            if (n == 2) return 29 + 4 * i;
            if (n == 3 && (theme.equals("JOB") || theme.equals("PET")))
                return new int[] {29, 40, 33}[i];
            return MenuGrid.slot(i, n, 3, 1, 4);
        }
        if (n <= 8) {
            int top = (n + 1) / 2;
            return i < top
                    ? MenuGrid.slot(i, top, 2, 1, 4)
                    : MenuGrid.slot(i - top, n - top, 4, 1, 4);
        }
        return MenuGrid.slot(i, n, 2, 3, 4);
    }
}
