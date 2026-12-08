package com.zez.app.games.trianglechain;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.*;

public class TriangleChainTokenTrayViewTest {

    @Test
    public void player1Tray_depletesFromRightApexInward() {
        // 21 remaining -> all slots 0..20 filled
        for (int i = 0; i < TriangleChainTokenTrayView.TOTAL_TOKENS; i++) {
            assertTrue(TriangleChainTokenTrayView.isSlotFilled(i, 21, true));
        }
        // 18 remaining (3 consumed) -> slots 20, 19, 18 empty; 0..17 filled
        assertFalse(TriangleChainTokenTrayView.isSlotFilled(20, 18, true));
        assertFalse(TriangleChainTokenTrayView.isSlotFilled(19, 18, true));
        assertFalse(TriangleChainTokenTrayView.isSlotFilled(18, 18, true));
        assertTrue(TriangleChainTokenTrayView.isSlotFilled(17, 18, true));

        assertEquals(20, TriangleChainTokenTrayView.getConsumedSlotIndex(21, 0, true));
        assertEquals(19, TriangleChainTokenTrayView.getConsumedSlotIndex(21, 1, true));
        assertEquals(18, TriangleChainTokenTrayView.getConsumedSlotIndex(21, 2, true));
    }

    @Test
    public void player2Tray_depletesFromLeftApexInward() {
        // 21 remaining -> all slots 0..20 filled
        for (int i = 0; i < TriangleChainTokenTrayView.TOTAL_TOKENS; i++) {
            assertTrue(TriangleChainTokenTrayView.isSlotFilled(i, 21, false));
        }
        // 18 remaining (3 consumed) -> left-apex slots 0, 1, 2 empty; 3..20 filled
        assertFalse(TriangleChainTokenTrayView.isSlotFilled(0, 18, false));
        assertFalse(TriangleChainTokenTrayView.isSlotFilled(1, 18, false));
        assertFalse(TriangleChainTokenTrayView.isSlotFilled(2, 18, false));
        assertTrue(TriangleChainTokenTrayView.isSlotFilled(3, 18, false));
        assertTrue(TriangleChainTokenTrayView.isSlotFilled(20, 18, false));

        assertEquals(0, TriangleChainTokenTrayView.getConsumedSlotIndex(21, 0, false));
        assertEquals(1, TriangleChainTokenTrayView.getConsumedSlotIndex(21, 1, false));
        assertEquals(2, TriangleChainTokenTrayView.getConsumedSlotIndex(21, 2, false));
    }

    @Test
    public void fullDepletion_coversAll21SlotsUniquelyForBothPlayers() {
        Set<Integer> p1Seen = new HashSet<>();
        Set<Integer> p2Seen = new HashSet<>();
        for (int rem = 21; rem >= 1; rem--) {
            p1Seen.add(TriangleChainTokenTrayView.getConsumedSlotIndex(rem, 0, true));
            p2Seen.add(TriangleChainTokenTrayView.getConsumedSlotIndex(rem, 0, false));
        }
        assertEquals(21, p1Seen.size());
        assertEquals(21, p2Seen.size());
        for (int i = 0; i < 21; i++) {
            assertFalse(TriangleChainTokenTrayView.isSlotFilled(i, 0, true));
            assertFalse(TriangleChainTokenTrayView.isSlotFilled(i, 0, false));
        }
    }
}
