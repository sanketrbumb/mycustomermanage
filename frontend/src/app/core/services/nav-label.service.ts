import { Injectable, signal } from "@angular/core";
import { HttpClient } from "@angular/common/http";
import { environment } from "../../../environments/environment";
import { catchError, finalize, of, shareReplay, tap } from "rxjs";

interface NavOverride { route: string; label: string; icon?: string; }

/**
 * Loads per-tenant nav label overrides from the backend and exposes
 * a resolve(route, defaultLabel, defaultIcon) helper used by the shell.
 *
 * Call load() once after login. The shell's computed navGroups reads
 * resolved() which reactively updates when overrides are saved.
 */
@Injectable({ providedIn: "root" })
export class NavLabelService {

  private overrides = signal<NavOverride[]>([]);
  private hasLoaded = false;
  private inFlight$: ReturnType<typeof this.http.get<NavOverride[]>> | null = null;

  constructor(private http: HttpClient) {}

  load() {
    if (this.inFlight$) return this.inFlight$;
    const req$ = this.http.get<NavOverride[]>(`${environment.apiUrl}/nav-labels`).pipe(
      tap(data => {
        this.overrides.set(data);
        this.hasLoaded = true;
      }),
      catchError(() => of([])),
      finalize(() => { this.inFlight$ = null; }),
      shareReplay(1)
    );
    this.inFlight$ = req$;
    return req$;
  }

  /** Loads custom labels once per session if they have not been fetched yet. */
  ensureLoaded() {
    return this.hasLoaded ? of(this.overrides()) : this.load();
  }

  /** Clears cached label overrides on logout or tenant switch. */
  clear() {
    this.overrides.set([]);
    this.hasLoaded = false;
    this.inFlight$ = null;
  }

  /** Returns the custom label for a route, falling back to the default */
  label(route: string, defaultLabel: string): string {
    return this.overrides().find(o => o.route === route)?.label ?? defaultLabel;
  }

  /** Returns a singular form of the custom (or default) label for a route. */
  singularLabel(route: string, defaultLabel: string): string {
    const raw = this.label(route, defaultLabel).trim() || defaultLabel.trim();
    return this.singularize(raw);
  }

  private singularize(word: string): string {
    const trimmed = word.trim();
    if (!trimmed) return "";
    const lower = trimmed.toLowerCase();
    if (lower === "people") {
      return trimmed[0] === trimmed[0].toUpperCase() ? "Person" : "person";
    }
    if (lower === "children") {
      return trimmed[0] === trimmed[0].toUpperCase() ? "Child" : "child";
    }
    if (/ies$/i.test(trimmed) && trimmed.length > 3) {
      return trimmed.slice(0, -3) + (trimmed.endsWith("IES") ? "Y" : "y");
    }
    if (/(ss|sh|ch|x|z)es$/i.test(trimmed)) {
      return trimmed.slice(0, -2);
    }
    if (/s$/i.test(trimmed) && !/(ss|us|is)$/i.test(trimmed) && trimmed.length > 1) {
      return trimmed.slice(0, -1);
    }
    return trimmed;
  }

  /** Returns the custom icon for a route, falling back to the default */
  icon(route: string, defaultIcon: string): string {
    return this.overrides().find(o => o.route === route)?.icon ?? defaultIcon;
  }

  /** All current overrides — used by the settings UI */
  all() { return this.overrides(); }

  /** Upsert a label override and refresh the local signal */
  save(route: string, label: string, icon?: string) {
    return this.http.put<{route: string; label: string}>(
      `${environment.apiUrl}/nav-labels`, { route, label, icon }
    ).pipe(
      tap(() => {
        const current = this.overrides().filter(o => o.route !== route);
        this.overrides.set([...current, { route, label, icon }]);
      })
    );
  }

  /** Reset a route to its built-in default */
  reset(route: string) {
    return this.http.delete(
      `${environment.apiUrl}/nav-labels?route=${encodeURIComponent(route)}`
    ).pipe(
      tap(() => this.overrides.set(this.overrides().filter(o => o.route !== route)))
    );
  }
}
