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

package edu.cmu.tetradapp.description;

import edu.cmu.tetradapp.model.NoteModel;
import edu.cmu.tetradapp.model.SessionNodeWrapper;
import edu.cmu.tetradapp.model.SessionNotes;
import edu.cmu.tetradapp.model.SessionWrapper;
import edu.cmu.tetradapp.session.SessionNode;
import org.junit.Test;

import java.util.List;

import static edu.cmu.tetradapp.description.TestSessionDescription.DATE;
import static org.junit.Assert.*;

/**
 * Tests that the note of a box and the note of a session are written into a session description, are restored when a
 * session is built from the description, and are written as comments in a py-tetrad script.
 *
 * @author Claude
 */
public class TestSessionDescriptionNotes {

    private static final String SEARCH_NOTE = "FGES with the tiers from Knowledge1.\n\n  End note\nRerun if the "
                                              + "pilot rows come back.";

    private static final String EMPTY_BOX_NOTE = "To be a second search, with a test.";

    private static final String SESSION_NOTE = "The study data, second pass.\nBuilt for the March meeting.";

    private static SessionNode node(SessionWrapper session, String name) {
        return ((SessionNodeWrapper) session.getNode(name)).getSessionNode();
    }

    /**
     * The session the other description tests use, with a note on a box that has a model, a note on a box that has
     * none, and a note for the session.
     */
    private static SessionWrapper buildSession() throws Exception {
        SessionWrapper session = TestSessionDescription.buildSession();
        SessionNotes.set(node(session, "Search1"), SEARCH_NOTE);
        SessionNotes.set(node(session, "Search2"), EMPTY_BOX_NOTE);
        SessionNotes.set(session, SESSION_NOTE);
        return session;
    }

    private static SessionDescription describeAndRead(SessionWrapper session) {
        String text = SessionDescriptionWriter.toText(new SessionDescriber().describe(session, DATE));
        SessionDescriptionParser.Result parsed = SessionDescriptionParser.parse(text);
        assertEquals(List.of(), parsed.warnings());
        return parsed.description();
    }

    @Test
    public void testNotesAreWritten() throws Exception {
        String text = SessionDescriptionWriter.toText(new SessionDescriber().describe(buildSession(), DATE));

        // The session's note stands in the header, before the first box.
        int sessionNote = text.indexOf("Begin note\n    The study data, second pass.\n    Built for the March meeting."
                                       + "\nEnd note\n");
        assertTrue(text, sessionNote > 0);
        assertTrue(sessionNote < text.indexOf("[Box "));

        // A box's note comes after its location and before its settings, with a line that could be taken for the
        // end of the block guarded.
        int box = text.indexOf("[Box Search1]");
        int boxNote = text.indexOf("Begin note\n    FGES with the tiers from Knowledge1.\n\n      \\End note\n"
                                   + "    Rerun if the pilot rows come back.\nEnd note\n", box);
        assertTrue(text, boxNote > box);
        assertTrue(text.indexOf("Location:", box) < boxNote);
        assertTrue(boxNote < text.indexOf("Algorithm:", box));

        // A box with no model has its note too.
        assertTrue(text.contains("Begin note\n    " + EMPTY_BOX_NOTE + "\nEnd note\n"));
    }

    @Test
    public void testASessionWithoutNotesIsDescribedAsBefore() throws Exception {
        SessionDescription description = new SessionDescriber().describe(TestSessionDescription.buildSession(), DATE);
        assertEquals(List.of(), description.getHeaderBlocks());

        // The only "note" block is the text of the old Note box.
        String text = SessionDescriptionWriter.toText(description);
        assertEquals(text.indexOf("Begin note"), text.lastIndexOf("Begin note"));
        assertTrue(text.indexOf("Begin note") > text.indexOf("[Box Note1]"));
    }

    @Test
    public void testNotesAreRestored() throws Exception {
        SessionDescription description = describeAndRead(buildSession());
        assertEquals(List.of(SESSION_NOTE.split("\n")), description.getHeaderBlock(SessionDescription.NOTE));

        SessionRebuilder.Result result = SessionRebuilder.rebuild(description, "study.tet");
        SessionWrapper rebuilt = result.session();
        assertEquals(List.of(), result.problems());

        assertEquals(SESSION_NOTE, SessionNotes.get(rebuilt));
        assertEquals(SEARCH_NOTE, SessionNotes.get(node(rebuilt, "Search1")));
        assertEquals(EMPTY_BOX_NOTE, SessionNotes.get(node(rebuilt, "Search2")));
        assertEquals("", SessionNotes.get(node(rebuilt, "Data1")));

        // The text of the old Note box is the text of its model, not a note about the box.
        assertEquals("", SessionNotes.get(node(rebuilt, "Note1")));
        NoteModel old = (NoteModel) node(rebuilt, "Note1").getModel();
        assertTrue(old.getNote().getText(0, old.getNote().getLength()).startsWith("Second pass"));

        // Describing the rebuilt session, before its boxes have models, gives back the description.
        assertEquals(SessionDescriptionWriter.toText(description),
                SessionDescriptionWriter.toText(new SessionDescriber().describe(rebuilt, DATE)));
    }

    /**
     * A box built from a description is described, until it has a model, by the description it was built from. Its
     * note is the exception: it is read from the box, so a note changed or removed since is described as it now is.
     */
    @Test
    public void testANoteChangedAfterRebuildingIsDescribedAsChanged() throws Exception {
        SessionWrapper rebuilt = SessionRebuilder.rebuild(describeAndRead(buildSession()), "rebuilt.tet").session();
        assertNull(node(rebuilt, "Search1").getModel());

        SessionNotes.set(node(rebuilt, "Search1"), "A new note.");
        SessionNotes.set(node(rebuilt, "Search2"), "");

        SessionDescription again = describeAndRead(rebuilt);
        assertEquals(List.of("A new note."), again.getBox("Search1").getBlock(StandardDescribers.NOTE_BLOCK));
        assertNull(again.getBox("Search2").getBlock(StandardDescribers.NOTE_BLOCK));

        String text = SessionDescriptionWriter.toText(again);
        assertFalse(text.contains("FGES with the tiers"));
        assertFalse(text.contains(EMPTY_BOX_NOTE));

        // The search's settings are still those of the description it was built from.
        assertNotNull(again.getBox("Search1").get(StandardDescribers.ALGORITHM));
    }

    @Test
    public void testNotesAreCommentsInTheScript() throws Exception {
        String script = PyTetradScript.render(describeAndRead(buildSession())).script();

        assertTrue(script, script.contains("#\n# Session note: The study data, second pass.\n"
                                           + "#               Built for the March meeting.\n"));

        int heading = script.indexOf("# ---- Box \"Search1\"");
        assertTrue(script, heading > 0);
        int note = script.indexOf("# Note: FGES with the tiers from Knowledge1.\n#\n#       End note\n"
                                  + "#       Rerun if the pilot rows come back.\n", heading);
        assertEquals(script, script.indexOf('\n', heading) + 1, note);

        // The note is no setting of the box.
        assertFalse(script.contains("note, "));
    }
}
