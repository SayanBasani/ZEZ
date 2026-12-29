import React, { useEffect, useState } from "react";
import { Download, FileText, Forward, Search, Send, Trash2, X, ZoomIn, ZoomOut } from "lucide-react";
import Avatar from "./Avatar.jsx";
import { formatBytes, formatTime, summarizeMessageText } from "../lib/api.js";

export function ImageLightboxModal({ item, onClose }) {
  const [zoomed, setZoomed] = useState(false);

  useEffect(() => {
    setZoomed(false);
  }, [item?.src]);

  if (!item?.src) return null;

  return (
    <div
      onClick={onClose}
      className="fixed inset-0 z-[70] bg-black/90 backdrop-blur-sm flex flex-col"
    >
      <div
        onClick={(e) => e.stopPropagation()}
        className="h-14 px-4 flex items-center justify-between gap-3 border-b border-white/10 text-white shrink-0"
      >
        <div className="min-w-0">
          <div className="text-sm font-medium truncate">{item.title || "Photo"}</div>
          {item.timestamp && (
            <div className="text-[11px] text-slate-400">{formatTime(item.timestamp)}</div>
          )}
        </div>
        <div className="flex items-center gap-1.5 shrink-0">
          <button
            type="button"
            onClick={() => setZoomed((z) => !z)}
            title={zoomed ? "Fit to screen" : "Zoom in"}
            className="p-2 rounded-lg text-slate-300 hover:text-white hover:bg-white/10 transition cursor-pointer"
          >
            {zoomed ? <ZoomOut className="w-4 h-4" /> : <ZoomIn className="w-4 h-4" />}
          </button>
          <a
            href={item.src}
            download={item.title || "quacky-image"}
            target="_blank"
            rel="noopener noreferrer"
            title="Download"
            className="p-2 rounded-lg text-slate-300 hover:text-white hover:bg-white/10 transition"
          >
            <Download className="w-4 h-4" />
          </a>
          <button
            type="button"
            onClick={onClose}
            title="Close (Esc)"
            className="p-2 rounded-lg text-slate-300 hover:text-white hover:bg-white/10 transition cursor-pointer"
          >
            <X className="w-4 h-4" />
          </button>
        </div>
      </div>

      <div
        onClick={onClose}
        className="flex-1 overflow-auto flex items-center justify-center p-4"
      >
        <img
          src={item.src}
          alt={item.title || "Preview"}
          onClick={(e) => {
            e.stopPropagation();
            setZoomed((z) => !z);
          }}
          className={`rounded-lg shadow-2xl transition-transform duration-200 ${
            zoomed
              ? "max-w-none max-h-none scale-150 cursor-zoom-out"
              : "max-w-full max-h-full object-contain cursor-zoom-in"
          }`}
        />
      </div>

      {item.caption && (
        <div
          onClick={(e) => e.stopPropagation()}
          className="px-6 py-3 text-center text-sm text-slate-200 bg-black/60 border-t border-white/10"
        >
          {item.caption}
        </div>
      )}
    </div>
  );
}

