package app.tinydictate;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What happens to recognized text before it is typed. */
final class Text {
    private static final Pattern FILLER = Pattern.compile(
            "(?<![\\p{L}\\p{N}'’-])(?:u+m+|u+h+|u+hm+|e+rm+|hm+)(?![\\p{L}\\p{N}'’-])[,.…]*\\s*(\\p{L})?",
            Pattern.CASE_INSENSITIVE);

    /** Drops "um" / "uh" (keeping the sentence's capital) and the "..." of a sentence cut off by stopping. */
    static String clean(String s) {
        Matcher m = FILLER.matcher(s);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String next = m.group(1) == null ? "" : m.group(1);
            boolean capital = Character.isUpperCase(m.group().charAt(0));
            m.appendReplacement(out, Matcher.quoteReplacement(capital ? next.toUpperCase() : next));
        }
        boolean cut = out.length() > 0 && m.hitEnd();
        m.appendTail(out);
        String r = out.toString().replaceFirst("(\\.{3}|…)\\s*$", "").trim();
        return cut ? r.replaceFirst(",$", ".") : r;
    }

    /** The text with a space in front if it would stick to the character before the cursor (0: none). */
    static String spaced(String s, char before) {
        boolean glue = before == 0 || Character.isWhitespace(before) || "([{\"'“‘/@#".indexOf(before) >= 0;
        return glue ? s : " " + s;
    }

    static boolean isPassword(int inputType) {
        int cls = inputType & 0xf, var = inputType & 0xff0; // InputType.TYPE_MASK_CLASS, TYPE_MASK_VARIATION
        return cls == 1 && (var == 0x80 || var == 0x90 || var == 0xe0) || cls == 2 && var == 0x10;
    }

    private Text() {}
}
