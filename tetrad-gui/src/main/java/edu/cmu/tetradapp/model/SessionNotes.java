///////////////////////////////////////////////////////////////////////////////
// For information as to what this class does, see the Javadoc, below.       //
//                                                                           //
// Copyright (C) 2025 by Joseph Ramsey, Peter Spirtes, Clark Glymour,        //
// and Richard Scheines.                                                     //
//                                                                           //
// This program is free software: you can redistribute it and/or modify      //
// it under the terms of the GNU General Public License as published by      //
// the Free Software Foundation, either version 3 of the License, or         //
// (at your option) any later version.                                       //
//                                                                           //
// This program is distributed in the hope that it will be useful,           //
// but WITHOUT ANY WARRANTY; without even the implied warranty of            //
// MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the             //
// GNU General Public License for more details.                              //
//                                                                           //
// You should have received a copy of the GNU General Public License         //
// along with this program.  If not, see <https://www.gnu.org/licenses/>.    //
///////////////////////////////////////////////////////////////////////////////

package edu.cmu.tetradapp.model;

import edu.cmu.tetradapp.session.SessionNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Keeps the notes a user writes about a session: one for each box, saying what the box is for, and one for the
 * session as a whole. These take the place of the free-standing Note box, which was not attached to the box it was
 * about.
 * <p>
 * A note is plain text. A box's note is kept in the attribute map of its {@link SessionNode}, and the session's note
 * in the attribute map the {@link SessionWrapper} has as a graph. Both maps are long-standing serialized fields, so a
 * note adds no field and no class to a saved session: sessions saved before there were notes load as they did, and a
 * session saved with notes loads in a version of Tetrad that knows nothing of them, which passes them over. A note
 * belongs to the box and not to the model in it, so it outlasts the model, and it goes with the box when the box is
 * cloned or copied.
 *
 * @author josephramsey
 * @author Claude
 */
public final class SessionNotes {

    /**
     * The attribute of a session node under which its note is kept.
     */
    public static final String BOX_NOTE = "note";

    /**
     * The attribute of a session wrapper under which the note for the whole session is kept.
     */
    public static final String SESSION_NOTE = "sessionNote";

    /**
     * The width, in characters, to which a note is wrapped in a tool tip.
     */
    private static final int TIP_WIDTH = 60;

    /**
     * The most lines of a note that a tool tip shows.
     */
    private static final int TIP_LINES = 14;

    private SessionNotes() {
    }

    /**
     * Returns the note of the given box.
     *
     * @param node the session node of the box.
     * @return the note, or the empty string if the box has none.
     */
    public static String get(SessionNode node) {
        return node == null ? "" : text(node.getAllAttributes(), BOX_NOTE);
    }

    /**
     * Gives the given box the given note. A note that is null or blank removes the box's note.
     *
     * @param node the session node of the box.
     * @param note the note.
     * @return true if this changed the note of the box.
     */
    public static boolean set(SessionNode node, String note) {
        String text = normalize(note);

        if (text.equals(get(node))) {
            return false;
        }

        if (text.isEmpty()) {
            node.removeAttribute(BOX_NOTE);
        } else {
            node.addAttribute(BOX_NOTE, text);
        }

        return true;
    }

    /**
     * Returns the note for the given session as a whole.
     *
     * @param session the session.
     * @return the note, or the empty string if the session has none.
     */
    public static String get(SessionWrapper session) {
        return session == null ? "" : text(session.getAllAttributes(), SESSION_NOTE);
    }

    /**
     * Gives the given session the given note. A note that is null or blank removes the session's note.
     *
     * @param session the session.
     * @param note    the note.
     * @return true if this changed the note of the session.
     */
    public static boolean set(SessionWrapper session, String note) {
        String text = normalize(note);

        if (text.equals(get(session))) {
            return false;
        }

        if (text.isEmpty()) {
            session.removeAttribute(SESSION_NOTE);
        } else {
            session.addAttribute(SESSION_NOTE, text);
        }

        return true;
    }

    /**
     * Returns the given note as it is kept: with its lines ended by the newline character, without white space at
     * the ends of its lines, and without blank lines before its first line or after its last. A note that is null or
     * blank comes back as the empty string.
     *
     * @param note the note as typed.
     * @return the note as kept.
     */
    public static String normalize(String note) {
        if (note == null || note.isBlank()) {
            return "";
        }

        List<String> lines = new ArrayList<>();

        for (String line : note.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1)) {
            lines.add(line.stripTrailing());
        }

        while (!lines.isEmpty() && lines.get(0).isEmpty()) {
            lines.remove(0);
        }

        while (!lines.isEmpty() && lines.get(lines.size() - 1).isEmpty()) {
            lines.remove(lines.size() - 1);
        }

        return String.join("\n", lines);
    }

    /**
     * Returns the given note as the text of a tool tip: wrapped, with a long note cut short.
     *
     * @param note the note.
     * @return the tool tip text, in HTML, or null if the note is null or blank, so that no tool tip is shown.
     */
    public static String toToolTip(String note) {
        String text = normalize(note);

        if (text.isEmpty()) {
            return null;
        }

        List<String> lines = new ArrayList<>();

        for (String line : text.split("\n", -1)) {
            wrap(line, lines);
        }

        StringBuilder html = new StringBuilder("<html>");
        int shown = Math.min(lines.size(), TIP_LINES);

        for (int i = 0; i < shown; i++) {
            if (i > 0) {
                html.append("<br>");
            }

            html.append(escape(lines.get(i)));
        }

        if (lines.size() > shown) {
            html.append("<br>...");
        }

        return html.append("</html>").toString();
    }

    private static String text(Map<String, Object> attributes, String key) {
        Object value = attributes == null ? null : attributes.get(key);
        return value instanceof String s ? s : "";
    }

    /**
     * Adds the given line to the given lines, broken at spaces so that no piece is wider than the tool tip, except
     * that a single word wider than the tool tip is broken where the tool tip ends.
     */
    private static void wrap(String line, List<String> lines) {
        String rest = line;

        while (rest.length() > TIP_WIDTH) {
            int cut = rest.lastIndexOf(' ', TIP_WIDTH);

            if (cut <= 0) {
                cut = TIP_WIDTH;
            }

            lines.add(rest.substring(0, cut).stripTrailing());
            rest = rest.substring(cut).stripLeading();
        }

        lines.add(rest);
    }

    private static String escape(String line) {
        return line.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
