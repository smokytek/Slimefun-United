package io.github.thebusybiscuit.slimefun4.implementation.wiki;

/** Converts visible text enclosed by MiniMessage-like {@code <sc>} tags to Unicode small caps. */
final class SmallCaps {

    private static final String LETTERS = "abcdefghijklmnopqrstuvwxyz";
    private static final String GLYPHS = "ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘꞯʀꜱᴛᴜᴠᴡxʏᴢ";

    private SmallCaps() {}

    static String apply(String input) {
        if (input == null || input.isEmpty()) return input == null ? "" : input;
        StringBuilder result = new StringBuilder(input.length());
        int depth = 0;
        boolean miniMessageTag = false;
        for (int index = 0; index < input.length();) {
            if (input.regionMatches(true, index, "<sc>", 0, 4)) {
                depth++;
                index += 4;
                continue;
            }
            if (input.regionMatches(true, index, "</sc>", 0, 5)) {
                if (depth > 0) depth--;
                index += 5;
                continue;
            }
            char current = input.charAt(index++);
            if (current == '<') miniMessageTag = true;
            if (depth > 0 && !miniMessageTag) current = glyph(current);
            result.append(current);
            if (current == '>') miniMessageTag = false;
        }
        return result.toString();
    }

    private static char glyph(char character) {
        int position = LETTERS.indexOf(Character.toLowerCase(character));
        return position < 0 ? character : GLYPHS.charAt(position);
    }
}
