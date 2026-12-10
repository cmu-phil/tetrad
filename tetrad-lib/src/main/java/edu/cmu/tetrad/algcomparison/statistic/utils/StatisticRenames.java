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

package edu.cmu.tetrad.algcomparison.statistic.utils;

import java.util.Map;

/**
 * Old statistic abbreviations and the abbreviations that replaced them.
 *
 * <p>Statistics are stored by abbreviation in several places (the Stats List box stores the user's choice of
 * statistics that way), so a statistic whose abbreviation changes would silently drop out of a saved session unless
 * the old abbreviation can still be resolved. Every abbreviation that has been retired is listed here with its
 * replacement. An old abbreviation maps straight to the current one, never to another retired one.
 *
 * <p>The PAG and MAG statistics were renamed together in December 2026 to one pattern, Subject-Property-Measure in
 * plain words (for example "Bidir-LatentTrek-N"), and most of the entries date from then. Where two statistic
 * classes compute the same number they now carry the same abbreviation, so two old abbreviations can map to one new
 * one.
 *
 * @author josephramsey
 */
public final class StatisticRenames {

    /**
     * Retired abbreviation to current abbreviation.
     */
    public static final Map<String, String> RENAMED = Map.ofEntries(
            Map.entry("CAFNB", "Adj-CommonAncestor-NotBidir-N"),
            Map.entry("#CoveringAdj", "Adj-Covering-N"),
            Map.entry("NumGenuineAdj", "Adj-Genuine-N"),
            Map.entry("LCAFNB", "Adj-LatentAncestor-NotBidir-N"),
            Map.entry("PAP", "Adj-Prec-PAG"),
            Map.entry("PAR", "Adj-Rec-PAG"),
            Map.entry("Ancestor-F1", "Anc-F1"),
            Map.entry("AncP", "AncProper-Prec"),
            Map.entry("AncR", "AncProper-Rec"),
            Map.entry("DFNA", "Arrow-FN-DAG"),
            Map.entry("DFPA", "Arrow-FP-DAG"),
            Map.entry("*->-Prec", "Arrow-Prec-DAG"),
            Map.entry("*->-Rec", "Arrow-Rec-DAG"),
            Map.entry("DTPA", "Arrow-TP-DAG"),
            Map.entry("CATPB", "Bidir-CommonAncestor-N"),
            Map.entry("BFP", "Bidir-FP-PAG"),
            Map.entry("BID", "Bidir-Frac"),
            Map.entry("#X<~~L~~>Y,adj(X,Y),X<->Y", "Bidir-LatentAncestor-N"),
            Map.entry("LCATPB", "Bidir-LatentAncestor-N"),
            Map.entry("#X<->Y,X<-L->Y", "Bidir-LatentParent-N"),
            Map.entry("<-> Correct", "Bidir-LatentParent-N"),
            Map.entry("<->-LatCCPrec", "Bidir-LatentTrek-Frac"),
            Map.entry("#X<->Y,X<~~L~~>Y", "Bidir-LatentTrek-N"),
            Map.entry("<->-LatPrec", "Bidir-LatentTrekUncovered-Frac"),
            Map.entry("#X<->Y,X<~~MnotL~~>Y", "Bidir-MeasuredAncestorOnly-N"),
            Map.entry("#X<-M->Y,adj(X,Y),X<->Y", "Bidir-MeasuredAncestorOnly-N"),
            Map.entry("#X<->Y", "Bidir-N"),
            Map.entry("#X<->Y (E)", "Bidir-N"),
            Map.entry("BIDT", "Bidir-N-Ref"),
            Map.entry("#X<->Y (T)", "Bidir-N-True"),
            Map.entry("#<->,!Anc!Rev", "Bidir-NeitherAncestor-N"),
            Map.entry("CAFPB", "Bidir-NoCommonAncestor-N"),
            Map.entry("LCAFPB", "Bidir-NoLatentAncestor-N"),
            Map.entry("BP", "Bidir-Prec-PAG"),
            Map.entry("PBR", "Bidir-Rec-PAG"),
            Map.entry("BTP", "Bidir-TP-PAG"),
            Map.entry("CPDAG", "CPDAG-Legal"),
            Map.entry("F1Circle", "Circle-F1"),
            Map.entry("CP", "Circle-Prec"),
            Map.entry("CR", "Circle-Rec"),
            Map.entry("#CE", "Compatible-N"),
            Map.entry("#CDDA", "DefDirect-Ancestor-N"),
            Map.entry("#CDDEA", "DefDirect-Compatible-Ancestor-N"),
            Map.entry("#X->Y-Colored-DD", "DefDirect-N"),
            Map.entry("#IDDA", "DefDirect-NotAncestor-N"),
            Map.entry("#X->Y-Anc", "Directed-Ancestor-N"),
            Map.entry("#CompDConf", "Directed-Compatible-LatentAncestor-N"),
            Map.entry("#X->Y-Anc-Direct", "Directed-DirectCause-N"),
            Map.entry("#X-->Y", "Directed-N"),
            Map.entry("#X->Y-Shouldbe-o->", "Directed-NeitherAncestor-Latent-N"),
            Map.entry("#X->Y-Shouldbe-<->", "Directed-NeitherAncestor-Measured-N"),
            Map.entry("#X->Y,!Anc!Rev", "Directed-NeitherAncestor-N"),
            Map.entry("#CompDNA", "Directed-NotAncestor-NoLatentAncestor-N"),
            Map.entry("#X->Y-Rev", "Directed-Reversed-N"),
            Map.entry("#X->Y-Colored-PL", "Invisible-N"),
            Map.entry("ImpliesMag", "MAG-Legal"),
            Map.entry("MaximalMag", "MAG-Maximal"),
            Map.entry("MagCgScore", "MAG-Score-CG"),
            Map.entry("MagDgScore", "MAG-Score-DG"),
            Map.entry("MagSemScore", "MAG-Score-SEM"),
            Map.entry("#Xo-oY", "Nondirected-N"),
            Map.entry("PAG", "PAG-Legal"),
            Map.entry("Maximal", "PAG-Maximal"),
            Map.entry("NoAlmostCyclic", "PAG-NoAlmostCycles"),
            Map.entry("NoCyclicPaths", "PAG-NoCycles"),
            Map.entry("#Xo->Y", "PartOriented-N"),
            Map.entry("#CPDA", "PossDirect-Ancestor-N"),
            Map.entry("#CPDEA", "PossDirect-Compatible-Ancestor-N"),
            Map.entry("#CPDENA", "PossDirect-Compatible-NotAncestor-N"),
            Map.entry("#X->Y-Colored-PD", "PossDirect-N"),
            Map.entry("#IPDA", "PossDirect-NotAncestor-N"),
            Map.entry("DFNT", "Tail-FN-DAG"),
            Map.entry("DFPT", "Tail-FP-DAG"),
            Map.entry("-->-Prec", "Tail-Prec-DAG"),
            Map.entry("--*-Rec", "Tail-Rec-DAG"),
            Map.entry("DTPT", "Tail-TP-DAG"),
            Map.entry("#X---Y", "Undirected-N"),
            Map.entry("#CVNA", "Visible-Compatible-NotAncestor-N"),
            Map.entry("#Vis", "Visible-N"),
            Map.entry("#X->Y-Colored-NL", "Visible-N"),
            Map.entry("#X->Y visible (T)", "Visible-N-True"),
            Map.entry("#CorrectVis", "Visible-NoLatentParent-N"),
            Map.entry("#IVA", "Visible-NotAncestor-N")
    );

    private StatisticRenames() {
    }

    /**
     * Returns the current abbreviation for the given one.
     *
     * @param abbreviation an abbreviation, current or retired.
     * @return the abbreviation that replaced it if it was retired, otherwise the abbreviation itself.
     */
    public static String current(String abbreviation) {
        return RENAMED.getOrDefault(abbreviation, abbreviation);
    }
}
