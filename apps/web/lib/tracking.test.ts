import { describe, expect, it } from "vitest";
import {
  applyMessage,
  describeEvent,
  isFinished,
  failuresAfterClose,
  isTrackingCode,
  mergeView,
  nextStep,
  trackingSocketUrl,
} from "./tracking";
import type { TrackingView } from "./types";

const view = (overrides: Partial<TrackingView> = {}): TrackingView => ({
  trackingCode: "BLKXURZSEVBK",
  status: "PICKED_UP",
  sellerName: "Casa Aroma (sample)",
  destination: { city: "Curitiba", state: "PR" },
  items: [{ title: "Café", quantity: 2 }],
  timeline: [],
  updatedAt: "2026-11-30T12:00:00Z",
  ...overrides,
});

const point = (recordedAt: string) => ({ lat: -25.4284, lng: -49.2733, accuracyM: 12, recordedAt });

describe("applyMessage", () => {
  it("takes a newer snapshot or status", () => {
    const newer = view({ status: "DELIVERED", updatedAt: "2026-11-30T12:05:00Z" });
    expect(applyMessage(view(), JSON.stringify({ type: "status", shipment: newer }))).toEqual(newer);
    expect(applyMessage(view(), JSON.stringify({ type: "snapshot", shipment: newer }))).toEqual(newer);
  });

  it("keeps the current view when a status arrives older than it (pushed before the snapshot)", () => {
    const current = view({ status: "PICKED_UP", updatedAt: "2026-11-30T12:05:00Z" });
    const older = view({ status: "ASSIGNED", updatedAt: "2026-11-30T12:01:00Z" });
    expect(applyMessage(current, JSON.stringify({ type: "snapshot", shipment: older }))).toBe(current);
  });

  it("moves the position only forward and only while the package is on its way", () => {
    const at = view({ currentPosition: point("2026-11-30T12:01:00Z") });
    const moved = applyMessage(at, JSON.stringify({ type: "position", position: point("2026-11-30T12:02:00Z") }));
    expect(moved.currentPosition?.recordedAt).toBe("2026-11-30T12:02:00Z");

    expect(applyMessage(moved, JSON.stringify({ type: "position", position: point("2026-11-30T12:00:30Z") }))).toBe(moved);

    const delivered = view({ status: "DELIVERED" });
    expect(applyMessage(delivered, JSON.stringify({ type: "position", position: point("2026-11-30T12:03:00Z") }))).toBe(
      delivered,
    );
  });

  it("sets the first position", () => {
    const next = applyMessage(view(), JSON.stringify({ type: "position", position: point("2026-11-30T12:02:00Z") }));
    expect(next.currentPosition).toEqual(point("2026-11-30T12:02:00Z"));
  });

  it("ignores messages it cannot read", () => {
    const current = view();
    expect(applyMessage(current, "not json")).toBe(current);
    expect(applyMessage(current, JSON.stringify({ type: "hello" }))).toBe(current);
    expect(applyMessage(current, JSON.stringify({ type: "status" }))).toBe(current);
    expect(applyMessage(current, JSON.stringify({ type: "position", position: { lat: "x" } }))).toBe(current);
    expect(applyMessage(current, "null")).toBe(current);
  });

  it("ignores a view of another package", () => {
    const current = view();
    const other = view({ trackingCode: "BLZZZZZZZZZZ", updatedAt: "2026-11-30T13:00:00Z" });
    expect(applyMessage(current, JSON.stringify({ type: "status", shipment: other }))).toBe(current);
  });
});

describe("nextStep", () => {
  it("stops on an unknown code or a finished package", () => {
    expect(nextStep({ code: 4404, failures: 1, finished: false })).toEqual({ kind: "stop" });
    expect(nextStep({ code: 1000, failures: 0, finished: true })).toEqual({ kind: "stop" });
    expect(nextStep({ code: 1006, failures: 2, finished: true })).toEqual({ kind: "stop" });
  });

  it("backs off exponentially up to 30 s and polls from the third failure", () => {
    const step = (failures: number) => nextStep({ code: 1006, failures, finished: false });
    expect(step(1)).toEqual({ kind: "retry", delayMs: 1000, poll: false });
    expect(step(2)).toEqual({ kind: "retry", delayMs: 2000, poll: false });
    expect(step(3)).toEqual({ kind: "retry", delayMs: 4000, poll: true });
    expect(step(10)).toEqual({ kind: "retry", delayMs: 30_000, poll: true });
  });
});

