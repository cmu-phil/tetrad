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


package edu.cmu.tetrad.test;

import edu.cmu.tetrad.util.ParamDescription;
import edu.cmu.tetrad.util.ParamDescriptions;
import edu.cmu.tetrad.util.Params;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * The registered ranges of the parameters.
 * <p>
 * A parameter whose value is a long had no range in effect, whatever range was registered for it: its bounds were
 * read as longs and handed to the constructor of {@link ParamDescription} for decimal bounds, there being none for
 * long bounds, so the long bounds stayed without limits. That hid a wrong entry. The seed was registered with a least
 * value of 50 and a default of -1, which, once ranges for longs took effect, would have stopped -1 from being typed.
 *
 * @author Claude
 */
public class TestParamDescriptionRanges {

    @Test
    public void boundsGivenAsLongsAreKeptAsLongBounds() {
        ParamDescription description = new ParamDescription("x", "X", "x.", 5L, 1L, 10L);

        assertEquals(1L, description.getLowerBoundLong());
        assertEquals(10L, description.getUpperBoundLong());

        // The bounds of the other kinds are left without limits.
        assertEquals(Integer.MIN_VALUE, description.getLowerBoundInt());
        assertEquals(Integer.MAX_VALUE, description.getUpperBoundInt());
        assertEquals(Double.NEGATIVE_INFINITY, description.getLowerBoundDouble(), 0.0);
        assertEquals(Double.POSITIVE_INFINITY, description.getUpperBoundDouble(), 0.0);
    }

    @Test
    public void boundsOfTheOtherKindsGoWhereTheyDid() {
        ParamDescription whole = new ParamDescription("k", "K", "k.", 3, 1, 10);
        assertEquals(1, whole.getLowerBoundInt());
        assertEquals(10, whole.getUpperBoundInt());
        assertEquals(Long.MIN_VALUE, whole.getLowerBoundLong());

        ParamDescription decimal = new ParamDescription("a", "A", "a.", 0.5, 0.0, 1.0);
        assertEquals(0.0, decimal.getLowerBoundDouble(), 0.0);
        assertEquals(1.0, decimal.getUpperBoundDouble(), 0.0);
        assertEquals(Long.MIN_VALUE, decimal.getLowerBoundLong());
    }

    @Test
    public void registeredRangesOfLongParametersTakeEffect() {
        ParamDescriptions descriptions = ParamDescriptions.getInstance();

        // Registered as 0 and up.
        assertEquals(0L, descriptions.get("cordSeed").getLowerBoundLong());
        assertEquals(Long.MAX_VALUE, descriptions.get("cordSeed").getUpperBoundLong());

        // Registered as -1 and up, -1 meaning none.
        assertEquals(-1L, descriptions.get(Params.TEST_TIMEOUT).getLowerBoundLong());

        // -1 is "off" and is the default, so it has to be allowed.
        assertEquals(-1L, descriptions.get(Params.SEED).getDefaultValue());
        assertEquals(-1L, descriptions.get(Params.SEED).getLowerBoundLong());
    }

    @Test
    public void everyRegisteredDefaultLiesWithinItsRegisteredRange() {
        ParamDescriptions descriptions = ParamDescriptions.getInstance();
        List<String> outside = new ArrayList<>();
        int checked = 0;

        for (String name : new TreeSet<>(descriptions.getNames())) {
            ParamDescription description = descriptions.get(name);
            Object value = description.getDefaultValue();

            if (value instanceof Integer whole) {
                checked++;

                if (whole < description.getLowerBoundInt() || whole > description.getUpperBoundInt()) {
                    outside.add(name + " = " + whole + ", range " + description.getLowerBoundInt() + " to "
                                + description.getUpperBoundInt());
                }
            } else if (value instanceof Long whole) {
                checked++;

                if (whole < description.getLowerBoundLong() || whole > description.getUpperBoundLong()) {
                    outside.add(name + " = " + whole + ", range " + description.getLowerBoundLong() + " to "
                                + description.getUpperBoundLong());
                }
            } else if (value instanceof Double decimal) {
                checked++;

                if (decimal < description.getLowerBoundDouble() || decimal > description.getUpperBoundDouble()) {
                    outside.add(name + " = " + decimal + ", range " + description.getLowerBoundDouble() + " to "
                                + description.getUpperBoundDouble());
                }
            }
        }

        assertTrue("No numeric parameters were found to check.", checked > 100);
        assertTrue("Defaults outside their registered range: " + outside, outside.isEmpty());
    }
}
