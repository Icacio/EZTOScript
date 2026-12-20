package EZTOScript;
import java.util.*;
import java.util.regex.*;

/**
 * Parses the output of the ReadBuffer(Ascii) scripting action from the
 * x3270 family (x3270 / c3270 / s3270 / wc3270). This gives you, per
 * screen position, whether it's part of a protected or unprotected
 * field, its foreground color, and other 3270 field attributes -
 * information that plain Ascii() does not expose.
 *
 * USAGE:
 *   1. Send "ReadBuffer(Ascii)" over your socket, same way you send Ascii().
 *   2. Collect every "data: ..." line (strip the "data: " prefix) until
 *      you hit the terminating "ok"/"error" line.
 *   3. Pass that List<String> of raw lines (one per screen row) to
 *      Tn3270BufferParser.parse(lines).
 *
 * Each line in ReadBuffer(Ascii) output is a sequence of whitespace-
 * separated tokens, one token per screen column (mostly):
 *   - "41"            -> a 2-digit hex code = the ASCII value of the
 *                        character at that position
 *   - "SF(aa=nn,...)" -> start of a new field; the field attribute
 *                        byte itself occupies this screen position
 *   - "SA(aa=nn)"     -> an *extended* attribute (e.g. color) that
 *                        modifies the current field but does NOT
 *                        occupy a screen position
 *   - "GE(xx)"        -> a graphic escape character; occupies a
 *                        position like a normal hex code
 */
public class Tn3270BufferParser {

    // ---- Attribute type codes (the "aa" in SF(aa=nn) / SA(aa=nn)) ----
    private static final String ATTR_BASIC       = "c0"; // protected/numeric/etc bitmask
    private static final String ATTR_HIGHLIGHT   = "41"; // blink/reverse/underscore/intensify
    private static final String ATTR_FOREGROUND  = "42"; // color

    // ---- Bits within the ATTR_BASIC ("c0") value ----
    private static final int BASIC_PROTECTED   = 0x20;
    private static final int BASIC_NUMERIC     = 0x10;
    private static final int BASIC_DETECTABLE  = 0x04;
    private static final int BASIC_INTENSIFIED = 0x08;
    private static final int BASIC_NONDISPLAY  = 0x0c; // 0x08 | 0x04, check both bits
    private static final int BASIC_MODIFIED    = 0x01;

    private static final Map<String, String> COLOR_NAMES = new HashMap<>();
    static {
        COLOR_NAMES.put("f0", "neutral black");
        COLOR_NAMES.put("f1", "blue");
        COLOR_NAMES.put("f2", "red");
        COLOR_NAMES.put("f3", "pink");
        COLOR_NAMES.put("f4", "green");
        COLOR_NAMES.put("f5", "turquoise");
        COLOR_NAMES.put("f6", "yellow");
        COLOR_NAMES.put("f7", "neutral white");
    }

    private static final Pattern SF_PATTERN =
            Pattern.compile("^SF\\(([^)]*)\\)$");
    private static final Pattern SA_PATTERN =
            Pattern.compile("^SA\\(([^)]*)\\)$");
    private static final Pattern GE_PATTERN =
            Pattern.compile("^GE\\(([0-9a-fA-F]{2})\\)$");
    private static final Pattern HEX_PATTERN =
            Pattern.compile("^[0-9a-fA-F]{2}$");

    /** One screen position, with the field attributes in effect there. */
    public static class Cell {
        public final int row, col;
        public final char character;
        public final boolean isAttributeByte; // true for the SF position itself
        public final Map<String, Integer> attrs; // e.g. "c0" -> 0x20

        Cell(int row, int col, char character, boolean isAttributeByte,
             Map<String, Integer> attrs) {
            this.row = row;
            this.col = col;
            this.character = character;
            this.isAttributeByte = isAttributeByte;
            this.attrs = attrs;
        }

        public boolean isProtected() {
            Integer basic = attrs.get(ATTR_BASIC);
            return basic != null && (basic & BASIC_PROTECTED) != 0;
        }

        public boolean isNumeric() {
            Integer basic = attrs.get(ATTR_BASIC);
            return basic != null && (basic & BASIC_NUMERIC) != 0;
        }

        public boolean isModified() {
            Integer basic = attrs.get(ATTR_BASIC);
            return basic != null && (basic & BASIC_MODIFIED) != 0;
        }

        public boolean isNonDisplay() {
            Integer basic = attrs.get(ATTR_BASIC);
            return basic != null && (basic & BASIC_NONDISPLAY) == BASIC_NONDISPLAY;
        }

        /** Returns e.g. "red", or null if no explicit color was set (default). */
        public String colorName() {
            Integer fg = attrs.get(ATTR_FOREGROUND);
            if (fg == null) return null;
            return COLOR_NAMES.get(String.format("%02x", fg));
        }
    }

    /** A contiguous run of cells sharing the same field attribute (one SF to the next). */
    public static class Field {
        public final int startRow, startCol;
        public final boolean protectedField;
        public final boolean numeric;
        public final String color; // may be null
        public final String text;

        Field(int startRow, int startCol, boolean protectedField,
              boolean numeric, String color, String text) {
            this.startRow = startRow;
            this.startCol = startCol;
            this.protectedField = protectedField;
            this.numeric = numeric;
            this.color = color;
            this.text = text;
        }

