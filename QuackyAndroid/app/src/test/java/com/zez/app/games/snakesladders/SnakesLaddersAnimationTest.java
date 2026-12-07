package com.zez.app.games.snakesladders;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class SnakesLaddersAnimationTest {

    private static SnakesLaddersModels.SessionState makeSession(
            int stateVersion, String status, String turnPlayerId,
            int p1Pos, int p2Pos, SnakesLaddersModels.MoveRecord lastMove, String winnerId) {
        SnakesLaddersModels.SessionState s = new SnakesLaddersModels.SessionState();
        s.id = "game-1";
        s.stateVersion = stateVersion;
        s.status = status;
        s.currentTurnPlayerId = turnPlayerId;
        s.winnerId = winnerId;

        SnakesLaddersModels.PlayerState p1 = new SnakesLaddersModels.PlayerState();
        p1.userId = "p1";
        p1.name = "Alice";
        p1.seatIndex = 0;
        p1.currentPosition = p1Pos;

        SnakesLaddersModels.PlayerState p2 = new SnakesLaddersModels.PlayerState();
        p2.userId = "p2";
        p2.name = "Bob";
        p2.seatIndex = 1;
        p2.currentPosition = p2Pos;

        s.players.add(p1);
        s.players.add(p2);
        s.lastMove = lastMove;
        return s;
    }

    private static SnakesLaddersModels.MoveRecord makeMove(
            String actionId, String playerId, int dice, int prevPos, int normDest, int finalPos,
            String specialType, boolean overshot) {
        SnakesLaddersModels.MoveRecord m = new SnakesLaddersModels.MoveRecord();
        m.actionId = actionId;
        m.playerId = playerId;
        m.diceValue = dice;
        m.previousPosition = prevPos;
        m.normalDestination = normDest;
        m.finalPosition = finalPos;
        m.specialMoveType = specialType;
        m.overshot = overshot;
        return m;
    }

    @Test
    public void deterministicRolls_1_2_5_6_produceExactCellSteps() {
        assertEquals(Collections.singletonList(1),
                SnakesLaddersAnimationController.buildVisualStepSequence(
                        makeMove("a1", "p1", 1, 0, 1, 1, "NONE", false)));
        assertEquals(Arrays.asList(2, 3),
                SnakesLaddersAnimationController.buildVisualStepSequence(
                        makeMove("a2", "p1", 2, 1, 3, 3, "NONE", false)));
        assertEquals(Arrays.asList(4, 5, 6, 7, 8),
                SnakesLaddersAnimationController.buildVisualStepSequence(
                        makeMove("a5", "p1", 5, 3, 8, 8, "NONE", false)));
        assertEquals(Arrays.asList(9, 10, 11, 12, 13, 14),
                SnakesLaddersAnimationController.buildVisualStepSequence(
                        makeMove("a6", "p1", 6, 8, 14, 14, "NONE", false)));
    }

    @Test
    public void snakeAndLadderTransitions_stepToTriggerSquareThenTransition() {
        SnakesLaddersModels.MoveRecord ladderMove = makeMove("l1", "p1", 4, 0, 4, 14, "LADDER", false);
        assertEquals(Arrays.asList(1, 2, 3, 4), SnakesLaddersAnimationController.buildVisualStepSequence(ladderMove));
        assertEquals(14, ladderMove.finalPosition);

        SnakesLaddersModels.MoveRecord snakeMove = makeMove("s1", "p2", 2, 15, 17, 7, "SNAKE", false);
        assertEquals(Arrays.asList(16, 17), SnakesLaddersAnimationController.buildVisualStepSequence(snakeMove));
        assertEquals(7, snakeMove.finalPosition);
    }

    @Test
    public void localAndRemoteMoves_neverTeleportThenRollback_andDeduplicateEvents() {
        List<String> events = new ArrayList<>();
        SnakesLaddersAnimationController ctrl = new SnakesLaddersAnimationController(new SnakesLaddersAnimationController.Listener() {
            @Override
            public void onStartMoveAnimation(SnakesLaddersModels.SessionState sessionSnapshot, SnakesLaddersModels.MoveRecord move) {
                events.add("ANIM:" + move.actionId + ":" + move.previousPosition + "->" + move.finalPosition);
            }

            @Override
            public void onApplyImmediateState(SnakesLaddersModels.SessionState sessionSnapshot) {
                events.add("IMMEDIATE:v" + sessionSnapshot.stateVersion);
            }
        });

        // Initial load
        ctrl.onSessionSnapshot(makeSession(1, "ACTIVE", "p1", 0, 0, null, null), false);
        assertEquals(Collections.singletonList("IMMEDIATE:v1"), events);

        // Local player rolls 5; poll also delivers same version without animation while animating
        SnakesLaddersModels.MoveRecord localMove = makeMove("act-1", "p1", 5, 0, 5, 5, "NONE", false);
        SnakesLaddersModels.SessionState v2 = makeSession(2, "ACTIVE", "p2", 5, 0, localMove, null);
        assertTrue(ctrl.onSessionSnapshot(v2, true));
        assertTrue(ctrl.isAnimating());
        // Simulated concurrent poll/refresh during dice/token animation: MUST NOT snap board immediately
        assertTrue(ctrl.onSessionSnapshot(v2, false));
        // Duplicate animated event with same actionId MUST NOT trigger second animation
        assertTrue(ctrl.onSessionSnapshot(v2, true));
        assertEquals(Arrays.asList("IMMEDIATE:v1", "ANIM:act-1:0->5"), events);

        ctrl.onAnimationCompleted();
        assertFalse(ctrl.isAnimating());
        assertEquals(Arrays.asList("IMMEDIATE:v1", "ANIM:act-1:0->5", "IMMEDIATE:v2"), events);

        // Remote player rolls 6
        SnakesLaddersModels.MoveRecord remoteMove = makeMove("act-2", "p2", 6, 0, 6, 6, "NONE", false);
        SnakesLaddersModels.SessionState v3 = makeSession(3, "ACTIVE", "p2", 5, 6, remoteMove, null);
        assertTrue(ctrl.onSessionSnapshot(v3, true));
        assertEquals("ANIM:act-2:0->6", events.get(events.size() - 1));
        ctrl.onAnimationCompleted();
        assertEquals("IMMEDIATE:v3", events.get(events.size() - 1));
    }

    @Test
    public void rapidSuccessiveEvents_queueSequentially_andDelayedStaleEventsRejected() {
        List<String> events = new ArrayList<>();
        SnakesLaddersAnimationController ctrl = new SnakesLaddersAnimationController(new SnakesLaddersAnimationController.Listener() {
            @Override
            public void onStartMoveAnimation(SnakesLaddersModels.SessionState sessionSnapshot, SnakesLaddersModels.MoveRecord move) {
                events.add("ANIM:" + move.actionId);
            }

            @Override
            public void onApplyImmediateState(SnakesLaddersModels.SessionState sessionSnapshot) {
                events.add("IMMEDIATE:v" + sessionSnapshot.stateVersion);
            }
        });

        SnakesLaddersModels.MoveRecord m1 = makeMove("m1", "p1", 6, 0, 6, 6, "NONE", false);
        SnakesLaddersModels.MoveRecord m2 = makeMove("m2", "p1", 5, 6, 11, 11, "NONE", false);
        ctrl.onSessionSnapshot(makeSession(2, "ACTIVE", "p1", 6, 0, m1, null), true);
        ctrl.onSessionSnapshot(makeSession(3, "ACTIVE", "p2", 11, 0, m2, null), true);

        // Delayed stale v2 event arrives after v3 was accepted: MUST be rejected
        assertFalse(ctrl.onSessionSnapshot(makeSession(2, "ACTIVE", "p1", 6, 0, m1, null), true));
        assertEquals(1, ctrl.getPendingQueueSize());
        assertEquals(Collections.singletonList("ANIM:m1"), events);

        ctrl.onAnimationCompleted();
        assertTrue(ctrl.isAnimating());
        assertEquals(0, ctrl.getPendingQueueSize());
        assertEquals(Arrays.asList("ANIM:m1", "ANIM:m2"), events);

        ctrl.onAnimationCompleted();
        assertFalse(ctrl.isAnimating());
        assertEquals(Arrays.asList("ANIM:m1", "ANIM:m2", "IMMEDIATE:v3"), events);
    }

    @Test
    public void screenRedrawPreservesVersion_lifecycleResetClearsLock_andCompletionCommitsWinner() {
        List<String> completedWinners = new ArrayList<>();
        SnakesLaddersAnimationController ctrl = new SnakesLaddersAnimationController(new SnakesLaddersAnimationController.Listener() {
            @Override
            public void onStartMoveAnimation(SnakesLaddersModels.SessionState sessionSnapshot, SnakesLaddersModels.MoveRecord move) {
                // Animation started
            }

            @Override
            public void onApplyImmediateState(SnakesLaddersModels.SessionState sessionSnapshot) {
                if ("FINISHED".equals(sessionSnapshot.status)) {
                    completedWinners.add(sessionSnapshot.winnerId);
                }
            }
        });

        SnakesLaddersModels.MoveRecord winMove = makeMove("win-1", "p1", 3, 97, 100, 100, "NONE", false);
        SnakesLaddersModels.SessionState winSession = makeSession(10, "FINISHED", "p1", 100, 88, winMove, "p1");
        ctrl.onSessionSnapshot(winSession, true);
        assertTrue(ctrl.isAnimating());
        assertEquals(10, ctrl.getCurrentVersion());
        assertTrue(completedWinners.isEmpty());

        ctrl.onAnimationCompleted();
        assertFalse(ctrl.isAnimating());
        assertNotNull(ctrl.getLatestSession());
        assertEquals(Collections.singletonList("p1"), completedWinners);

        // Lifecycle interruption during a new animation resets lock cleanly
        ctrl.onSessionSnapshot(makeSession(11, "ACTIVE", "p2", 100, 90,
                makeMove("m11", "p2", 2, 88, 90, 90, "NONE", false), null), true);
        assertTrue(ctrl.isAnimating());
        ctrl.resetAnimations();
        assertFalse(ctrl.isAnimating());
        assertEquals(0, ctrl.getPendingQueueSize());
    }
}
