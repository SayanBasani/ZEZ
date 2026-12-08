package com.zez.app.games.snakesladders;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Coordinates authoritative session snapshots, stale-version rejection,
 * actionId deduplication, and sequential move-animation queuing for Snakes & Ladders.
 * Keeps animation state deterministic and prevents premature teleportation or rollback.
 */
public class SnakesLaddersAnimationController {

    public interface Listener {
        void onStartMoveAnimation(SnakesLaddersModels.SessionState sessionSnapshot, SnakesLaddersModels.MoveRecord move);
        void onApplyImmediateState(SnakesLaddersModels.SessionState sessionSnapshot);
    }

    public static final class QueuedMove {
        public final SnakesLaddersModels.SessionState session;
        public final SnakesLaddersModels.MoveRecord move;

        public QueuedMove(SnakesLaddersModels.SessionState session, SnakesLaddersModels.MoveRecord move) {
            this.session = session;
            this.move = move;
        }
    }

    private final Listener listener;
    private final Set<String> handledActionIds = new HashSet<>();
    private final Deque<QueuedMove> pendingQueue = new ArrayDeque<>();

    private SnakesLaddersModels.SessionState latestSession;
    private int currentVersion = 0;
    private boolean isAnimating = false;

    public SnakesLaddersAnimationController(Listener listener) {
        this.listener = listener;
    }

    public int getCurrentVersion() {
        return currentVersion;
    }

    public boolean isAnimating() {
        return isAnimating;
    }

    public int getPendingQueueSize() {
        return pendingQueue.size();
    }

    public SnakesLaddersModels.SessionState getLatestSession() {
        return latestSession;
    }

    public boolean hasHandledAction(String actionId) {
        return actionId != null && handledActionIds.contains(actionId);
    }

    /**
     * Reconciles an incoming server session snapshot.
     * Rejects stale versions, deduplicates moves by actionId, and queues overlapping animations.
     *
     * @return true if the snapshot was accepted; false if stale/null.
     */
    public boolean onSessionSnapshot(SnakesLaddersModels.SessionState session, boolean allowAnimate) {
        if (session == null) return false;
        if (session.stateVersion < currentVersion) {
            return false;
        }
        if (session.stateVersion == currentVersion && latestSession != null && !allowAnimate) {
            // Even at equal version, allow non-regressive status/presence refresh only when idle
            latestSession = session;
            if (!isAnimating && pendingQueue.isEmpty() && listener != null) {
                listener.onApplyImmediateState(session);
            }
            return true;
        }

        currentVersion = Math.max(currentVersion, session.stateVersion);
        latestSession = session;

        SnakesLaddersModels.MoveRecord move = session.lastMove;
        boolean isNewMove = allowAnimate
                && move != null
                && move.actionId != null
                && !handledActionIds.contains(move.actionId);

        if (isNewMove) {
            handledActionIds.add(move.actionId);
            if (isAnimating) {
                pendingQueue.addLast(new QueuedMove(session, move));
                return true;
            }
            isAnimating = true;
            if (listener != null) {
                listener.onStartMoveAnimation(session, move);
            }
            return true;
        }

        if (move != null && move.actionId != null && !allowAnimate) {
            handledActionIds.add(move.actionId);
        }

        if (isAnimating || !pendingQueue.isEmpty()) {
            // Do not cancel or snap board state while an animation is actively playing
            return true;
        }

        if (listener != null) {
            listener.onApplyImmediateState(session);
        }
        return true;
    }

    /**
     * Must be called when the currently playing move animation finishes naturally.
     * Starts the next queued move if present, or commits the latest synchronized state.
     */
    public void onAnimationCompleted() {
        if (!pendingQueue.isEmpty()) {
            QueuedMove next = pendingQueue.pollFirst();
            if (next != null) {
                isAnimating = true;
                if (listener != null) {
                    listener.onStartMoveAnimation(next.session, next.move);
                }
                return;
            }
        }
        isAnimating = false;
        if (latestSession != null && listener != null) {
            listener.onApplyImmediateState(latestSession);
        }
    }

    /**
     * Releases animation lock and drops pending queued animations (e.g., on Activity destroy/reconnect reset).
     */
    public void resetAnimations() {
        pendingQueue.clear();
        isAnimating = false;
    }

    /**
     * Full reset used for local Bot replay so a fresh match starting at stateVersion=1 is accepted.
     */
    public void resetAll() {
        pendingQueue.clear();
        handledActionIds.clear();
        latestSession = null;
        currentVersion = 0;
        isAnimating = false;
    }

    /**
     * Computes the exact step-by-step cell sequence for a move, plus any special transition endpoint.
     */
    public static List<Integer> buildVisualStepSequence(SnakesLaddersModels.MoveRecord move) {
        if (move == null || move.overshot) {
            return new ArrayList<>();
        }
        return SnakesLaddersCoordinates.buildStepPath(move.previousPosition, move.normalDestination);
    }
}