        @Override
        public String toString() {
            return String.format("Field[%d,%d] %s%s color=%s text=\"%s\"",
                    startRow, startCol,
                    protectedField ? "PROTECTED" : "unprotected",
                    numeric ? "+numeric" : "",
                    color, text);
        }
    }

    /** Full parsed screen: raw cell grid plus the higher-level field list. */
    public static class Screen {
        public final List<List<Cell>> rows;
        public final List<Field> fields;

        Screen(List<List<Cell>> rows, List<Field> fields) {
            this.rows = rows;
            this.fields = fields;
        }

        /** Convenience: plain text of the whole screen, ignoring attributes. */
        public String toPlainText() {
            StringBuilder sb = new StringBuilder();
            for (List<Cell> row : rows) {
                for (Cell c : row) sb.append(c.character);
                sb.append('\n');
            }
            return sb.toString();
        }
    }

    /**
     * Parses raw ReadBuffer(Ascii) output lines (already stripped of the
     * "data: " prefix) into a Screen.
     */
    public static Screen parse(List<String> lines) {
        List<List<Cell>> grid = new ArrayList<>();
        List<Field> fields = new ArrayList<>();

        // Attributes currently in effect, carried across positions until
        // the next SF resets them, or an SA overrides one specific key.
        Map<String, Integer> currentAttrs = new HashMap<>();
        int fieldStartRow = -1, fieldStartCol = -1;
        StringBuilder fieldText = new StringBuilder();
        boolean haveOpenField = false;

        for (int row = 0; row < lines.size(); row++) {
            List<Cell> cells = new ArrayList<>();
            String[] tokens = lines.get(row).trim().split("\\s+");
            int col = 0;

            for (String token : tokens) {
                if (token.isEmpty()) continue;

                Matcher sf = SF_PATTERN.matcher(token);
                Matcher sa = SA_PATTERN.matcher(token);
                Matcher ge = GE_PATTERN.matcher(token);
                Matcher hex = HEX_PATTERN.matcher(token);

                if (sf.matches()) {
                    // Close the previous field (if any) before starting a new one.
                    if (haveOpenField) {
                        fields.add(buildField(fieldStartRow, fieldStartCol,
                                currentAttrs, fieldText.toString()));
                    }
                    currentAttrs = new HashMap<>(); // fresh attribute set for new field
                    parseAttrPairs(sf.group(1), currentAttrs);
                    fieldStartRow = row;
                    fieldStartCol = col;
                    fieldText = new StringBuilder();
                    haveOpenField = true;

                    cells.add(new Cell(row, col, ' ', true, new HashMap<>(currentAttrs)));
                    col++;

                } else if (sa.matches()) {
                    // Extended attribute: overrides a key in place, doesn't take a column.
                    parseAttrPairs(sa.group(1), currentAttrs);

                } else if (ge.matches()) {
                    int val = Integer.parseInt(ge.group(1), 16);
                    char c = (char) val;
                    cells.add(new Cell(row, col, c, false, new HashMap<>(currentAttrs)));
                    if (haveOpenField) fieldText.append(c);
                    col++;

                } else if (hex.matches()) {
                    int val = Integer.parseInt(token, 16);
                    char c = (char) val;
                    cells.add(new Cell(row, col, c, false, new HashMap<>(currentAttrs)));
                    if (haveOpenField) fieldText.append(c);
                    col++;

                } else {
                    // Unrecognized token (rare order types) - skip but keep column count sane.
                    col++;
                }
            }
            grid.add(cells);
        }

        // Close the final open field at end of screen.
        if (haveOpenField) {
            fields.add(buildField(fieldStartRow, fieldStartCol, currentAttrs, fieldText.toString()));
        }

        return new Screen(grid, fields);
    }

    private static void parseAttrPairs(String body, Map<String, Integer> into) {
        // body looks like "c0=20,42=f2"
        for (String pair : body.split(",")) {
            String[] kv = pair.split("=");
            if (kv.length == 2) {
                try {
                    into.put(kv[0].trim(), Integer.parseInt(kv[1].trim(), 16));
                } catch (NumberFormatException ignored) {
                }
            }
        }
    }

    private static Field buildField(int row, int col, Map<String, Integer> attrs, String text) {
        Integer basic = attrs.get(ATTR_BASIC);
        boolean isProtected = basic != null && (basic & BASIC_PROTECTED) != 0;
        boolean isNumeric = basic != null && (basic & BASIC_NUMERIC) != 0;
        Integer fg = attrs.get(ATTR_FOREGROUND);
        String color = fg == null ? null : COLOR_NAMES.get(String.format("%02x", fg));
        return new Field(row, col, isProtected, isNumeric, color, text.trim());
    }

    // ---- quick manual test ----
    public static void main(String[] args) {
        // Example: a protected red label "USER:" followed by an unprotected input field.
        List<String> sample = Arrays.asList(
                "SF(c0=e0,42=f2) 55 53 45 52 3a SF(c0=00) 40 40 40 40 40 40 40 40 40 40"
        );
        Screen screen = parse(sample);
        for (Field f : screen.fields) {
            System.out.println(f);
        }
    }
}