package com.zez.app.games.trianglechain;

import org.junit.Test;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.*;

public class TriangleChainBoardConfigTest {

    @Test
    public void standardAndCompactTopologiesMatchExpectedCounts() {
        TriangleChainBoardConfig.Topology std =
                TriangleChainBoardConfig.getTopology(TriangleChainBoardConfig.BOARD_STANDARD_61);
        assertEquals(61, std.pegs.size());
        assertEquals(96, std.triangles.size());

        TriangleChainBoardConfig.Topology cmp =
                TriangleChainBoardConfig.getTopology(TriangleChainBoardConfig.BOARD_COMPACT_37);
        assertEquals(37, cmp.pegs.size());
        assertEquals(54, cmp.triangles.size());
    }

    @Test
    public void validTargetsExcludeAlreadyCoveredBands() {
        TriangleChainBoardConfig.Topology cmp =
                TriangleChainBoardConfig.getTopology(TriangleChainBoardConfig.BOARD_COMPACT_37);
        TriangleChainBoardConfig.Band band = cmp.validBands.values().iterator().next();
        Set<Integer> initialTargets = cmp.findValidTargetsForPeg(band.startPegId, Collections.emptySet());
        assertTrue(initialTargets.contains(band.endPegId));

        Set<Integer> covered = new HashSet<>();
        for (int eId : band.edgeIds) covered.add(eId);
        Set<Integer> afterTargets = cmp.findValidTargetsForPeg(band.startPegId, covered);
        assertFalse(afterTargets.contains(band.endPegId));
    }
}
