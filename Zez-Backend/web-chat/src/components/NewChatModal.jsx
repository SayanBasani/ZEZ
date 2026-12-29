import React, { useState } from "react";
import { X, MessageSquarePlus } from "lucide-react";
import { apiFetch } from "../lib/api.js";

export default function NewChatModal({ onClose, onStarted, onToast }) {
  const [phone, setPhone] = useState("");
  const [submitting, setSubmitting] = useState(false);

  const handleSubmit = async (e) => {
    e.preventDefault();
    const cleaned = phone.trim();
    if (!cleaned) return;
    setSubmitting(true);
    try {
      const { res, data } = await apiFetch("/api/chat/web/start-chat", {
        method: "POST",
        body: JSON.stringify({ phoneNumber: cleaned }),
      });
      if (!res.ok || !data?.conversationId || !data?.peer) {
        onToast?.(data?.error || "User not found");
        return;
      }
      onStarted({
        conversation_id: data.conversationId,
        other_user_id: data.peer.id,
        other_user_name: data.peer.name,
        other_user_phone: data.peer.phone_number,
        other_user_avatar: data.peer.avatar_url,
      });
      onClose();
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="fixed inset-0 z-50 bg-black/60 backdrop-blur-sm flex items-center justify-center p-4">
      <div className="w-full max-w-sm rounded-2xl bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-800 shadow-2xl overflow-hidden">
        <div className="px-5 py-4 border-b border-slate-200 dark:border-slate-800 flex items-center justify-between">
          <h2 className="text-base font-semibold text-slate-900 dark:text-white">New Chat</h2>
          <button
            type="button"
            onClick={onClose}
            className="p-1.5 rounded-lg text-slate-500 hover:text-slate-900 dark:text-slate-400 dark:hover:text-white hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer"
          >
            <X className="w-4 h-4" />
          </button>
        </div>
        <form onSubmit={handleSubmit} className="p-5 space-y-4">
          <div>
            <label className="block text-xs font-medium text-slate-500 dark:text-slate-400 mb-1.5">
              Phone Number
            </label>
            <input
              type="tel"
              value={phone}
              onChange={(e) => setPhone(e.target.value)}
              placeholder="e.g. 9735154080"
              autoFocus
              className="w-full rounded-xl bg-slate-50 dark:bg-slate-950 border border-slate-200 dark:border-slate-800 focus:border-emerald-500/70 focus:outline-none px-3.5 py-2.5 text-sm text-slate-900 dark:text-white placeholder:text-slate-400 dark:placeholder:text-slate-500"
            />
          </div>
          <div className="flex justify-end gap-2">
            <button
              type="button"
              onClick={onClose}
              className="px-4 py-2 rounded-xl text-sm text-slate-600 dark:text-slate-300 hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer"
            >
              Cancel
            </button>
            <button
              type="submit"
              disabled={submitting || !phone.trim()}
              className="inline-flex items-center gap-1.5 px-4 py-2 rounded-xl text-sm font-medium bg-emerald-600 hover:bg-emerald-500 disabled:opacity-50 text-white cursor-pointer"
            >
              <MessageSquarePlus className="w-4 h-4" />
              {submitting ? "Starting…" : "Start Chat"}
            </button>
          </div>
        </form>
      </div>
    </div>
  );
}
