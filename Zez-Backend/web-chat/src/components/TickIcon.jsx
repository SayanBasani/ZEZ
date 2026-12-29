import React from "react";
import { Check, CheckCheck, Clock } from "lucide-react";

export default function TickIcon({ status, className = "" }) {
  if (status === "pending") {
    return <Clock className={`w-3.5 h-3.5 text-slate-400 shrink-0 ${className}`} aria-label="Sending" />;
  }
  if (status === "read" || status === "seen") {
    return <CheckCheck className={`w-4 h-4 text-sky-400 shrink-0 ${className}`} aria-label="Read" />;
  }
  if (status === "delivered") {
    return <CheckCheck className={`w-4 h-4 text-slate-400 shrink-0 ${className}`} aria-label="Delivered" />;
  }
  return <Check className={`w-3.5 h-3.5 text-slate-400 shrink-0 ${className}`} aria-label="Sent" />;
}
