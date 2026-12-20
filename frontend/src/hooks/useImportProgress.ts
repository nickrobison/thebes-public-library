"use client";

import { useEffect, useState } from "react";

export interface WorkflowStageEvent {
  jobId: string;
  stage: string;
  status: string;
  detail: string | null;
  timestamp: string;
}

export interface ImportProgress {
  events: WorkflowStageEvent[];
  latest: WorkflowStageEvent | null;
  status: string | null;
  stage: string | null;
  detail: string | null;
  error: string | null;
  connected: boolean;
}

const TERMINAL_STATUSES = new Set(["COMPLETED", "FAILED"]);

/**
 * Subscribes to live workflow stage updates for an import job.
 * Reconnects are intentionally left to a fresh mount/import id; terminal
 * events and protocol errors close the socket.
 */
export function useImportProgress(importId: string | null): ImportProgress {
  const [events, setEvents] = useState<WorkflowStageEvent[]>([]);
  const [connected, setConnected] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    setEvents([]);
    setConnected(false);
    setError(null);
    if (!importId || typeof WebSocket === "undefined") {
      return;
    }

    let active = true;
    let socket: WebSocket;
    const protocol = window.location.protocol === "https:" ? "wss:" : "ws:";
    const url = `${protocol}//${window.location.host}/api/v1/imports/${encodeURIComponent(importId)}/stream`;

    try {
      socket = new WebSocket(url);
    } catch {
      setError("Unable to open workflow status connection");
      return;
    }

    const closeSocket = () => {
      if (socket.readyState === WebSocket.OPEN || socket.readyState === WebSocket.CONNECTING) {
        socket.close();
      }
    };

    socket.onopen = () => {
      if (active) setConnected(true);
    };
    socket.onmessage = (message) => {
      if (!active) return;
      try {
        const data = JSON.parse(String(message.data)) as Partial<WorkflowStageEvent> & { error?: string };
        if (typeof data.error === "string") {
          setError(data.error);
          closeSocket();
          return;
        }
        if (typeof data.status !== "string") {
          setError("Invalid workflow status message");
          return;
        }
        const event: WorkflowStageEvent = {
          jobId: typeof data.jobId === "string" ? data.jobId : importId,
          stage: typeof data.stage === "string" ? data.stage : "",
          status: data.status,
          detail: typeof data.detail === "string" ? data.detail : null,
          timestamp: typeof data.timestamp === "string" ? data.timestamp : new Date().toISOString(),
        };
        setEvents((previous) => [...previous, event]);
        if (TERMINAL_STATUSES.has(event.status)) {
          closeSocket();
        }
      } catch {
        setError("Invalid workflow status message");
      }
    };
    socket.onerror = () => {
      if (active) setError((previous) => previous ?? "Workflow status connection error");
    };
    socket.onclose = () => {
      if (active) setConnected(false);
    };

    return () => {
      active = false;
      closeSocket();
    };
  }, [importId]);

  const latest = events.length > 0 ? events[events.length - 1] : null;
  return {
    events,
    latest,
    status: latest?.status ?? null,
    stage: latest?.stage ?? null,
    detail: latest?.detail ?? null,
    error,
    connected,
  };
}
