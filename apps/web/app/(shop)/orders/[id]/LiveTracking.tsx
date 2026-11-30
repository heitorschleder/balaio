"use client";

import { useEffect, useRef, useState } from "react";
import { CopyButton } from "@/components/CopyButton";
import { SandboxTag } from "@/components/SandboxTag";
import { StatusBadge, type Tone } from "@/components/StatusBadge";
import { formatDateTime } from "@/lib/dates";
import {
  applyMessage,
  describeEvent,
  isFinished,
  mergeView,
  nextStep,
  POLL_INTERVAL_MS,
  STATUS_LABELS,
  trackingSocketUrl,
} from "@/lib/tracking";
import type { ShipmentStatus, TrackingView } from "@/lib/types";
import styles from "./tracking.module.css";

type Connection = "connecting" | "live" | "reconnecting" | "polling" | "stopped";

const TONES: Record<ShipmentStatus, Tone> = {
  READY_FOR_PICKUP: "neutral",
  ASSIGNED: "info",
  PICKED_UP: "info",
  DELIVERED: "success",
  DELIVERY_FAILED: "danger",
};

const CONNECTION_TEXT: Record<Exclude<Connection, "stopped">, string> = {
  connecting: "Connecting to live updates…",
  live: "Live: changes appear here as they happen.",
  reconnecting: "Connection lost. Reconnecting…",
  polling: `Live updates are unavailable; checking every ${POLL_INTERVAL_MS / 1000} seconds.`,
};

/**
 * One seller package, kept current over the shipping socket (ADR 0009, ADR 0011). Reconnects with
 * backoff; after three failed connections it also polls the web app until the socket works again.
 */
export function LiveTracking({
  initial,
  publicUrl,
  timeZone,
}: {
  initial: TrackingView;
  publicUrl: string;
  timeZone: string;
}) {
  const [view, setView] = useState(initial);
  const [connection, setConnection] = useState<Connection>(isFinished(initial.status) ? "stopped" : "connecting");
  const latest = useRef(initial);
  const code = initial.trackingCode;
  const startedFinished = isFinished(initial.status);

  useEffect(() => {
    if (startedFinished) return;
    let socket: WebSocket | undefined;
    let retry: ReturnType<typeof setTimeout> | undefined;
    let poll: ReturnType<typeof setInterval> | undefined;
    let failures = 0;
    let stopped = false;

    const update = (next: TrackingView) => {
      latest.current = next;
      setView(next);
    };
    const stopPolling = () => {
      clearInterval(poll);
      poll = undefined;
    };
    const stop = () => {
      stopped = true;
      stopPolling();
      clearTimeout(retry);
      setConnection("stopped");
    };

    const readOnce = async () => {
      try {
        const response = await fetch(`/api/tracking/${code}`, { cache: "no-store" });
        if (stopped || !response.ok) return;
        update(mergeView(latest.current, (await response.json()) as TrackingView));
        if (isFinished(latest.current.status)) {
          socket?.close();
          stop();
        }
      } catch {
        // The next interval tries again; the line above the timeline already says updates are degraded.
      }
    };

    const connect = () => {
      let received = false;
      const ws = new WebSocket(trackingSocketUrl(publicUrl, code));
      socket = ws;
      ws.onmessage = (event) => {
        if (!received) {
          received = true;
          failures = 0;
          stopPolling();
          setConnection("live");
        }
        if (typeof event.data === "string") update(applyMessage(latest.current, event.data));
      };
      ws.onclose = (event) => {
        if (stopped) return;
        failures = received ? 1 : failures + 1;
        const step = nextStep({ code: event.code, failures, finished: isFinished(latest.current.status) });
        if (step.kind === "stop") {
          stop();
          return;
        }
        setConnection(step.poll ? "polling" : "reconnecting");
        if (step.poll && !poll) {
          void readOnce();
          poll = setInterval(readOnce, POLL_INTERVAL_MS);
        }
        retry = setTimeout(connect, step.delayMs);
      };
    };

    connect();
    return () => {
      stopped = true;
      stopPolling();
      clearTimeout(retry);
      socket?.close();
    };
  }, [code, publicUrl, startedFinished]);

  const finished = isFinished(view.status);
  const timeline = [...view.timeline].reverse();
  const position = view.status === "PICKED_UP" ? view.currentPosition : undefined;

  return (
    <section className={styles.shipment} aria-labelledby={`shipment-${code}`}>
      <div className={styles.head}>
        <h3 id={`shipment-${code}`}>Package from {view.sellerName}</h3>
        <StatusBadge label={STATUS_LABELS[view.status] ?? view.status} tone={TONES[view.status] ?? "neutral"} />
      </div>
      <div className={styles.code}>
        <span className="muted">Tracking code</span>
        <code>{code}</code>
        <CopyButton value={code} label="Copy" />
      </div>
      <p className="muted">
        {view.items.map((item) => `${item.quantity} × ${item.title}`).join(", ")} · to {view.destination.city},{" "}
        {view.destination.state}
      </p>

      <p className={styles.connection} role="status">
        {connection === "stopped"
          ? finished
            ? ""
            : "Live updates stopped. Reload the page to check again."
          : CONNECTION_TEXT[connection]}
      </p>

      {position && (
        <p className={styles.position}>
          <SandboxTag /> Last GPS point{" "}
          <span className="num">
            {position.lat.toFixed(5)}, {position.lng.toFixed(5)}
          </span>
          {position.accuracyM != null && <> (±{Math.round(position.accuracyM)} m)</>}, recorded{" "}
          {formatDateTime(position.recordedAt, { seconds: true, timeZone })}
        </p>
      )}

      <ol className={styles.timeline} aria-label={`Tracking history, newest first`}>
        {timeline.map((event) => (
          <li key={`${event.status}-${event.at}`}>
            <span>{describeEvent(event)}</span>
            <time dateTime={event.at} className="muted">
              {formatDateTime(event.at, { timeZone })}
            </time>
          </li>
        ))}
      </ol>
    </section>
  );
}
