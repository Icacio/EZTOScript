package EZTOScript;
import javax.swing.*;
import javax.swing.text.*;
import java.awt.*;
import java.util.List;
import java.util.*;

/**
 * A JTextPane specialized to behave like a 3270 display:
 *  - Native text handling: clipboard, cursor, mouse selection, all free
 *    from JTextComponent.
 *  - Per-field colors/background, driven by a Tn3270BufferParser.Screen.
 *  - Protected fields are not editable (overtype only inside unprotected
 *    fields, never insert/delete, matching real 3270 field behavior).
 *  - Tab / Shift+Tab jump between unprotected fields instead of inserting
 *    a literal tab.
 *  - Enter does not insert a newline; it fires onAid("Enter") instead,
 *    so your code can send Enter() to the host along with the field text.
 *
 * This depends on Tn3270BufferParser (Screen / Field / Cell) from the
 * earlier parser file - drop both files in the same source folder.
 */
public class Tn3270Pane extends JTextPane {

    /** Implement this to react to host-bound actions (Enter, PF keys, Tab is handled locally). */
    public interface Tn3270ActionListener {
        void onAid(String aidName);
    }

    private final int rows;
    private final int cols;
    private boolean[] protectedMask;      // indexed by document offset
    private List<Tn3270BufferParser.Field> currentFields = new ArrayList<>();
    private Tn3270ActionListener actionListener;

    public Tn3270Pane(int rows, int cols) {
        this.rows = rows;
        this.cols = cols;
        this.protectedMask = new boolean[capacity()];

        setFont(new Font(Font.MONOSPACED, Font.PLAIN, 14));
        setBackground(Color.BLACK);
        setCaretColor(Color.WHITE);
        setEditable(true);

        ((AbstractDocument) getStyledDocument()).setDocumentFilter(new FieldAwareFilter());
        setNavigationFilter(new SkipProtectedNavigationFilter());
        installKeyBindings();
    }

    public void setActionListener(Tn3270ActionListener l) {
        this.actionListener = l;
    }

    private int capacity() {
        return rows * (cols + 1); // +1 for the newline we insert after each row
    }

    private int offset(int row, int col) {
        return row * (cols + 1) + col;
    }

    // ---------------------------------------------------------------
    // Rendering a parsed Screen
    // ---------------------------------------------------------------

    /** Repaints the whole pane from a freshly parsed Screen (e.g. after ReadBuffer). */
    public void render(Tn3270BufferParser.Screen screen) {
        StyledDocument doc = getStyledDocument();
        boolean[] newMask = new boolean[capacity()];

        try {
            doc.remove(0, doc.getLength());

            for (int r = 0; r < screen.rows.size() && r < rows; r++) {
                List<Tn3270BufferParser.Cell> rowCells = screen.rows.get(r);
                StringBuilder line = new StringBuilder();
                for (int c = 0; c < cols; c++) {
                    if (c < rowCells.size()) {
                        char ch = rowCells.get(c).character;
                        line.append(ch == 0 ? ' ' : ch);
                        newMask[offset(r, c)] = rowCells.get(c).isProtected();
                    } else {
                        line.append(' ');
                        newMask[offset(r, c)] = true; // padding treated as protected
                    }
                }
                line.append('\n');
                doc.insertString(doc.getLength(), line.toString(), null);

                // Apply per-cell color/attributes for this row.
                for (int c = 0; c < cols && c < rowCells.size(); c++) {
                    Tn3270BufferParser.Cell cell = rowCells.get(c);
                    SimpleAttributeSet attrs = new SimpleAttributeSet();
                    String colorName = cell.colorName();
                    StyleConstants.setForeground(attrs, awtColor(colorName));
                    StyleConstants.setBackground(attrs, Color.BLACK);
                    if (cell.isNonDisplay()) {
                        // e.g. password fields - render as background-on-background (invisible)
                        StyleConstants.setForeground(attrs, Color.BLACK);
                    }
                    doc.setCharacterAttributes(offset(r, c), 1, attrs, true);
                }
            }
        } catch (BadLocationException e) {
            throw new RuntimeException(e);
        }

        this.protectedMask = newMask;
        this.currentFields = screen.fields;
    }

    private static Color awtColor(String name) {
        if (name == null) return Color.GREEN; // classic 3270 default
        switch (name) {
            case "blue": return Color.BLUE;
            case "red": return Color.RED;
            case "pink": return Color.PINK;
            case "green": return Color.GREEN;
            case "turquoise": return Color.CYAN;
            case "yellow": return Color.YELLOW;
            case "neutral white": return Color.WHITE;
            default: return Color.GREEN; // neutral black -> render as green on black, classic style
        }
    }

    // ---------------------------------------------------------------
    // Reading back what the user typed, field by field
    // ---------------------------------------------------------------

    /** Returns the current text of each unprotected field, in screen order. */
    public List<String> getUnprotectedFieldValues() {
        List<String> values = new ArrayList<>();
        String text = getText();
        String[] lines = text.split("\n", -1);
        for (Tn3270BufferParser.Field f : currentFields) {
            if (f.protectedField) continue;
            // Field text runs from just after its start position to the
            // next field start or end of row - here we just re-read the
            // row segment since we know the field's starting column.
            if (f.startRow < lines.length) {
                String rowText = lines[f.startRow];
                int from = Math.min(f.startCol, rowText.length());
                values.add(rowText.substring(from).trim());
            }
        }
        return values;
    }

    // ---------------------------------------------------------------
    // Enforcing protected fields: overtype-only editing
    // ---------------------------------------------------------------

