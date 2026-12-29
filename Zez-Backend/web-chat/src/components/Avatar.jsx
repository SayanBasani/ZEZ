import React, { useState } from "react";
import { getInitials, isSafeMediaUrl } from "../lib/api.js";

const PALETTE = [
  "bg-emerald-600/90",
  "bg-sky-600/90",
  "bg-indigo-600/90",
  "bg-teal-600/90",
  "bg-amber-600/90",
  "bg-rose-600/90",
];

function colorFor(name = "") {
  let hash = 0;
  for (let i = 0; i < name.length; i++) hash = (hash * 31 + name.charCodeAt(i)) | 0;
  return PALETTE[Math.abs(hash) % PALETTE.length];
}

export default function Avatar({ name, src, size = "md", online = false }) {
  const [imgFailed, setImgFailed] = useState(false);
  const safeSrc = !imgFailed ? isSafeMediaUrl(src) : null;
  const dims =
    size === "xl"
      ? "w-24 h-24 text-2xl"
      : size === "lg"
        ? "w-16 h-16 text-lg"
        : size === "sm"
          ? "w-9 h-9 text-xs"
          : "w-11 h-11 text-sm";

  return (
    <div className={`relative shrink-0 ${dims}`}>
      {safeSrc ? (
        <img
          src={safeSrc}
          alt={name || "Avatar"}
          loading="lazy"
          onError={() => setImgFailed(true)}
          className="w-full h-full rounded-full object-cover ring-1 ring-white/10"
        />
      ) : (
        <div
          className={`w-full h-full rounded-full flex items-center justify-center font-semibold text-white ring-1 ring-white/10 ${colorFor(
            name || ""
          )}`}
        >
          {getInitials(name)}
        </div>
      )}
      {online && (
        <span className="absolute bottom-0 right-0 w-3 h-3 rounded-full bg-emerald-400 ring-2 ring-white dark:ring-slate-900" />
      )}
    </div>
  );
}
