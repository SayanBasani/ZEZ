import React, { useRef, useState } from "react";
import { Camera, X } from "lucide-react";
import Avatar from "./Avatar.jsx";
import { apiFetch, compressImageToWebp } from "../lib/api.js";

export default function ProfileModal({ user, onClose, onSaved, onToast }) {
  const [name, setName] = useState(user?.name || "");
  const [avatarUrl, setAvatarUrl] = useState(user?.avatar_url || null);
  const [uploadStatus, setUploadStatus] = useState("JPG, PNG or WebP up to 10 MB");
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  const fileRef = useRef(null);

  const handleAvatarPick = async (e) => {
    const file = e.target.files?.[0];
    e.target.value = "";
    if (!file) return;
    const uploadFile = await compressImageToWebp(file, 512, 0.82);
    const fd = new FormData();
    if (user?.id) fd.append("userId", String(user.id));
    fd.append("avatar", uploadFile);
    setUploadStatus("Uploading avatar…");
    const { res, data } = await apiFetch("/api/chat/upload-avatar", { method: "POST", body: fd });
    const uploadedUrl = data?.avatar_url || data?.url;
    if (!res.ok || !uploadedUrl) {
      setUploadStatus(data?.error || "Upload failed");
      return;
    }
    setAvatarUrl(uploadedUrl);
    setUploadStatus("Ready — click Save Profile");
  };

  const handleSave = async (e) => {
    e.preventDefault();
    if (!name.trim()) return;
    setSaving(true);
    setError("");
    try {
      const { res, data } = await apiFetch("/api/chat/profile", {
        method: "POST",
        body: JSON.stringify({
          id: user.id,
          phone_number: user.phone_number,
          name: name.trim(),
          avatar_url: avatarUrl,
        }),
      });
      if (!res.ok || !data?.user) {
        throw new Error(data?.error || `HTTP ${res.status}`);
      }
      onSaved({ ...user, ...data.user });
      onToast?.("Profile updated");
      onClose();
    } catch (err) {
      setError(err.message || "Failed to update profile.");
    } finally {
      setSaving(false);
    }
  };

  return (
    <div className="fixed inset-0 z-50 bg-black/60 backdrop-blur-sm flex items-center justify-center p-4">
      <div className="w-full max-w-md rounded-2xl bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-800 shadow-2xl overflow-hidden">
        <div className="px-5 py-4 border-b border-slate-200 dark:border-slate-800 flex items-center justify-between">
          <h2 className="text-base font-semibold text-slate-900 dark:text-white">Profile & Settings</h2>
          <button
            type="button"
            onClick={onClose}
            className="p-1.5 rounded-lg text-slate-500 hover:text-slate-900 dark:text-slate-400 dark:hover:text-white hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        <form onSubmit={handleSave} className="p-5 space-y-4">
          <div className="flex items-center gap-4">
            <div className="relative">
              <Avatar name={name || user?.name} src={avatarUrl} size="lg" />
              <button
                type="button"
                onClick={() => fileRef.current?.click()}
                title="Change photo"
                className="absolute -bottom-1 -right-1 w-7 h-7 rounded-full bg-emerald-600 hover:bg-emerald-500 text-white flex items-center justify-center shadow cursor-pointer"
              >
                <Camera className="w-3.5 h-3.5" />
              </button>
              <input
                ref={fileRef}
                type="file"
                accept="image/*"
                className="hidden"
                onChange={handleAvatarPick}
              />
            </div>
            <div className="text-xs text-slate-500 dark:text-slate-400">
              <div className="text-sm font-medium text-slate-900 dark:text-white">{user?.phone_number || ""}</div>
              <div className="mt-0.5">{uploadStatus}</div>
            </div>
          </div>

          <div>
            <label className="block text-xs font-medium text-slate-500 dark:text-slate-400 mb-1.5">Display Name</label>
            <input
              type="text"
              value={name}
              onChange={(e) => setName(e.target.value)}
              maxLength={60}
              className="w-full rounded-xl bg-slate-50 dark:bg-slate-950 border border-slate-200 dark:border-slate-800 focus:border-emerald-500/70 focus:outline-none px-3.5 py-2.5 text-sm text-slate-900 dark:text-white"
            />
          </div>

          {error && <div className="text-xs text-rose-500 dark:text-rose-400">{error}</div>}

          <div className="flex justify-end gap-2 pt-2">
            <button
              type="button"
              onClick={onClose}
              className="px-4 py-2 rounded-xl text-sm text-slate-600 dark:text-slate-300 hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer"
            >
              Cancel
            </button>
            <button
              type="submit"
              disabled={saving || !name.trim()}
              className="px-4 py-2 rounded-xl text-sm font-medium bg-emerald-600 hover:bg-emerald-500 disabled:opacity-50 text-white cursor-pointer"
            >
              {saving ? "Saving…" : "Save Profile"}
            </button>
          </div>
        </form>
      </div>
    </div>
  );
}