describe("trackingSocketUrl", () => {
  it("throws on a base that is not a URL, which the component treats as a failed connection", () => {
    expect(() => trackingSocketUrl("localhost:8422 oops", "BLKXURZSEVBK")).toThrow();
  });

  it("keeps a path prefix in the base, for shipping behind a proxy path", () => {
    expect(trackingSocketUrl("https://shop.example/shipping", "BLKXURZSEVBK")).toBe(
      "wss://shop.example/shipping/ws/tracking/BLKXURZSEVBK",
    );
    expect(trackingSocketUrl("https://shop.example/shipping/", "BLKXURZSEVBK")).toBe(
      "wss://shop.example/shipping/ws/tracking/BLKXURZSEVBK",
    );
  });

  it("swaps the scheme and appends the code", () => {
    expect(trackingSocketUrl("http://localhost:8422", "BLKXURZSEVBK")).toBe("ws://localhost:8422/ws/tracking/BLKXURZSEVBK");
    expect(trackingSocketUrl("https://ship.example/", "BLKXURZSEVBK")).toBe("wss://ship.example/ws/tracking/BLKXURZSEVBK");
  });
});

describe("isTrackingCode", () => {
  it("accepts BL plus 10 characters without 0, O, 1 or I", () => {
    expect(isTrackingCode("BLKXURZSEVBK")).toBe(true);
    expect(isTrackingCode("BL0XURZSEVBK")).toBe(false);
    expect(isTrackingCode("blkxurzsevbk")).toBe(false);
    expect(isTrackingCode("BLKXURZSEVB")).toBe(false);
    expect(isTrackingCode("../admin")).toBe(false);
  });
});

describe("mergeView", () => {
  it("keeps the newer read, so a slow poll never undoes a pushed status", () => {
    const pushed = view({ status: "DELIVERED", updatedAt: "2026-11-30T12:05:00Z" });
    const polled = view({ status: "PICKED_UP", updatedAt: "2026-11-30T12:04:00Z" });
    expect(mergeView(pushed, polled)).toBe(pushed);
    expect(mergeView(polled, pushed)).toBe(pushed);
  });
});

describe("mergeView and positions", () => {
  it("keeps a newer GPS point when a late poll brings the same status with an older one", () => {
    const pushed = view({ currentPosition: point("2026-11-30T12:03:00Z") });
    const polled = view({ currentPosition: point("2026-11-30T12:01:00Z") });
    expect(mergeView(pushed, polled).currentPosition?.recordedAt).toBe("2026-11-30T12:03:00Z");
  });

  it("drops the point once the package is no longer on its way", () => {
    const pushed = view({ currentPosition: point("2026-11-30T12:03:00Z") });
    const delivered = view({ status: "DELIVERED", updatedAt: "2026-11-30T12:05:00Z" });
    expect(mergeView(pushed, delivered).currentPosition).toBeUndefined();
  });
});

describe("failuresAfterClose", () => {
  it("starts over only after a socket that stayed up", () => {
    expect(failuresAfterClose({ previous: 4, received: true, openMs: 60_000 })).toBe(1);
  });

  it("keeps counting when a socket drops right after its snapshot, so the backoff still grows", () => {
    expect(failuresAfterClose({ previous: 2, received: true, openMs: 500 })).toBe(3);
    expect(failuresAfterClose({ previous: 2, received: false, openMs: 0 })).toBe(3);
  });
});

describe("describeEvent", () => {
  it("names the status and explains a failed delivery", () => {
    expect(describeEvent({ status: "PICKED_UP" })).toBe("On its way");
    expect(describeEvent({ status: "DELIVERY_FAILED", note: "RECIPIENT_ABSENT" })).toBe(
      "Delivery failed: nobody was there to receive it",
    );
    expect(describeEvent({ status: "DELIVERY_FAILED", note: "LOST_IN_RAIN" })).toBe("Delivery failed: lost in rain");
  });

  it("explains what a refund did to the package", () => {
    expect(describeEvent({ status: "CANCELLED", note: "ORDER_REFUNDED" })).toBe("Cancelled: the order was refunded");
    expect(describeEvent({ status: "PICKED_UP", note: "RETURN_TO_SELLER" })).toBe(
      "On its way: the order was refunded, so the package goes back to the seller",
    );
  });

  it("treats a cancelled package as finished", () => {
    expect(isFinished("CANCELLED")).toBe(true);
    expect(isFinished("PICKED_UP")).toBe(false);
  });
});
