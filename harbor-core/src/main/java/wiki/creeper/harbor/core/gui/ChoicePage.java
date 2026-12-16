package wiki.creeper.harbor.core.gui;

/** Reserve one header and one control row, even on the last page. */
record ChoicePage(int size, int page) {
    static final int CAPACITY = 21;

    int start() {
        return page * CAPACITY;
    }

    int count() {
        return Math.min(CAPACITY, size - start());
    }

    int rows() {
        return 2 + Math.max(1, Math.ceilDiv(count(), 7));
    }

    int slot(int index) {
        return MenuGrid.slot(index, count(), 1, rows() - 2, 7);
    }
}
