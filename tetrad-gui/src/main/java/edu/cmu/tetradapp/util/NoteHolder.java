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

package edu.cmu.tetradapp.util;

import java.awt.*;

/**
 * Something the user can write a note about, such as a session box. It lets a window that shows the thing, such as
 * the editor window of a box, offer the note without knowing what the thing is.
 *
 * @author josephramsey
 * @author Claude
 */
public interface NoteHolder {

    /**
     * Returns the note.
     *
     * @return the note, or the empty string if there is none.
     */
    String getNote();

    /**
     * Lets the user read and change the note, in a dialog, and keeps what the user settles on.
     *
     * @param anchor the component the dialog is to appear by; if null, the holder chooses.
     */
    void editNote(Component anchor);
}
