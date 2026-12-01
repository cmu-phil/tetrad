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

package edu.cmu.tetradapp.app;

import edu.cmu.tetradapp.workbench.DisplayComp;

/**
 * The appearance of a session node.
 *
 * @author josephramsey
 * @version $Id: $Id
 */
public interface SessionDisplayComp extends DisplayComp {

    /**
     * <p>setAcronym.</p>
     *
     * @param acronym the acronym (e.g. "PC") for the node.
     */
    void setAcronym(String acronym);

    /**
     * <p>setHasModel.</p>
     *
     * @param b whether the node has a model--i.e. whether it should be rendered in the "filled" color or not.
     */
    void setHasModel(boolean b);

    /**
     * Sets the session node type (the button type, e.g. "Search" or "Data") so the display can label or tint itself
     * by type. The default does nothing, for display components that do not show the type.
     *
     * @param nodeType the node's button type.
     */
    default void setNodeType(String nodeType) {
    }

    /**
     * Sets whether the box has a note, so that the display can mark the box as having one. The default does nothing,
     * for display components that do not show the mark.
     *
     * @param hasNote whether the box has a note.
     */
    default void setHasNote(boolean hasNote) {
    }

    /**
     * Returns where the mark for the box's note is, in the coordinates of the display component, with a little room
     * around it so that it is easy to click. The default is null, for display components that do not show the mark.
     *
     * @return the place of the mark, or null if no mark is showing.
     */
    default java.awt.Rectangle getNoteMarkBounds() {
        return null;
    }

}




