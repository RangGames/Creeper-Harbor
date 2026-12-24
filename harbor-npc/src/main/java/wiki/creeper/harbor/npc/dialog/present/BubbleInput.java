package wiki.creeper.harbor.npc.dialog.present;

/** One right click on a visible bubble. Revealing a line can never also choose a reply. */
record BubbleInput(int index, boolean confirm) {
    static BubbleInput press(int selected, int count, boolean typing, boolean sneaking) {
        java.util.Objects.checkIndex(selected, count);
        if (typing) return new BubbleInput(selected, false);
        if (count == 1 || sneaking) return new BubbleInput(selected, true);
        return new BubbleInput((selected + 1) % count, false);
    }
}
