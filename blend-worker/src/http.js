export class HttpError extends Error {
  /** [reason] is for the app. "gone" = drop this Blend from the phone. */
  constructor(status, message, reason) {
    super(message);
    this.status = status;
    this.reason = reason;
  }
}

export function json(data, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" },
  });
}

export function text(s) {
  return new Response(s, { headers: { "content-type": "text/plain; charset=utf-8" } });
}
