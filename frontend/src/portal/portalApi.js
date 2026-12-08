export class PortalRequestError extends Error {
  constructor(status, message) {
    super(message);
    this.status = status;
  }
}

async function send(path, options) {
  const response = await fetch(path, { ...options, credentials: "same-origin" });
  if (!response.ok) {
    const error = await response.json().catch(() => ({}));
    throw new PortalRequestError(response.status, error.message ?? `Request failed (${response.status}).`);
  }
  return response.status === 204 ? undefined : response.json();
}

export async function portalRequest(path, options = {}) {
  if (!options.method || options.method === "GET" || options.method === "HEAD") {
    return send(path, options);
  }

  const { csrfToken } = await send("/api/auth/csrf");
  const headers = new Headers(options.headers);
  headers.set("X-CSRF-Token", csrfToken);
  return send(path, { ...options, headers });
}

export function signInUrl() {
  return "/login?next=" + encodeURIComponent(window.location.pathname + window.location.search);
}

export function signInDestination() {
  const target = new URLSearchParams(window.location.search).get("next") ?? "/bills";
  if (!target.startsWith("/") || target.startsWith("//") || !URL.canParse(target, location.origin)) return "/bills";

  const url = new URL(target, location.origin);
  const portalPath = /^\/(?:account|services|bills(?:\/(?:return|[\da-f-]{36}))?)?$/i;
  return url.origin === location.origin && portalPath.test(url.pathname) ? url.pathname + url.search : "/bills";
}

export async function billingRequest(path, options) {
  try {
    return await portalRequest(path, options);
  } catch (error) {
    if (error.status === 401) window.location.assign(signInUrl());
    throw error;
  }
}
