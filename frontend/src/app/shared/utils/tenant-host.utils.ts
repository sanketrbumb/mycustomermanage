const RESERVED_SUBDOMAINS = new Set([
  "www", "app", "api", "admin", "mail", "smtp", "cdn", "static",
  "assets", "docs", "support", "status", "billing", "auth", "login", "signup"
]);

export function extractSubdomainSlug(hostname: string, baseDomain?: string): string | null {
  const host = (hostname || "").trim().toLowerCase().replace(/\.+$/, "");
  if (!host || /^\d{1,3}(\.\d{1,3}){3}$/.test(host)) return null;

  let candidate: string | null = null;
  const cleanBase = (baseDomain || "").trim().toLowerCase().replace(/\.+$/, "");
  if (cleanBase) {
    if (host === cleanBase) return null;
    const suffix = `.${cleanBase}`;
    if (host.endsWith(suffix)) {
      candidate = host.slice(0, host.length - suffix.length);
    }
  } else if (host.endsWith(".localhost")) {
    candidate = host.slice(0, host.length - ".localhost".length);
  }

  if (!candidate || candidate.includes(".") || RESERVED_SUBDOMAINS.has(candidate)) return null;
  if (!/^[a-z0-9](?:[a-z0-9-]{0,58}[a-z0-9])?$/.test(candidate)) return null;
  return candidate;
}

export function buildTenantWorkspaceUrl(slug: string, baseDomain?: string, path = "/login"): string {
  const cleanSlug = (slug || "").trim().toLowerCase();
  const cleanBase = (baseDomain || "").trim().toLowerCase().replace(/\.+$/, "");
  if (cleanBase && cleanSlug) {
    return `${window.location.protocol}//${cleanSlug}.${cleanBase}${path}`;
  }
  const currentHost = (window.location.hostname || "").toLowerCase();
  if ((currentHost === "localhost" || currentHost.endsWith(".localhost")) && cleanSlug) {
    const port = window.location.port ? `:${window.location.port}` : "";
    return `${window.location.protocol}//${cleanSlug}.localhost${port}${path}`;
  }
  return path;
}
