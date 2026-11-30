package wiki.creeper.harbor.common.pack;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/**
 * Shader source minifier for the client pack (.fsh, .vsh, .glsl, proposed): comments, indentation,
 * blank lines and the spaces the GLSL tokenizer does not need are removed; the tokens stay the
 * same.
 *
 * <ul>
 *   <li>Line breaks between lines of code are kept, so preprocessor directives stay on their own
 *       lines and compile errors still point near the right code
 *   <li>Directive lines (and their backslash continuations) only lose comments and repeated spaces:
 *       {@code #define F (x)} and {@code #define F(x)} mean different things
 *   <li>A space is dropped only where it cannot merge two tokens into one: between two word
 *       characters (letters, digits, {@code _}, {@code .}) or two operator characters it stays
 *   <li>A block comment becomes one space (as the C preprocessor does), so a comment that spans
 *       lines joins them
 * </ul>
 */
final class ShaderMinifier {

    private static final String OPERATORS = "+-*/%<>=!&|^~";

    private ShaderMinifier() {}

    /** Minified bytes (the input when it is not valid UTF-8 or nothing shrinks). */
    static byte[] minify(byte[] data) {
        String src;
        try {
            src =
                    StandardCharsets.UTF_8
                            .newDecoder()
                            .onMalformedInput(CodingErrorAction.REPORT)
                            .onUnmappableCharacter(CodingErrorAction.REPORT)
                            .decode(ByteBuffer.wrap(data))
                            .toString();
        } catch (CharacterCodingException e) {
            return data;
        }
        byte[] out = minify(src).getBytes(StandardCharsets.UTF_8);
        return out.length < data.length ? out : data;
    }

    static String minify(String src) {
        if (src.startsWith("﻿")) {
            src = src.substring(1);
        }
        String code = stripComments(src.replace("\r\n", "\n").replace('\r', '\n'));
        StringBuilder out = new StringBuilder(code.length());
        boolean continued = false;
        for (String line : code.split("\n", -1)) {
            String t = collapse(line);
            if (t.isEmpty() && !continued) {
                continue;
            }
            boolean directive = continued || t.startsWith("#");
            out.append(directive ? t : tighten(t)).append('\n');
            continued = t.endsWith("\\");
        }
        return out.toString();
    }

    /** Removes comments; a block comment becomes one space. Quoted text is copied as is. */
    static String stripComments(String s) {
        StringBuilder b = new StringBuilder(s.length());
        int n = s.length();
        int i = 0;
        while (i < n) {
            char c = s.charAt(i);
            char next = i + 1 < n ? s.charAt(i + 1) : '\0';
            if (c == '/' && next == '/') {
                // Runs to the end of the line; a backslash before the line break continues it
                i += 2;
                while (i < n && s.charAt(i) != '\n') {
                    if (s.charAt(i) == '\\' && i + 1 < n && s.charAt(i + 1) == '\n') {
                        i++;
                    }
                    i++;
                }
            } else if (c == '/' && next == '*') {
                int end = s.indexOf("*/", i + 2);
                i = end < 0 ? n : end + 2;
                b.append(' ');
            } else if (c == '"') {
                int end = i + 1;
                while (end < n && s.charAt(end) != '"' && s.charAt(end) != '\n') {
                    end++;
                }
                int stop = end < n && s.charAt(end) == '"' ? end + 1 : end;
                b.append(s, i, stop);
                i = stop;
            } else {
                b.append(c);
                i++;
            }
        }
        return b.toString();
    }

    /** Trims the line and turns every run of spaces and tabs into one space. */
    private static String collapse(String line) {
        StringBuilder b = new StringBuilder(line.length());
        boolean space = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == ' ' || c == '\t' || c == '\f' || c == '\u000B') {
                space = true;
                continue;
            }
            if (space && !b.isEmpty()) {
                b.append(' ');
            }
            space = false;
            b.append(c);
        }
        return b.toString();
    }

    /** Drops the single spaces of a collapsed code line that no token needs. */
    private static String tighten(String t) {
        StringBuilder b = new StringBuilder(t.length());
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c == ' ') {
                char l = b.charAt(b.length() - 1);
                char r = t.charAt(i + 1);
                if ((word(l) && word(r)) || (operator(l) && operator(r))) {
                    b.append(' ');
                }
                continue;
            }
            b.append(c);
        }
        return b.toString();
    }

    private static boolean word(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '.' || c > 127;
    }

    private static boolean operator(char c) {
        return OPERATORS.indexOf(c) >= 0;
    }
}
