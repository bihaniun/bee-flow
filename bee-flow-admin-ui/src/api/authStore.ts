const STORAGE_KEY = "beeflow.admin.token";

type Listener = (token: string | null) => void;

let memoryToken: string | null = null;
const listeners = new Set<Listener>();

function hasSessionStorage(): boolean {
  try {
    return typeof window !== "undefined" && typeof window.sessionStorage !== "undefined";
  } catch {
    return false;
  }
}

export function getAdminToken(): string | null {
  if (hasSessionStorage()) {
    return window.sessionStorage.getItem(STORAGE_KEY);
  }
  return memoryToken;
}

export function setAdminToken(token: string): void {
  const trimmed = token.trim();
  if (!trimmed) {
    clearAdminToken();
    return;
  }
  if (hasSessionStorage()) {
    window.sessionStorage.setItem(STORAGE_KEY, trimmed);
  } else {
    memoryToken = trimmed;
  }
  listeners.forEach((fn) => fn(trimmed));
}

export function clearAdminToken(): void {
  if (hasSessionStorage()) {
    window.sessionStorage.removeItem(STORAGE_KEY);
  } else {
    memoryToken = null;
  }
  listeners.forEach((fn) => fn(null));
}

export function subscribeAuth(listener: Listener): () => void {
  listeners.add(listener);
  return () => {
    listeners.delete(listener);
  };
}

export type JwtClaimsPreview = {
  sub?: string;
  exp?: number;
};

/** Best-effort client-side decode of JWT payload for display only (signature is verified server-side). */
export function decodeJwtClaims(token: string | null): JwtClaimsPreview | null {
  if (!token) return null;
  const parts = token.split(".");
  if (parts.length < 2) return null;
  try {
    const base64 = parts[1].replace(/-/g, "+").replace(/_/g, "/");
    const padded = base64 + "=".repeat((4 - (base64.length % 4)) % 4);
    const json = atob(padded);
    const parsed = JSON.parse(json) as Record<string, unknown>;
    return {
      sub: typeof parsed.sub === "string" ? parsed.sub : undefined,
      exp: typeof parsed.exp === "number" ? parsed.exp : undefined,
    };
  } catch {
    return null;
  }
}