export function AttachmentPreviewModal({ draft, onCancel, onSend }) {
  const [caption, setCaption] = useState("");
  const [previewUrl, setPreviewUrl] = useState("");
  const [sending, setSending] = useState(false);

  useEffect(() => {
    setCaption("");
    setSending(false);
    if (draft?.file && String(draft.file.type || "").startsWith("image/")) {
      const url = URL.createObjectURL(draft.file);
      setPreviewUrl(url);
      return () => URL.revokeObjectURL(url);
    }
    setPreviewUrl("");
    return undefined;
  }, [draft]);

  if (!draft?.file) return null;

  const isImg = Boolean(previewUrl);
  const handleSend = async (e) => {
    e.preventDefault();
    if (sending) return;
    setSending(true);
    try {
      await onSend(draft.file, caption.trim());
    } finally {
      setSending(false);
    }
  };

  return (
    <div className="fixed inset-0 z-[65] bg-black/65 backdrop-blur-sm flex items-center justify-center p-4">
      <div className="w-full max-w-md rounded-2xl bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-800 shadow-2xl overflow-hidden">
        <div className="px-5 py-3.5 border-b border-slate-200 dark:border-slate-800 flex items-center justify-between">
          <h3 className="text-sm font-semibold text-slate-900 dark:text-white truncate">
            Send Attachment
          </h3>
          <button
            type="button"
            onClick={onCancel}
            className="p-1.5 rounded-lg text-slate-500 hover:text-slate-900 dark:text-slate-400 dark:hover:text-white hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        <form onSubmit={handleSend} className="p-5 space-y-4">
          {isImg ? (
            <div className="rounded-xl bg-slate-100 dark:bg-slate-950 border border-slate-200 dark:border-slate-800 p-2 flex items-center justify-center max-h-72 overflow-hidden">
              <img
                src={previewUrl}
                alt={draft.file.name || "Attachment"}
                className="max-h-64 rounded-lg object-contain"
              />
            </div>
          ) : (
            <div className="rounded-xl bg-slate-50 dark:bg-slate-950 border border-slate-200 dark:border-slate-800 p-4 flex items-center gap-3">
              <div className="w-10 h-10 rounded-xl bg-emerald-500/15 text-emerald-600 dark:text-emerald-400 flex items-center justify-center shrink-0">
                <FileText className="w-5 h-5" />
              </div>
              <div className="min-w-0">
                <div className="text-sm font-medium text-slate-900 dark:text-white truncate">
                  {draft.file.name || "Attachment"}
                </div>
                <div className="text-xs text-slate-500 dark:text-slate-400">
                  {formatBytes(draft.file.size) || draft.file.type || "File"}
                </div>
              </div>
            </div>
          )}

          <input
            type="text"
            value={caption}
            onChange={(e) => setCaption(e.target.value)}
            placeholder="Add a caption… (optional)"
            autoFocus
            className="w-full rounded-xl bg-slate-50 dark:bg-slate-950 border border-slate-200 dark:border-slate-800 focus:border-emerald-500/70 focus:outline-none px-3.5 py-2.5 text-sm text-slate-900 dark:text-white placeholder:text-slate-400 dark:placeholder:text-slate-500"
          />

          <div className="flex justify-end gap-2">
            <button
              type="button"
              onClick={onCancel}
              className="px-4 py-2 rounded-xl text-sm text-slate-600 dark:text-slate-300 hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer"
            >
              Cancel
            </button>
            <button
              type="submit"
              disabled={sending}
              className="inline-flex items-center gap-1.5 px-4 py-2 rounded-xl text-sm font-medium bg-emerald-600 hover:bg-emerald-500 disabled:opacity-50 text-white cursor-pointer"
            >
              <Send className="w-4 h-4" />
              {sending ? "Sending…" : "Send"}
            </button>
          </div>
        </form>
      </div>
    </div>
  );
}

export function DeleteMessageModal({ target, onCancel, onConfirm }) {
  if (!target) return null;
  const { message, isMine } = target;

  return (
    <div className="fixed inset-0 z-[65] bg-black/60 backdrop-blur-sm flex items-center justify-center p-4">
      <div className="w-full max-w-sm rounded-2xl bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-800 shadow-2xl overflow-hidden">
        <div className="px-5 py-4 border-b border-slate-200 dark:border-slate-800 flex items-center justify-between">
          <div className="flex items-center gap-2 text-slate-900 dark:text-white font-semibold text-sm">
            <Trash2 className="w-4 h-4 text-rose-500" />
            Delete message?
          </div>
          <button
            type="button"
            onClick={onCancel}
            className="p-1.5 rounded-lg text-slate-500 hover:text-slate-900 dark:text-slate-400 dark:hover:text-white hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        <div className="p-5 space-y-4">
          <p className="text-xs text-slate-500 dark:text-slate-400">
            {isMine
              ? "Choose whether to remove this message only for your view or delete it for everyone in this chat."
              : "This message will be hidden from your chat history on this browser."}
          </p>

          <div className="flex flex-col gap-2">
            {isMine && (
              <button
                type="button"
                onClick={() => onConfirm(message.id, "for_everyone")}
                className="w-full py-2.5 px-4 rounded-xl bg-rose-600 hover:bg-rose-500 text-white text-sm font-medium transition cursor-pointer"
              >
                Delete for everyone
              </button>
            )}
            <button
              type="button"
              onClick={() => onConfirm(message.id, "for_me")}
              className="w-full py-2.5 px-4 rounded-xl bg-slate-100 dark:bg-slate-800 hover:bg-slate-200 dark:hover:bg-slate-700 text-slate-900 dark:text-white text-sm font-medium transition cursor-pointer"
            >
              Delete for me
            </button>
            <button
              type="button"
              onClick={onCancel}
              className="w-full py-2 px-4 rounded-xl text-slate-500 dark:text-slate-400 hover:bg-slate-100 dark:hover:bg-slate-800 text-sm transition cursor-pointer"
            >
              Cancel
            </button>
          </div>
        </div>
      </div>
    </div>
  );
}

