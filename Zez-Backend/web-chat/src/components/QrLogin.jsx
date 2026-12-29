import React, { useEffect, useState, useCallback, useRef } from "react";
import { RefreshCw, ShieldCheck, Smartphone, Loader2, Copy, Check, KeyRound, Sun, Moon } from "lucide-react";
import { apiFetch } from "../lib/api.js";

export default function QrLogin({ onAuthenticated, onToast, theme = "dark", onToggleTheme }) {
  const [qrSvg, setQrSvg] = useState("");
  const [qrPayload, setQrPayload] = useState("");
  const [status, setStatus] = useState("creating");
  const [error, setError] = useState("");
  const [secondsLeft, setSecondsLeft] = useState(0);
  const [showManual, setShowManual] = useState(false);
  const [copied, setCopied] = useState(false);

  const pollRef = useRef(null);
  const timerRef = useRef(null);
  const challengeRef = useRef(null);

  const stopLoops = () => {
    if (pollRef.current) clearInterval(pollRef.current);
    if (timerRef.current) clearInterval(timerRef.current);
    pollRef.current = null;
    timerRef.current = null;
  };

  const createChallenge = useCallback(async () => {
    stopLoops();
    setStatus("creating");
    setError("");
    setQrSvg("");
    setQrPayload("");
    try {
      const { res, data } = await apiFetch("/api/chat/web/qr/create", { method: "POST" });
      if (!res.ok || !data?.qrPayload) {
        throw new Error(data?.error || `HTTP ${res.status}`);
      }
      const challenge = {
        challengeId: data.challengeId,
        pollToken: data.pollToken,
        qrPayload: data.qrPayload,
        expiresAtMs: data.expiresAt ? new Date(data.expiresAt).getTime() : Date.now() + 60_000,
      };
      challengeRef.current = challenge;
      setQrPayload(data.qrPayload);

      const renderQr = () => {
        if (window.QuackyQR && typeof window.QuackyQR.toSvg === "function") {
          setQrSvg(window.QuackyQR.toSvg(data.qrPayload, { quiet: 3 }));
          return true;
        }
        return false;
      };
      if (!renderQr()) {
        setTimeout(renderQr, 350);
      }

      setSecondsLeft(Math.max(1, Math.ceil((challenge.expiresAtMs - Date.now()) / 1000)));
      setStatus("pending");

      timerRef.current = setInterval(() => {
        const left = Math.max(0, Math.ceil((challenge.expiresAtMs - Date.now()) / 1000));
        setSecondsLeft(left);
        if (left <= 0) {
          stopLoops();
          createChallenge();
        }
      }, 1000);

      pollRef.current = setInterval(async () => {
        const cur = challengeRef.current;
        if (!cur) return;
        try {
          const poll = await apiFetch(`/api/chat/web/qr/${encodeURIComponent(cur.challengeId)}/status`, {
            headers: { "X-Poll-Token": cur.pollToken },
          });
          if (!poll.res.ok) return;
          if (poll.data?.status === "authenticated" && poll.data?.user) {
            stopLoops();
            onAuthenticated(poll.data.user, poll.data.session || null);
          } else if (poll.data?.status === "expired" || poll.data?.status === "consumed") {
            stopLoops();
            createChallenge();
          }
        } catch {
          // transient retry
        }
      }, 2000);
    } catch (err) {
      setStatus("error");
      setError(err.message || "Unable to generate QR code. Tap Refresh QR.");
    }
  }, [onAuthenticated]);

  useEffect(() => {
    createChallenge();
    return stopLoops;
  }, [createChallenge]);

  const handleCopy = async () => {
    if (!qrPayload) return;
    try {
      await navigator.clipboard.writeText(qrPayload);
      setCopied(true);
      onToast?.("Pairing code copied");
      setTimeout(() => setCopied(false), 1800);
    } catch {
      onToast?.("Copy failed");
    }
  };

  return (
    <div className="min-h-screen bg-slate-50 dark:bg-slate-950 flex items-center justify-center p-2.5 sm:p-4 relative">
      {onToggleTheme && (
        <button
          type="button"
          onClick={onToggleTheme}
          title={theme === "dark" ? "Switch to Light Mode" : "Switch to Dark Mode"}
          className="fixed top-3.5 right-3.5 z-20 p-2 rounded-xl bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-800 text-slate-600 dark:text-slate-300 hover:text-slate-900 dark:hover:text-white shadow-sm cursor-pointer transition"
        >
          {theme === "dark" ? <Sun className="w-4 h-4" /> : <Moon className="w-4 h-4" />}
        </button>
      )}
      <div className="w-full max-w-4xl rounded-2xl bg-white dark:bg-slate-900/90 border border-slate-200 dark:border-slate-800 shadow-2xl overflow-hidden grid md:grid-cols-[1.15fr_0.85fr]">
        <div className="p-4 sm:p-7 md:p-10 flex flex-col justify-between">
          <div>
            <div className="inline-flex items-center gap-1.5 rounded-full bg-emerald-500/10 border border-emerald-500/20 px-2.5 py-1 text-[11px] sm:text-xs font-medium text-emerald-700 dark:text-emerald-300">
              <ShieldCheck className="w-3.5 h-3.5 shrink-0" />
              <span>HttpOnly session • Zero localStorage tokens</span>
            </div>
            <h1 className="mt-3 sm:mt-5 text-xl sm:text-2xl md:text-3xl font-semibold tracking-tight text-slate-900 dark:text-white">
              Quacky Web Chat
            </h1>
            <p className="mt-1.5 sm:mt-2 text-xs sm:text-sm text-slate-600 dark:text-slate-400">
              Link your phone once to chat, make voice/video calls, and play live Tic-Tac-Toe right from your browser.
            </p>
            <ol className="mt-3.5 sm:mt-7 space-y-2 sm:space-y-4 text-xs sm:text-sm text-slate-700 dark:text-slate-300">
              <li className="flex items-start gap-2.5 sm:gap-3">
                <span className="w-5 h-5 sm:w-6 sm:h-6 rounded-full bg-slate-100 dark:bg-slate-800 border border-slate-200 dark:border-slate-700 text-[11px] sm:text-xs font-semibold flex items-center justify-center text-emerald-600 dark:text-emerald-300 shrink-0">
                  1
                </span>
                <span>Open <strong className="text-slate-900 dark:text-white">Quacky</strong> on your Android phone.</span>
              </li>
              <li className="flex items-start gap-2.5 sm:gap-3">
                <span className="w-5 h-5 sm:w-6 sm:h-6 rounded-full bg-slate-100 dark:bg-slate-800 border border-slate-200 dark:border-slate-700 text-[11px] sm:text-xs font-semibold flex items-center justify-center text-emerald-600 dark:text-emerald-300 shrink-0">
                  2
                </span>
                <span>Tap the <strong className="text-slate-900 dark:text-white">⋮ menu</strong> → <strong className="text-slate-900 dark:text-white">Linked Devices</strong>.</span>
              </li>
              <li className="flex items-start gap-2.5 sm:gap-3">
                <span className="w-5 h-5 sm:w-6 sm:h-6 rounded-full bg-slate-100 dark:bg-slate-800 border border-slate-200 dark:border-slate-700 text-[11px] sm:text-xs font-semibold flex items-center justify-center text-emerald-600 dark:text-emerald-300 shrink-0">
                  3
                </span>
                <span>Scan the rotating QR code or paste the manual pairing code.</span>
              </li>
            </ol>

            {qrPayload && (
              <div className="mt-3 sm:mt-6">
                <button
                  type="button"
                  onClick={() => setShowManual((v) => !v)}
                  className="inline-flex items-center gap-1.5 text-xs font-medium text-emerald-600 dark:text-emerald-400 hover:text-emerald-500 dark:hover:text-emerald-300 transition cursor-pointer"
                >
                  <KeyRound className="w-3.5 h-3.5" />
                  {showManual ? "Hide manual pairing code" : "Use manual pairing code"}
                </button>
                {showManual && (
                  <div className="mt-2.5 flex items-center gap-2 rounded-xl bg-slate-100 dark:bg-slate-950 border border-slate-200 dark:border-slate-800 p-2.5">
                    <code className="flex-1 text-[11px] text-slate-700 dark:text-slate-300 break-all font-mono">
                      {qrPayload}
                    </code>
                    <button
                      type="button"
                      onClick={handleCopy}
                      className="shrink-0 inline-flex items-center gap-1 rounded-lg bg-white dark:bg-slate-800 border border-slate-200 dark:border-transparent hover:bg-slate-50 dark:hover:bg-slate-700 px-2.5 py-1.5 text-xs text-slate-900 dark:text-white transition cursor-pointer"
                    >
                      {copied ? <Check className="w-3.5 h-3.5 text-emerald-500 dark:text-emerald-400" /> : <Copy className="w-3.5 h-3.5" />}
                      {copied ? "Copied" : "Copy"}
                    </button>
                  </div>
                )}
              </div>
            )}
          </div>

          <div className="mt-4 pt-3 sm:mt-8 sm:pt-5 border-t border-slate-200 dark:border-slate-800 flex flex-wrap items-center justify-between gap-2 text-xs text-slate-500">
            <span className="inline-flex items-center gap-1.5">
              <Smartphone className="w-3.5 h-3.5 shrink-0" />
              Powered by React + Vite + Tailwind CSS
            </span>
            <a
              href="/home/"
              className="text-emerald-600 dark:text-emerald-400 hover:text-emerald-500 dark:hover:text-emerald-300 transition font-medium"
            >
              Download Android App
            </a>
          </div>
        </div>

        <div className="bg-slate-50/80 dark:bg-slate-950/60 border-t md:border-t-0 md:border-l border-slate-200 dark:border-slate-800 p-4 sm:p-6 md:p-8 flex flex-col items-center justify-center gap-2.5 sm:gap-4">
          <div className="w-44 h-44 sm:w-52 sm:h-52 md:w-60 md:h-60 rounded-2xl bg-white p-2.5 sm:p-3 shadow-lg border border-slate-200/80 dark:border-transparent flex items-center justify-center relative">
            {status === "creating" && (
              <Loader2 className="w-8 h-8 text-emerald-600 animate-spin" />
            )}
            {status === "pending" && qrSvg && (
              <img
                src={`data:image/svg+xml;charset=utf-8,${encodeURIComponent(qrSvg)}`}
                alt="Quacky Web QR Login Code"
                className="w-full h-full object-contain"
              />
            )}
            {status === "pending" && !qrSvg && (
              <Loader2 className="w-6 h-6 text-emerald-600 animate-spin" />
            )}
            {status === "error" && (
              <button
                type="button"
                onClick={createChallenge}
                className="inline-flex items-center gap-2 rounded-xl bg-emerald-600 hover:bg-emerald-500 text-white text-sm font-medium px-4 py-2.5 transition cursor-pointer"
              >
                <RefreshCw className="w-4 h-4" />
                Refresh QR
              </button>
            )}
          </div>

          <div className="flex flex-col items-center gap-2 text-center text-xs">
            {status === "pending" && (
              <span className="text-slate-500 dark:text-slate-400">
                Waiting for phone scan • Expires in{" "}
                <span className="text-emerald-600 dark:text-emerald-400 font-semibold">{secondsLeft}s</span>
              </span>
            )}
            {status === "error" && <span className="text-rose-500 dark:text-rose-400">{error}</span>}
            {status !== "creating" && (
              <button
                type="button"
                onClick={createChallenge}
                className="inline-flex items-center gap-1.5 text-slate-500 dark:text-slate-400 hover:text-slate-900 dark:hover:text-white transition cursor-pointer"
              >
                <RefreshCw className="w-3.5 h-3.5" />
                Refresh QR
              </button>
            )}
          </div>
        </div>
      </div>
    </div>
  );
}
