/// ////////////////////////////////////////////////////////////////////////////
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

import edu.cmu.tetradapp.session.Session;
import edu.cmu.tetradapp.session.SessionNode;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;

import static org.junit.Assert.*;

/**
 * Tests the notes of session boxes and of sessions: that a note is kept and removed as asked, and above all that it
 * goes where the box and the session go, which is through serialization, since that is how a session is saved and how
 * a box is cloned or copied.
 *
 * @author Claude
 */
public class TestSessionNotes {

    private static Object roundTrip(Object object) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(object);
        }

        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            return in.readObject();
        }
    }

    @Test
    public void aBoxKeepsAndLosesItsNote() {
        SessionNode node = new SessionNode("Search", "Search1", new Class[0]);
        assertEquals("", SessionNotes.get(node));

        assertTrue(SessionNotes.set(node, "BOSS with the tiers."));
        assertEquals("BOSS with the tiers.", SessionNotes.get(node));

        // The same note again is no change.
        assertFalse(SessionNotes.set(node, "BOSS with the tiers.  \n"));

        // A blank note removes the note, attribute and all.
        assertTrue(SessionNotes.set(node, "   \n "));
        assertEquals("", SessionNotes.get(node));
        assertFalse(node.getAllAttributes().containsKey(SessionNotes.BOX_NOTE));
    }

    @Test
    public void aNoteIsKeptTidy() {
        assertEquals("", SessionNotes.normalize(null));
        assertEquals("", SessionNotes.normalize(" \n\t"));
        assertEquals("one\n\ntwo", SessionNotes.normalize("\r\none  \r\n\r\ntwo\t\n\n"));
    }

    @Test
    public void aBoxNoteGoesThroughSerialization() throws Exception {
        SessionNode node = new SessionNode("Search", "Search1", new Class[0]);
        SessionNotes.set(node, "First line.\nSecond line.");

        SessionNodeWrapper wrapper = new SessionNodeWrapper(node);
        wrapper.setButtonType("Search");

        SessionNodeWrapper copy = (SessionNodeWrapper) roundTrip(wrapper);
        assertEquals("First line.\nSecond line.", SessionNotes.get(copy.getSessionNode()));
    }

    @Test
    public void aSessionNoteGoesThroughSerialization() throws Exception {
        SessionWrapper session = new SessionWrapper(new Session("test"));
        assertEquals("", SessionNotes.get(session));

        SessionNode node = new SessionNode("Data", "Data1", new Class[0]);
        SessionNotes.set(node, "The November data.");
        SessionNodeWrapper wrapper = new SessionNodeWrapper(node);
        wrapper.setButtonType("Data");
        session.addNode(wrapper);

        assertTrue(SessionNotes.set(session, "What the session is about."));

        SessionWrapper copy = (SessionWrapper) roundTrip(session);
        assertEquals("What the session is about.", SessionNotes.get(copy));
        assertEquals(1, copy.getNodes().size());
        assertEquals("The November data.",
                SessionNotes.get(((SessionNodeWrapper) copy.getNodes().get(0)).getSessionNode()));

        assertTrue(SessionNotes.set(copy, ""));
        assertFalse(copy.getAllAttributes().containsKey(SessionNotes.SESSION_NOTE));
    }

    @Test
    public void aToolTipIsWrappedEscapedAndCutShort() {
        assertNull(SessionNotes.toToolTip(""));
        assertNull(SessionNotes.toToolTip(null));

        String tip = SessionNotes.toToolTip("a < b & c");
        assertEquals("<html>a &lt; b &amp; c</html>", tip);

        String wrapped = SessionNotes.toToolTip("word ".repeat(30));
        assertTrue(wrapped.contains("<br>"));

        for (String line : wrapped.replace("<html>", "").replace("</html>", "").split("<br>")) {
            assertTrue(line.length() <= 60);
        }

        String cut = SessionNotes.toToolTip("line\n".repeat(40));
        assertTrue(cut.endsWith("<br>...</html>"));
    }
}
