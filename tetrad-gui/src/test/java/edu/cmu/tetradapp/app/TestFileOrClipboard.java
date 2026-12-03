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

import org.junit.Test;

import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * Tests the copying and pasting behind "Save Session Description" and "Load Session Description", on a clipboard of
 * the test's own, so that no display is needed and the user's clipboard is left alone.
 *
 * @author Claude
 */
public class TestFileOrClipboard {

    /**
     * Text that is copied is the text that is pasted, line breaks, indentation and characters beyond ASCII
     * included, and a later copy replaces an earlier one.
     */
    @Test
    public void testWhatIsCopiedIsPasted() {
        Clipboard clipboard = new Clipboard("test");
        String text = "Tetrad session description, format 1\n\n[Box Données]\nType: Data\nBegin knowledge\n"
                      + "    0  X1 X2\nEnd knowledge\n\nEnd of session description\n";

        FileOrClipboard.copy(text, clipboard);
        assertEquals(text, FileOrClipboard.paste(clipboard));

        FileOrClipboard.copy("second", clipboard);
        assertEquals("second", FileOrClipboard.paste(clipboard));
    }

    /**
     * A clipboard with nothing on it, or with something that is not text, gives null and no exception.
     */
    @Test
    public void testAClipboardWithNoText() {
        Clipboard clipboard = new Clipboard("test");
        assertNull(FileOrClipboard.paste(clipboard));

        DataFlavor picture = DataFlavor.imageFlavor;
        clipboard.setContents(new Transferable() {
            @Override
            public DataFlavor[] getTransferDataFlavors() {
                return new DataFlavor[]{picture};
            }

            @Override
            public boolean isDataFlavorSupported(DataFlavor flavor) {
                return picture.equals(flavor);
            }

            @Override
            public Object getTransferData(DataFlavor flavor) {
                return new java.awt.image.BufferedImage(1, 1, java.awt.image.BufferedImage.TYPE_INT_RGB);
            }
        }, null);

        assertNull(FileOrClipboard.paste(clipboard));
    }
}
