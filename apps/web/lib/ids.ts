import { ApiError } from "./http";

const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/**
 * An id from a route param or a form, checked before it goes into a service URL. Every Balaio id is
 * a UUID; anything else ("..", a path) is reported as not found and never sent.
 */
export function idSegment(id: string): string {
  if (!UUID.test(id)) throw new ApiError(404, "not-found", `${JSON.stringify(id)} is not an id`);
  return id;
}
