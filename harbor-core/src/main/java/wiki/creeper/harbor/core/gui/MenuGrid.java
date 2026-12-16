package wiki.creeper.harbor.core.gui;

/** Centers a partially filled catalogue without changing the page size or entry order. */
public final class MenuGrid {
    private MenuGrid() {}

    public static int slot(int index, int available, int firstRow, int rows, int columns) {
        int count = Math.min(available, rows * columns);
        if (index < 0
                || index >= count
                || columns < 1
                || columns > 9
                || rows < 1
                || firstRow < 0
                || firstRow + rows > 6) {
            throw new IllegalArgumentException("Invalid catalogue slot");
        }
        int used = (count + columns - 1) / columns;
        int row = index / columns;
        int width = Math.min(columns, count - row * columns);
        int column = index % columns;
        // Leave the middle clear for even counts; space small sets in alternate slots.
        int x =
                width <= 4
                        ? 4 - (width - 1) + column * 2
                        : 4 - width / 2 + column + (width % 2 == 0 && column >= width / 2 ? 1 : 0);
        return 9 * (firstRow + (rows - used) / 2 + row) + x;
    }
}