export function ConfirmActionModal({ state, onCancel, onConfirm }) {
  if (!state) return null;

  return (
    <div className="fixed inset-0 z-[65] bg-black/60 backdrop-blur-sm flex items-center justify-center p-4">
      <div className="w-full max-w-sm rounded-2xl bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-800 shadow-2xl overflow-hidden">
        <div className="px-5 py-4 border-b border-slate-200 dark:border-slate-800 flex items-center justify-between">
          <h3 className="text-sm font-semibold text-slate-900 dark:text-white">{state.title}</h3>
          <button
            type="button"
            onClick={onCancel}
            className="p-1.5 rounded-lg text-slate-500 hover:text-slate-900 dark:text-slate-400 dark:hover:text-white hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer"
          >
            <X className="w-4 h-4" />
          </button>
        </div>
        <div className="p-5 space-y-4">
          <p className="text-xs text-slate-500 dark:text-slate-400 leading-relaxed">{state.description}</p>
          <div className="flex justify-end gap-2">
            <button
              type="button"
              onClick={onCancel}
              className="px-4 py-2 rounded-xl text-sm text-slate-600 dark:text-slate-300 hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer"
            >
              Cancel
            </button>
            <button
              type="button"
              onClick={onConfirm}
              className="px-4 py-2 rounded-xl text-sm font-medium bg-rose-600 hover:bg-rose-500 text-white cursor-pointer"
            >
              {state.confirmLabel || "Confirm"}
            </button>
          </div>
        </div>
      </div>
    </div>
  );
}

export function ForwardMessageModal({ message, conversations, onCancel, onForward }) {
  const [query, setQuery] = useState("");
  const [sendingTo, setSendingTo] = useState(null);

  useEffect(() => {
    setQuery("");
    setSendingTo(null);
  }, [message?.id]);

  if (!message) return null;

  const q = query.trim().toLowerCase();
  const filtered = (conversations || []).filter((c) => {
    if (!q) return true;
    const name = String(c.other_user_name || c.peer_name || "").toLowerCase();
    const phone = String(c.other_user_phone || c.peer_phone || "").toLowerCase();
    return name.includes(q) || phone.includes(q);
  });

  return (
    <div className="fixed inset-0 z-[65] bg-black/60 backdrop-blur-sm flex items-center justify-center p-4">
      <div className="w-full max-w-md rounded-2xl bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-800 shadow-2xl overflow-hidden">
        <div className="px-5 py-4 border-b border-slate-200 dark:border-slate-800 flex items-center justify-between">
          <div className="flex items-center gap-2 text-sm font-semibold text-slate-900 dark:text-white">
            <Forward className="w-4 h-4 text-emerald-500" />
            Forward Message
          </div>
          <button
            type="button"
            onClick={onCancel}
            className="p-1.5 rounded-lg text-slate-500 hover:text-slate-900 dark:text-slate-400 dark:hover:text-white hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        <div className="p-4 space-y-3">
          <div className="rounded-xl bg-slate-50 dark:bg-slate-950 border border-slate-200 dark:border-slate-800 px-3 py-2 text-xs text-slate-600 dark:text-slate-300 truncate">
            {summarizeMessageText(message.message_text)}
          </div>

          <div className="relative">
            <Search className="w-4 h-4 text-slate-400 absolute left-3 top-1/2 -translate-y-1/2 pointer-events-none" />
            <input
              type="text"
              value={query}
              onChange={(e) => setQuery(e.target.value)}
              placeholder="Search contacts to forward…"
              autoFocus
              className="w-full rounded-xl bg-slate-50 dark:bg-slate-950 border border-slate-200 dark:border-slate-800 focus:border-emerald-500/70 focus:outline-none pl-9 pr-3 py-2 text-sm text-slate-900 dark:text-white placeholder:text-slate-400 dark:placeholder:text-slate-500"
            />
          </div>

          <div className="max-h-64 overflow-y-auto chat-scroll divide-y divide-slate-100 dark:divide-slate-800/60">
            {filtered.length === 0 ? (
              <div className="py-8 text-center text-xs text-slate-400">No conversations match</div>
            ) : (
              filtered.map((conv) => {
                const cid = conv.conversation_id || conv.id;
                const name =
                  conv.other_user_name ||
                  conv.peer_name ||
                  conv.other_user_phone ||
                  conv.peer_phone ||
                  "Chat";
                const busy = String(sendingTo) === String(cid);
                return (
                  <button
                    key={cid}
                    type="button"
                    disabled={Boolean(sendingTo)}
                    onClick={async () => {
                      setSendingTo(cid);
                      try {
                        await onForward(message, conv);
                      } finally {
                        setSendingTo(null);
                      }
                    }}
                    className="w-full py-2.5 px-2 flex items-center justify-between gap-3 hover:bg-slate-50 dark:hover:bg-slate-800/70 rounded-xl transition cursor-pointer text-left"
                  >
                    <div className="flex items-center gap-3 min-w-0">
                      <Avatar name={name} src={conv.other_user_avatar || conv.peer_avatar} size="sm" />
                      <div className="min-w-0">
                        <div className="text-sm font-medium text-slate-900 dark:text-white truncate">{name}</div>
                        <div className="text-[11px] text-slate-500 dark:text-slate-400 truncate">
                          {conv.other_user_phone || ""}
                        </div>
                      </div>
                    </div>
                    <span className="shrink-0 text-xs font-medium text-emerald-600 dark:text-emerald-400">
                      {busy ? "Sending…" : "Send"}
                    </span>
                  </button>
                );
              })
            )}
          </div>
        </div>
      </div>
    </div>
  );
}
