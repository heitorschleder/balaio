/**
 * Sandbox GPS. Balaio has no geocoder and the app does not read the device location, so a package
 * on its way follows a simulated route: from the capital of the destination state, in a straight line
 * toward a point 1 to 3 km away, about 40 m per tick. The route depends only on the shipment id, so it
 * is the same after an app restart. The UI labels it "Sandbox GPS".
 */

export type LatLng = { lat: number; lng: number };

/** Capitals of the 27 federative units, the start of every sandbox route in that state. */
const CAPITALS: Record<string, LatLng> = {
  AC: { lat: -9.9747, lng: -67.8243 },
  AL: { lat: -9.6658, lng: -35.7353 },
  AM: { lat: -3.119, lng: -60.0217 },
  AP: { lat: 0.0349, lng: -51.0694 },
  BA: { lat: -12.9777, lng: -38.5016 },
  CE: { lat: -3.7319, lng: -38.5267 },
  DF: { lat: -15.7939, lng: -47.8828 },
  ES: { lat: -20.3155, lng: -40.3128 },
  GO: { lat: -16.6869, lng: -49.2648 },
  MA: { lat: -2.5307, lng: -44.3068 },
  MG: { lat: -19.9167, lng: -43.9345 },
  MS: { lat: -20.4697, lng: -54.6201 },
  MT: { lat: -15.6014, lng: -56.0979 },
  PA: { lat: -1.4558, lng: -48.4902 },
  PB: { lat: -7.1195, lng: -34.845 },
  PE: { lat: -8.0476, lng: -34.877 },
  PI: { lat: -5.092, lng: -42.8038 },
  PR: { lat: -25.4284, lng: -49.2733 },
  RJ: { lat: -22.9068, lng: -43.1729 },
  RN: { lat: -5.7945, lng: -35.211 },
  RO: { lat: -8.7612, lng: -63.9004 },
  RR: { lat: 2.8235, lng: -60.6758 },
  RS: { lat: -30.0346, lng: -51.2177 },
  SC: { lat: -27.5954, lng: -48.548 },
  SE: { lat: -10.9472, lng: -37.0731 },
  SP: { lat: -23.5505, lng: -46.6333 },
  TO: { lat: -10.2491, lng: -48.3243 },
};

const STEP_M = 40;
const EARTH_RADIUS_M = 6_371_000;
const toRad = (deg: number) => (deg * Math.PI) / 180;

/** FNV-1a, 32 bits: a stable number from the shipment id. */
function hash(text: string): number {
  let h = 0x811c9dc5;
  for (let i = 0; i < text.length; i++) {
    h ^= text.charCodeAt(i);
    h = Math.imul(h, 0x01000193);
  }
  return h >>> 0;
}

export function sandboxRoute(shipmentId: string, state: string): (tick: number) => LatLng {
  const start = CAPITALS[state.toUpperCase()] ?? CAPITALS.SP;
  const h = hash(shipmentId);
  const bearing = toRad(h % 360);
  const lengthM = 1000 + ((h >>> 9) % 2001);
  const metresPerDegLat = (Math.PI / 180) * EARTH_RADIUS_M;
  const metresPerDegLng = metresPerDegLat * Math.cos(toRad(start.lat));
  return (tick) => {
    const travelled = Math.min(Math.max(tick, 0) * STEP_M, lengthM);
    return {
      lat: start.lat + (travelled * Math.cos(bearing)) / metresPerDegLat,
      lng: start.lng + (travelled * Math.sin(bearing)) / metresPerDegLng,
    };
  };
}

/** Great-circle distance in metres (haversine). */
export function distanceM(a: LatLng, b: LatLng): number {
  const dLat = toRad(b.lat - a.lat);
  const dLng = toRad(b.lng - a.lng);
  const s = Math.sin(dLat / 2) ** 2 + Math.cos(toRad(a.lat)) * Math.cos(toRad(b.lat)) * Math.sin(dLng / 2) ** 2;
  return 2 * EARTH_RADIUS_M * Math.asin(Math.sqrt(s));
}
