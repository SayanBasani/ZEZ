import React, { useEffect, useRef } from "react";
import { RotateCcw, X, Flag } from "lucide-react";

export default function TicTacToeModal({
  game,
  user,
  onMove,
  onRematch,
  onEnd,
  onClose,
  onGameUpdate,
}) {
  const versionRef = useRef(0);
  versionRef.current = game?.version || 0;

  useEffect(() => {
    if (!game?.id || game.status === "ended") return;
    const gameId = game.id;
    const ctrl = new AbortController();

    (async () => {
      while (!ctrl.signal.aborted) {
        try {
          const res = await fetch(
            `/api/chat/game/${encodeURIComponent(gameId)}/events?sinceVersion=${versionRef.current}`,
            { credentials: "include", signal: ctrl.signal }
          );
          if (!res.ok) {
            await new Promise((r) => setTimeout(r, 2000));
            continue;
          }
          const data = await res.json().catch(() => ({}));
          if (data?.game) {
            onGameUpdate?.(data.game);
            if (data.game.status === "ended") break;
          }
        } catch {
          if (ctrl.signal.aborted) break;
          await new Promise((r) => setTimeout(r, 2000));
        }
      }
    })();

    return () => ctrl.abort();
  }, [game?.id, game?.status, onGameUpdate]);

  if (!game) return null;

  const isMyTurn = user && String(game.currentTurn) === String(user.id);
  const board = Array.isArray(game.board) ? game.board : ["", "", "", "", "", "", "", "", ""];
  const winSet = new Set(Array.isArray(game.winningLine) ? game.winningLine : []);
  const canClick =
    (game.status === "waiting" || game.status === "playing") &&
    (isMyTurn || String(game.hostId) === String(game.guestId));

  let statusText = isMyTurn ? "Your turn" : "Waiting for opponent's move…";
  if (game.status === "won") {
    const iWon = user && String(game.winnerId) === String(user.id);
    const winnerName = String(game.winnerId) === String(game.hostId) ? game.hostName : game.guestName;
    statusText = iWon ? "You won this round!" : `${winnerName || "Opponent"} won!`;
  } else if (game.status === "draw") {
    statusText = "Draw round!";
  } else if (game.status === "ended") {
    statusText = "Match ended";
  }

  return (
    <div className="fixed inset-0 z-50 bg-black/70 backdrop-blur-sm flex items-center justify-center p-4">
      <div className="w-full max-w-sm rounded-2xl bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-800 shadow-2xl overflow-hidden">
        <div className="px-5 py-4 border-b border-slate-200 dark:border-slate-800 flex items-center justify-between">
          <div>
            <h2 className="text-base font-semibold text-slate-900 dark:text-white">Tic Tac Toe</h2>
            <p className="text-[11px] text-slate-500 dark:text-slate-400">
              Round {game.roundNumber || 1} • {game.lifecycleState || game.status}
            </p>
          </div>
          <button
            type="button"
            onClick={onClose}
            className="p-1.5 rounded-lg text-slate-500 hover:text-slate-900 dark:text-slate-400 dark:hover:text-white hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        <div className="p-5 space-y-4">
          <div className="grid grid-cols-3 gap-2 text-center">
            <div className="rounded-xl bg-slate-50 dark:bg-slate-950/70 border border-slate-200 dark:border-slate-800 p-2">
              <div className="text-[11px] text-emerald-600 dark:text-emerald-400 truncate">{game.hostName || "Host"} (X)</div>
              <div className="text-lg font-semibold text-slate-900 dark:text-white">{game.hostScore || 0}</div>
            </div>
            <div className="rounded-xl bg-slate-50 dark:bg-slate-950/70 border border-slate-200 dark:border-slate-800 p-2">
              <div className="text-[11px] text-slate-500 dark:text-slate-400">Draws</div>
              <div className="text-lg font-semibold text-slate-900 dark:text-white">{game.drawsCount || 0}</div>
            </div>
            <div className="rounded-xl bg-slate-50 dark:bg-slate-950/70 border border-slate-200 dark:border-slate-800 p-2">
              <div className="text-[11px] text-sky-600 dark:text-sky-400 truncate">{game.guestName || "Guest"} (O)</div>
              <div className="text-lg font-semibold text-slate-900 dark:text-white">{game.guestScore || 0}</div>
            </div>
          </div>

          <div className="text-center text-xs font-medium text-emerald-700 dark:text-emerald-300 bg-emerald-500/10 border border-emerald-500/20 rounded-xl py-2">
            {statusText}
          </div>

          <div className="grid grid-cols-3 gap-2.5 max-w-[270px] mx-auto">
            {board.slice(0, 9).map((mark, i) => {
              const isWin = winSet.has(i);
              return (
                <button
                  key={i}
                  type="button"
                  disabled={!canClick || Boolean(mark)}
                  onClick={() => onMove(game.id, i)}
                  className={`aspect-square rounded-2xl text-3xl font-bold flex items-center justify-center border transition cursor-pointer disabled:cursor-default ${
                    isWin
                      ? "bg-emerald-500/25 border-emerald-400 shadow-lg"
                      : "bg-slate-50 dark:bg-slate-950/80 border-slate-200 dark:border-slate-800 hover:border-emerald-500/60"
                  } ${mark === "X" ? "text-emerald-500 dark:text-emerald-400" : mark === "O" ? "text-sky-500 dark:text-sky-400" : "text-transparent"}`}
                >
                  {mark || "·"}
                </button>
              );
            })}
          </div>

          <div className="flex items-center justify-between gap-2 pt-2">
            <button
              type="button"
              onClick={onEnd}
              className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-xl text-xs font-medium text-rose-400 bg-rose-500/10 hover:bg-rose-500/20 border border-rose-500/20 transition cursor-pointer"
            >
              <Flag className="w-3.5 h-3.5" />
              End Match
            </button>
            {(game.status === "won" || game.status === "draw") && (
              <button
                type="button"
                onClick={onRematch}
                className="inline-flex items-center gap-1.5 px-4 py-2 rounded-xl text-xs font-medium bg-emerald-600 hover:bg-emerald-500 text-white transition cursor-pointer"
              >
                <RotateCcw className="w-3.5 h-3.5" />
                Rematch
              </button>
            )}
          </div>
        </div>
      </div>
    </div>
  );
}
