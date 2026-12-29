import React, { useEffect, useState, useCallback, useRef } from "react";
import { RefreshCw, ShieldCheck, Smartphone, Loader2 } from "lucide-react";
import { apiFetch } from "../lib/api.js";

export default function QrLogin({ onAuthenticated }) {
  const [qrSvg, setQrSvg] = useState("");
  const [status, setStatus] = useState("creating");
  const [error, setError] = useState("");
  const [secondsLeft, setSecondsLeft] = useState(0);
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
    try {
      const { res, data } = await apiFetch("/api/chat/web/qr/create", { method: "POST" });
      if (!res.ok || !data?.success) {
        throw new Error(data?.error || `HTTP ${res.status}`);
      }
      challengeRef.current = data.challengeId;
      const uri = data.pairingUri || data.qrPayload || data.qrUrl || "";
      if (window.QuackyQr && typeof window.QuackyQr.renderSvg === "function") {
        setQrSvg(window.QuackyQr.renderSvg(uri, { size: 220 }));
      } else {
        setQrSvg("");
      }
      const expMs = data.expiresAt ? new Date(data.expiresAt).getTime() : Date.now() + 90_000;
      setSecondsLeft(Math.max(1, Math.round((expMs - Date.now()) / 1000)));
      setStatus("pending");

      timerRef.current = setInterval(() => {
        const left = Math.max(0, Math.round((expMs - Date.now()) / 1000));
        setSecondsLeft(left);
        if (left === 0) {
          stopLoops();
          setStatus("expired");
        }
      }, 1000);

      pollRef.current = setInterval(async () => {
        const cid = challengeRef.current;
        if (!cid) return;
        try {
          const poll = await apiFetch(`/api/chat/web/qr/${encodeURIComponent(cid)}/status`);
          if (poll.res.ok && poll.data?.status === "approved" && poll.data?.user) {
            stopLoops();
            onAuthenticated(poll.data.user);
          } else if (poll.data?.status === "expired") {
            stopLoops();
            setStatus("expired");
          }
        } catch {
          // transient retry
        }
      }, 2000);
    } catch (err) {
      setStatus("error");
      setError(err.message || "Unable to create login QR code.");
    }
  }, [onAuthenticated]);

  useEffect(() => {
    createChallenge();
    return stopLoops;
  }, [createChallenge]);

  return (
    <div className="min-h-screen bg-slate-950 flex items-center justify-center p-4">
      <div className="w-full max-w-4xl rounded-2xl bg-slate-900/90 border border-slate-800 shadow-2xl overflow-hidden grid md:grid-cols-[1.15fr_0.85fr]">
        <div className="p-8 md:p-10 flex flex-col justify-between">
          <div>
            <div className="inline-flex items-center gap-2 rounded-full bg-emerald-500/10 border border-emerald-500/20 px-3 py-1 text-xs font-medium text-emerald-300">
              <ShieldCheck className="w-3.5 h-3.5" />
              HttpOnly cookie session • Zero tokens in localStorage
            </div>
            <h1 className="mt-5 text-2xl md:text-3xl font-semibold tracking-tight text-white">
              Quacky Web Chat
            </h1>
            <p className="mt-2 text-sm text-slate-400">
              Link your phone once to chat in real time with full XSS protection, live read ticks, and media sharing.
            </p>
            <ol className="mt-7 space-y-4 text-sm text-slate-300">
              <li className="flex items-start gap-3">
                <span className="w-6 h-6 rounded-full bg-slate-800 border border-slate-700 text-xs font-semibold flex items-center justify-center text-emerald-300 shrink-0">
                  1
                </span>
                <span>Open <strong className="text-white">Quacky</strong> on your Android phone.</span>
              </li>
              <li className="flex items-start gap-3">
                <span className="w-6 h-6 rounded-full bg-slate-800 border border-slate-700 text-xs font-semibold flex items-center justify-center text-emerald-300 shrink-0">
                  2
                </span>
                <span>Tap the <strong className="text-white">⋮ menu</strong> → <strong className="text-white">Linked Devices</strong>.</span>
              </li>
              <li className="flex items-start gap-3">
                <span className="w-6 h-6 rounded-full bg-slate-800 border border-slate-700 text-xs font-semibold flex items-center justify-center text-emerald-300 shrink-0">
                  3
                </span>
                <span>Point your camera at the rotating QR code to sign in securely.</span>
              </li>
            </ol>
          </div>

          <div className="mt-8 pt-5 border-t border-slate-800 flex items-center justify-between text-xs text-slate-500">
            <span className="inline-flex items-center gap-1.5">
              <Smartphone className="w-3.5 h-3.5" />
              Powered by React + Tailwind CSS
            </span>
            <a
              href="/chat/"
              className="text-emerald-400 hover:text-emerald-300 transition font-medium"
            >
              Open classic /chat
            </a>
          </div>
        </div>

        <div className="bg-slate-950/60 border-t md:border-t-0 md:border-l border-slate-800 p-8 flex flex-col items-center justify-center gap-4">
          <div className="w-60 h-60 rounded-2xl bg-white p-4 shadow-lg flex items-center justify-center relative">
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
              <span className="text-xs text-slate-600 text-center px-3">
                QR encoder loading… tap Refresh if needed.
              </span>
            )}
            {(status === "expired" || status === "error") && (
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

          <div className="text-center text-xs">
            {status === "pending" && (
              <span className="text-slate-400">
                Code refreshes in <span className="text-emerald-400 font-semibold">{secondsLeft}s</span>
              </span>
            )}
            {status === "expired" && (
              <span className="text-amber-400">QR expired. Click Refresh QR to continue.</span>
            )}
            {status === "error" && (
              <span className="text-rose-400">{error}</span>
            )}
          </div>
        </div>
      </div>
    </div>
  );
}
