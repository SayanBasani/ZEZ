import React, { useState } from "react";

const CATEGORIES = [
  {
    id: "smileys",
    label: "Smileys",
    items: [
      "😀", "😃", "😄", "😁", "😅", "😂", "🤣", "😊",
      "😇", "🙂", "😉", "😍", "🥰", "😘", "😋", "😎",
      "🤩", "🥳", "🤔", "😴", "😭", "😡", "🤯", "🥺",
    ],
  },
  {
    id: "gestures",
    label: "Gestures",
    items: [
      "👍", "👎", "👌", "✌️", "🤞", "🤟", "👏", "🙌",
      "🤝", "🙏", "💪", "🫶", "👋", "🤚", "✋", "🫡",
    ],
  },
  {
    id: "hearts",
    label: "Hearts",
    items: [
      "❤️", "🧡", "💛", "💚", "💙", "💜", "🖤", "🤍",
      "💖", "💘", "💝", "🔥", "✨", "⭐", "🎉", "💯",
    ],
  },
  {
    id: "objects",
    label: "Objects",
    items: [
      "☕", "🍕", "🎵", "🎮", "📷", "📎", "📱", "💻",
      "📞", "🚀", "🚗", "🏠", "⏰", "✅", "❌", "⚡",
    ],
  },
];

export default function EmojiPickerPopover({ onSelect }) {
  const [tab, setTab] = useState("smileys");
  const current = CATEGORIES.find((c) => c.id === tab) || CATEGORIES[0];

  return (
    <div
      onClick={(e) => e.stopPropagation()}
      className="absolute bottom-16 left-2 sm:left-4 z-40 w-72 rounded-2xl bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-700 shadow-2xl overflow-hidden"
    >
      <div className="flex border-b border-slate-200 dark:border-slate-800 px-2 pt-2 gap-1">
        {CATEGORIES.map((c) => (
          <button
            key={c.id}
            type="button"
            onClick={() => setTab(c.id)}
            className={`flex-1 py-1.5 rounded-t-lg text-[11px] font-medium transition cursor-pointer ${
              tab === c.id
                ? "bg-slate-100 dark:bg-slate-800 text-emerald-600 dark:text-emerald-400"
                : "text-slate-500 dark:text-slate-400 hover:text-slate-800 dark:hover:text-slate-200"
            }`}
          >
            {c.label}
          </button>
        ))}
      </div>
      <div className="p-2.5 grid grid-cols-8 gap-1 max-h-48 overflow-y-auto chat-scroll">
        {current.items.map((emoji) => (
          <button
            key={emoji}
            type="button"
            onClick={() => onSelect(emoji)}
            className="w-8 h-8 rounded-lg hover:bg-slate-100 dark:hover:bg-slate-800 text-lg flex items-center justify-center transition cursor-pointer"
          >
            {emoji}
          </button>
        ))}
      </div>
    </div>
  );
}
