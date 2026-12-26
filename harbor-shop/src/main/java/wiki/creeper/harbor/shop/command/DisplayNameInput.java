package wiki.creeper.harbor.shop.command;

/** Brigadier's word argument only accepts ASCII. Keep the whole input for validation. */
final class DisplayNameInput {
    private DisplayNameInput() {}

    static String parse(String input) {
        if (input.length() >= 2) {
            char quote = input.charAt(0);
            if ((quote == '"' || quote == '\'') && input.charAt(input.length() - 1) == quote) {
                return input.substring(1, input.length() - 1);
            }
        }
        return input;
    }
}
