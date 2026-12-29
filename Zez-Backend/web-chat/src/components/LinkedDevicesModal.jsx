import React, { useCallback, useEffect, useState } from "react";
import { Laptop, LogOut, X } from "lucide-react";
import { apiFetch, formatTime } from "../lib/api.js";

export default function LinkedDevicesModal({ onClose, onSessionRevoked }) {
  const [devices, setDevices] = useState([]);
  const [loading, setLoading] = useState(true);

  const loadDevices = useCallback(async () => {
    setLoading(true);
    try {
      const { res, data } = await apiFetch("/api/chat/web/devices");
      if (res.ok && Array.isArray(data?.devices)) {
        setDevices(data.devices);
      } else {
        setDevices([]);
      }
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    loadDevices();
  }, [loadDevices]);

  const handleRevoke = async (device) => {
    await apiFetch(`/api/chat/web/devices/${encodeURIComponent(device.id)}/revoke`, {
      method: "POST",
    });
    if (device.isCurrent) {
      onClose();
      onSessionRevoked?.("Logged out.");
    } else {
      loadDevices();
    }
  };

  const handleRevokeAll = async () => {
    await apiFetch("/api/chat/web/devices/revoke-all", { method: "POST" });
    onClose();
    onSessionRevoked?.("All linked web sessions logged out.");
  };

  return (
    <div className="fixed inset-0 z-50 bg-black/60 backdrop-blur-sm flex items-center justify-center p-4">
      <div className="w-full max-w-md rounded-2xl bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-800 shadow-2xl overflow-hidden">
        <div className="px-5 py-4 border-b border-slate-200 dark:border-slate-800 flex items-center justify-between">
          <h2 className="text-base font-semibold text-slate-900 dark:text-white">Linked Devices</h2>
          <button
            type="button"
            onClick={onClose}
            className="p-1.5 rounded-lg text-slate-500 hover:text-slate-900 dark:text-slate-400 dark:hover:text-white hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer"
          >
            <X className="w-4 h-4" />
          </button>
        </div>

        <div className="p-5 space-y-3 max-h-[60vh] overflow-y-auto chat-scroll">
          {loading ? (
            <div className="text-sm text-slate-500 dark:text-slate-400 text-center py-6">Loading active sessions…</div>
          ) : devices.length === 0 ? (
            <div className="text-sm text-slate-500 dark:text-slate-400 text-center py-6">No active linked browsers.</div>
          ) : (
            devices.map((d) => (
              <div
                key={d.id}
                className="flex items-center justify-between gap-3 rounded-xl bg-slate-50 dark:bg-slate-950/70 border border-slate-200 dark:border-slate-800 p-3"
              >
                <div className="flex items-center gap-3 min-w-0">
                  <div className="w-9 h-9 rounded-lg bg-slate-200 dark:bg-slate-800 flex items-center justify-center text-emerald-600 dark:text-emerald-400 shrink-0">
                    <Laptop className="w-4 h-4" />
                  </div>
                  <div className="min-w-0">
                    <div className="text-sm font-medium text-slate-900 dark:text-white truncate">
                      {d.browserLabel}
                      {d.isCurrent && (
                        <span className="ml-1.5 text-[10px] rounded bg-emerald-500/20 text-emerald-700 dark:text-emerald-300 px-1.5 py-0.5">
                          This browser
                        </span>
                      )}
                    </div>
                    <div className="text-[11px] text-slate-500 dark:text-slate-400">
                      Last active {formatTime(d.lastActiveAt || d.createdAt)}
                    </div>
                  </div>
                </div>
                <button
                  type="button"
                  onClick={() => handleRevoke(d)}
                  className="shrink-0 inline-flex items-center gap-1 rounded-lg bg-rose-500/10 hover:bg-rose-500/20 border border-rose-500/20 px-2.5 py-1.5 text-xs text-rose-600 dark:text-rose-400 cursor-pointer"
                >
                  <LogOut className="w-3.5 h-3.5" />
                  Log out
                </button>
              </div>
            ))
          )}
        </div>

        <div className="px-5 py-3 border-t border-slate-200 dark:border-slate-800 flex items-center justify-between">
          <button
            type="button"
            onClick={handleRevokeAll}
            className="text-xs font-medium text-rose-600 dark:text-rose-400 hover:text-rose-500 dark:hover:text-rose-300 cursor-pointer"
          >
            Log out all browsers
          </button>
          <button
            type="button"
            onClick={onClose}
            className="px-4 py-1.5 rounded-xl text-xs font-medium text-slate-600 dark:text-slate-300 hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer"
          >
            Close
          </button>
        </div>
      </div>
    </div>
  );
}
