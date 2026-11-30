import { ApiError, NetworkError } from '../api/client';

export const MESSAGES = {
  keyNotRecognised: 'This courier key was not recognised.',
  offline: "Can't reach the shipping service. Check your connection and try again.",
} as const;

/** What to tell the courier about a failed request. */
export function messageFor(error: unknown): string {
  if (error instanceof NetworkError) {
    return MESSAGES.offline;
  }
  if (error instanceof ApiError) {
    if (error.status === 401) {
      return MESSAGES.keyNotRecognised;
    }
    if (error.status >= 500) {
      return 'The shipping service had a problem. Try again in a moment.';
    }
    return error.message;
  }
  return 'Something went wrong. Try again.';
}
