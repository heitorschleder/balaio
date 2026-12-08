"use client";

import { useEffect, useRef, useState } from "react";
import { CopyButton, type IconComponent, Notice, SandboxTag, StatusBadge, type Tone } from "@heitorschleder/trama";
import { Package, PackageCheck, PackageMinus, PackageX, Truck, UserCheck } from "lucide-react";
import { SANDBOX_GPS_DESCRIPTION } from "@/lib/sandbox";
import { formatDateTime } from "@/lib/dates";
import {
  applyMessage,
  describeEvent,
  failuresAfterClose,
  isFinished,
  mergeView,
  nextStep,
  POLL_INTERVAL_MS,
  STATUS_LABELS,
  trackingSocketUrl,
} from "@/lib/tracking";
import type { ShipmentStatus, TrackingView } from "@/lib/types";
import styles from "./tracking.module.css";

/**
 * "idle" (until the first message or failure) renders nothing: the server cannot know whether the
 * browser will run the socket, and the snapshot follows the connection within milliseconds.
 */
type Connection = "idle" | "live" | "reconnecting" | "polling" | "stopped";

const TONES: Record<ShipmentStatus, Tone> = {
  READY_FOR_PICKUP: "neutral",
  ASSIGNED: "info",
  PICKED_UP: "info",
  DELIVERED: "success",
  DELIVERY_FAILED: "danger",
  CANCELLED: "neutral",
};

const ICONS: Record<ShipmentStatus, IconComponent> = {
  READY_FOR_PICKUP: Package,
  ASSIGNED: UserCheck,
  PICKED_UP: Truck,
  DELIVERED: PackageCheck,
  DELIVERY_FAILED: PackageX,
  CANCELLED: PackageMinus,
};

const CONNECTION_TEXT: Record<Exclude<Connection, "idle" | "stopped">, string> = {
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
  const [connection, setConnection] = useState<Connection>("idle");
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
        if (stopped) return;
        if (response.status === 404) {
          // The code is gone (like a socket closed with 4404): polling again would never help.
          stop();
          return;
        }
        if (!response.ok) return;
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
      const openedAt = Date.now();
      const closed = (code: number) => {
        if (stopped) return;
        failures = failuresAfterClose({ previous: failures, received, openMs: Date.now() - openedAt });
        const step = nextStep({ code, failures, finished: isFinished(latest.current.status) });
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

      let ws: WebSocket;
      try {
        ws = new WebSocket(trackingSocketUrl(publicUrl, code));
      } catch {
        // A bad SHIPPING_PUBLIC_URL, or ws: from an https: page: handled like a dropped connection.
        // Deferred: the first attempt runs inside the effect, which must not set state synchronously.
        retry = setTimeout(() => closed(1006), 0);
        return;
      }
      socket = ws;
      ws.onmessage = (event) => {
        if (!received) {
          received = true;
          stopPolling();
          setConnection("live");
        }
        if (typeof event.data === "string") update(applyMessage(latest.current, event.data));
        if (isFinished(latest.current.status)) {
          stop();
          ws.close();
        }
      };
      ws.onclose = (event) => closed(event.code);
    };

    connect();
    // In development, strict mode runs this effect twice: the first socket is closed while still
    // connecting, and the browser logs "closed before the connection is established". Harmless.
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
        <StatusBadge label={STATUS_LABELS[view.status] ?? view.status} tone={TONES[view.status] ?? "neutral"} icon={ICONS[view.status]} />
      </div>
      <div className={styles.code}>
        <span className="tr-muted">Tracking code</span>
        <code>{code}</code>
        <CopyButton value={code} label="Copy" />
      </div>
      <p className="tr-muted">
        {view.items.map((item) => `${item.quantity} × ${item.title}`).join(", ")} · to {view.destination.city},{" "}
        {view.destination.state}
      </p>

      {/* Status changes are the news here; the badge and the timeline alone are silent to screen readers. */}
      <p className="tr-visually-hidden" aria-live="polite">
        {view.status !== initial.status ? `Package from ${view.sellerName}: ${describeEvent(view.timeline.at(-1) ?? { status: view.status })}` : ""}
      </p>
      <p className={styles.connection} role="status">
        {connection === "idle"
          ? ""
          : connection === "stopped"
          ? finished
            ? ""
            : "Live updates stopped. Reload the page to check again."
          : CONNECTION_TEXT[connection]}
      </p>

      {view.returnToSeller && (
        <Notice tone="info">The order was refunded. This package goes back to {view.sellerName}.</Notice>
      )}

      {position && (
        <p className={styles.position}>
          <SandboxTag description={SANDBOX_GPS_DESCRIPTION} /> Last GPS point{" "}
          <span className="tr-num">
            {position.lat.toFixed(5)}, {position.lng.toFixed(5)}
          </span>
          {position.accuracyM != null && <> (±{Math.round(position.accuracyM)} m)</>}, recorded{" "}
          {formatDateTime(position.recordedAt, { seconds: true, timeZone })}
        </p>
      )}

      <ol className={styles.timeline} aria-label="Tracking history, newest first">
        {timeline.map((event) => (
          <li key={`${event.status}-${event.at}`}>
            <span>{describeEvent(event)}</span>
            <time dateTime={event.at} className="tr-muted">
              {formatDateTime(event.at, { timeZone })}
            </time>
          </li>
        ))}
      </ol>
    </section>
  );
}
