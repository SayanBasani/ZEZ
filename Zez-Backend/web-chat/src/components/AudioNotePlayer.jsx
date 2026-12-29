import React, { useEffect, useRef, useState } from "react";
import { Pause, Play, Mic } from "lucide-react";
import { formatDuration } from "../lib/api.js";

export default function AudioNotePlayer({ src, fileName, isMine = false }) {
  const audioRef = useRef(null);
  const [playing, setPlaying] = useState(false);
  const [currentTime, setCurrentTime] = useState(0);
  const [duration, setDuration] = useState(0);
  const [rateIdx, setRateIdx] = useState(0);
  const rates = [1, 1.5, 2];

  useEffect(() => {
    setPlaying(false);
    setCurrentTime(0);
    setDuration(0);
  }, [src]);

  const togglePlay = async (e) => {
    e.stopPropagation();
    const el = audioRef.current;
    if (!el) return;
    if (el.paused) {
      try {
        await el.play();
        setPlaying(true);
      } catch {
        setPlaying(false);
      }
    } else {
      el.pause();
      setPlaying(false);
    }
  };

  const handleScrub = (e) => {
    e.stopPropagation();
    const el = audioRef.current;
    if (!el || !Number.isFinite(duration) || duration <= 0) return;
    const rect = e.currentTarget.getBoundingClientRect();
    const pct = Math.max(0, Math.min(1, (e.clientX - rect.left) / rect.width));
    el.currentTime = pct * duration;
    setCurrentTime(el.currentTime);
  };

  const cycleRate = (e) => {
    e.stopPropagation();
    const nextIdx = (rateIdx + 1) % rates.length;
    setRateIdx(nextIdx);
    if (audioRef.current) audioRef.current.playbackRate = rates[nextIdx];
  };

  const safeDur = Number.isFinite(duration) && duration > 0 ? duration : 0;
  const pct = safeDur > 0 ? Math.min(100, (currentTime / safeDur) * 100) : 0;

  return (
    <div
      className={`mb-1.5 min-w-[230px] max-w-[290px] rounded-xl px-2.5 py-2 flex items-center gap-2.5 ${
        isMine
          ? "bg-black/20 text-white"
          : "bg-slate-100 dark:bg-slate-900/70 text-slate-800 dark:text-slate-100"
      }`}
    >
      <audio
        ref={audioRef}
        src={src}
        preload="metadata"
        onLoadedMetadata={(e) => {
          const d = e.currentTarget.duration;
          if (Number.isFinite(d) && d > 0) setDuration(d);
        }}
        onDurationChange={(e) => {
          const d = e.currentTarget.duration;
          if (Number.isFinite(d) && d > 0) setDuration(d);
        }}
        onTimeUpdate={(e) => setCurrentTime(e.currentTarget.currentTime || 0)}
        onEnded={() => {
          setPlaying(false);
          setCurrentTime(0);
        }}
      />

      <button
        type="button"
        onClick={togglePlay}
        aria-label={playing ? "Pause voice note" : "Play voice note"}
        className={`w-9 h-9 rounded-full flex items-center justify-center shrink-0 transition cursor-pointer ${
          isMine
            ? "bg-white/20 hover:bg-white/30 text-white"
            : "bg-emerald-600 hover:bg-emerald-500 text-white"
        }`}
      >
        {playing ? <Pause className="w-4 h-4" /> : <Play className="w-4 h-4 ml-0.5" />}
      </button>

      <div className="flex-1 min-w-0 space-y-1">
        <div
          role="slider"
          aria-label="Audio seek bar"
          aria-valuemin={0}
          aria-valuemax={Math.round(safeDur)}
          aria-valuenow={Math.round(currentTime)}
          onClick={handleScrub}
          className={`h-2 rounded-full cursor-pointer overflow-hidden ${
            isMine ? "bg-white/25" : "bg-slate-300 dark:bg-slate-700"
          }`}
        >
          <div
            className={`h-full rounded-full transition-[width] duration-75 ${
              isMine ? "bg-white" : "bg-emerald-500"
            }`}
            style={{ width: `${pct}%` }}
          />
        </div>
        <div className="flex items-center justify-between gap-2 text-[10px] opacity-80">
          <span className="inline-flex items-center gap-1 truncate">
            <Mic className="w-2.5 h-2.5 shrink-0" />
            {formatDuration(playing || currentTime > 0 ? currentTime : safeDur)}
            {safeDur > 0 && currentTime > 0 ? ` / ${formatDuration(safeDur)}` : ""}
          </span>
          {fileName && !fileName.startsWith("voice-note-") && (
            <span className="truncate max-w-[100px]">{fileName}</span>
          )}
        </div>
      </div>

      <button
        type="button"
        onClick={cycleRate}
        className={`px-1.5 py-0.5 rounded text-[10px] font-semibold shrink-0 cursor-pointer transition ${
          isMine
            ? "bg-white/15 hover:bg-white/25 text-white"
            : "bg-slate-200 dark:bg-slate-800 hover:bg-slate-300 dark:hover:bg-slate-700"
        }`}
        title="Playback speed"
      >
        {rates[rateIdx]}x
      </button>
    </div>
  );
}