    private class FieldAwareFilter extends DocumentFilter {
        @Override
        public void insertString(FilterBypass fb, int offset, String text, AttributeSet attr) {
            // Never allow plain inserts - everything becomes overtype via replace().
            replace(fb, offset, 0, text, attr);
        }

        @Override
        public void remove(FilterBypass fb, int offset, int length) {
            // Instead of deleting (which would shift the grid), overtype with spaces.
            replace(fb, offset, length, spaces(length), null);
        }

        @Override
        public void replace(FilterBypass fb, int offset, int length, String text, AttributeSet attrs) {
            if (text == null) text = "";
            for (int i = 0; i < Math.max(length, text.length()); i++) {
                int pos = offset + i;
                if (pos < protectedMask.length && protectedMask[pos]) {
                    Toolkit.getDefaultToolkit().beep();
                    return; // reject the whole edit if it touches a protected cell
                }
            }
            try {
                int replaceLen = Math.min(length, text.length());
                if (replaceLen > 0) {
                    super.replace(fb, offset, replaceLen, text.substring(0, replaceLen), attrs);
                }
                // Any leftover chars (typed string longer than selection) overtype forward,
                // one at a time, respecting the same protected check.
                for (int i = replaceLen; i < text.length(); i++) {
                    int pos = offset + i;
                    if (pos >= protectedMask.length || protectedMask[pos]) break;
                    super.replace(fb, pos, 1, String.valueOf(text.charAt(i)), attrs);
                }
            } catch (BadLocationException e) {
                throw new RuntimeException(e);
            }
        }

        private String spaces(int n) {
            char[] c = new char[n];
            Arrays.fill(c, ' ');
            return new String(c);
        }
    }

    // ---------------------------------------------------------------
    // Keeping the caret out of protected territory
    // ---------------------------------------------------------------

    private class SkipProtectedNavigationFilter extends NavigationFilter {
        @Override
        public void setDot(FilterBypass fb, int dot, Position.Bias bias) {
            fb.setDot(nearestUnprotected(dot), bias);
        }

        @Override
        public void moveDot(FilterBypass fb, int dot, Position.Bias bias) {
            fb.moveDot(nearestUnprotected(dot), bias);
        }

        private int nearestUnprotected(int pos) {
            if (pos < 0) pos = 0;
            if (pos >= protectedMask.length) return protectedMask.length - 1;
            if (!protectedMask[pos]) return pos;
            // Search forward first, then wrap and search from the start.
            for (int i = pos; i < protectedMask.length; i++) {
                if (!protectedMask[i]) return i;
            }
            for (int i = 0; i < pos; i++) {
                if (!protectedMask[i]) return i;
            }
            return pos; // whole screen protected - nothing to do
        }
    }

    // ---------------------------------------------------------------
    // Tab / Shift+Tab field navigation, Enter -> host AID instead of newline
    // ---------------------------------------------------------------

    private void installKeyBindings() {
        InputMap im = getInputMap(JComponent.WHEN_FOCUSED);
        ActionMap am = getActionMap();

        im.put(KeyStroke.getKeyStroke("TAB"), "nextField");
        im.put(KeyStroke.getKeyStroke("shift TAB"), "prevField");
        im.put(KeyStroke.getKeyStroke("ENTER"), "hostEnter");

        am.put("nextField", new AbstractAction() {
            public void actionPerformed(java.awt.event.ActionEvent e) {
                jumpToField(1);
            }
        });
        am.put("prevField", new AbstractAction() {
            public void actionPerformed(java.awt.event.ActionEvent e) {
                jumpToField(-1);
            }
        });
        am.put("hostEnter", new AbstractAction() {
            public void actionPerformed(java.awt.event.ActionEvent e) {
                if (actionListener != null) actionListener.onAid("Enter");
            }
        });
    }

    private void jumpToField(int direction) {
        if (currentFields.isEmpty()) return;
        int caret = getCaretPosition();
        // Figure out which field we're logically "in" or after.
        List<Tn3270BufferParser.Field> unprotectedFields = new ArrayList<>();
        for (Tn3270BufferParser.Field f : currentFields) {
            if (!f.protectedField) unprotectedFields.add(f);
        }
        if (unprotectedFields.isEmpty()) return;

        int currentRow = 0, currentCol = 0;
        try {
            currentRow = getCaretRow(caret);
            currentCol = caret - offset(currentRow, 0);
        } catch (Exception ignored) {}

        int bestIndex = 0;
        if (direction > 0) {
            for (int i = 0; i < unprotectedFields.size(); i++) {
                Tn3270BufferParser.Field f = unprotectedFields.get(i);
                if (f.startRow > currentRow || (f.startRow == currentRow && f.startCol > currentCol)) {
                    bestIndex = i;
                    setCaretPosition(offset(f.startRow, f.startCol) + 1); // +1: skip the attribute byte itself
                    return;
                }
            }
            Tn3270BufferParser.Field f = unprotectedFields.get(0); // wrap
            setCaretPosition(offset(f.startRow, f.startCol) + 1);
        } else {
            for (int i = unprotectedFields.size() - 1; i >= 0; i--) {
                Tn3270BufferParser.Field f = unprotectedFields.get(i);
                if (f.startRow < currentRow || (f.startRow == currentRow && f.startCol < currentCol)) {
                    setCaretPosition(offset(f.startRow, f.startCol) + 1);
                    return;
                }
            }
            Tn3270BufferParser.Field f = unprotectedFields.get(unprotectedFields.size() - 1); // wrap
            setCaretPosition(offset(f.startRow, f.startCol) + 1);
        }
    }

    private int getCaretRow(int caretOffset) {
        return caretOffset / (cols + 1);
    }
}