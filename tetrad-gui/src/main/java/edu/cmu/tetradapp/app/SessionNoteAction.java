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

package edu.cmu.tetradapp.app;

import edu.cmu.tetrad.util.JOptionUtils;
import edu.cmu.tetradapp.util.DesktopController;
import edu.cmu.tetradapp.util.SessionEditorIndirectRef;

import javax.swing.*;
import java.awt.event.ActionEvent;

/**
 * Opens the note for the frontmost session: a note about the session as a whole, as against the note of a box, which
 * says what that box is for. The same note is opened by the Session Note button of the session's toolbar and by a
 * right click on the background of its workbench.
 *
 * @author josephramsey
 * @author Claude
 * @see SessionEditorWorkbench#editSessionNote(java.awt.Component)
 */
final class SessionNoteAction extends AbstractAction {

    /**
     * Constructs the action.
     */
    public SessionNoteAction() {
        super("Session Note...");
    }

    /**
     * {@inheritDoc}
     * <p>
     * Opens the note of the frontmost session.
     */
    @Override
    public void actionPerformed(ActionEvent e) {
        SessionEditorIndirectRef sessionEditorRef = DesktopController.getInstance().getFrontmostSessionEditor();

        if (!(sessionEditorRef instanceof SessionEditor sessionEditor)) {
            JOptionPane.showMessageDialog(JOptionUtils.centeringComp(), "There is no session to write a note for.");
            return;
        }

        sessionEditor.getSessionWorkbench().editSessionNote(null);
    }
}
