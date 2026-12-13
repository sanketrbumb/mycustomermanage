import { Injectable, NgZone, OnDestroy } from "@angular/core";
import { HttpClient } from "@angular/common/http";
import { MatSnackBar } from "@angular/material/snack-bar";
import { environment } from "../../../environments/environment";

/**
 * Browser inactivity monitor. The browser timer provides prompt UX while the
 * backend independently enforces the same timeout using a server-side session.
 * Only real browser activity sends a throttled heartbeat; background API polling
 * therefore cannot keep an unattended session alive.
 */
@Injectable({ providedIn: "root" })
export class IdleService implements OnDestroy {
  private logoutCallback: (() => void) | null = null;
  private timeoutMs = 60 * 60 * 1000;
  private warnBeforeMs = 60 * 1000;
  private idleTimer: ReturnType<typeof setTimeout> | null = null;
  private warnTimer: ReturnType<typeof setTimeout> | null = null;
  private warningShown = false;
  private running = false;
  private lastActivityAt = 0;
  private lastHeartbeatAt = 0;
  private readonly heartbeatIntervalMs = 30 * 1000;
  private readonly storageKey = "crm_last_activity_at";

  private readonly activityHandler = () => this.onActivity();
  private readonly visibilityHandler = () => {
    if (document.visibilityState !== "visible") return;
    if (this.running && Date.now() - this.lastActivityAt >= this.timeoutMs) {
      this.triggerLogout();
      return;
    }
    this.onActivity();
  };
  private readonly storageHandler = (event: StorageEvent) => {
    if (event.key === "jwt_token" && event.newValue === null && this.running) {
      this.zone.run(() => {
        this.stop();
        this.logoutCallback?.();
      });
      return;
    }
    if (event.key === this.storageKey && event.newValue) {
      const sharedActivityAt = Number(event.newValue);
      if (Number.isFinite(sharedActivityAt) && sharedActivityAt > this.lastActivityAt) {
        this.lastActivityAt = sharedActivityAt;
        if (this.warningShown) {
          this.warningShown = false;
          this.zone.run(() => this.snack.dismiss());
        }
        this.zone.runOutsideAngular(() => this.scheduleFromLastActivity());
      }
    }
  };
  private readonly activityEvents = [
    "mousemove", "mousedown", "keydown", "scroll", "touchstart", "click", "pointerdown",
  ];

  constructor(
    private zone: NgZone,
    private snack: MatSnackBar,
    private http: HttpClient,
  ) {}

  setLogoutCallback(fn: () => void) { this.logoutCallback = fn; }

  start(idleTimeoutMinutes: number) {
    this.stop();
    const minutes = Number.isFinite(idleTimeoutMinutes) && idleTimeoutMinutes >= 1
      ? Math.min(Math.floor(idleTimeoutMinutes), 1440) : 60;
    this.timeoutMs = minutes * 60 * 1000;
    this.running = true;

    const saved = Number(localStorage.getItem(this.storageKey));
    this.lastActivityAt = Number.isFinite(saved) && saved > 0 ? saved : Date.now();
    this.lastHeartbeatAt = 0;

    this.zone.runOutsideAngular(() => {
      this.activityEvents.forEach(evt => window.addEventListener(evt, this.activityHandler, { passive: true }));
      document.addEventListener("visibilitychange", this.visibilityHandler);
      window.addEventListener("storage", this.storageHandler);
      this.scheduleFromLastActivity();
    });
  }

  stop() {
    this.running = false;
    this.warningShown = false;
    this.clearTimers();
    this.activityEvents.forEach(evt => window.removeEventListener(evt, this.activityHandler));
    document.removeEventListener("visibilitychange", this.visibilityHandler);
    window.removeEventListener("storage", this.storageHandler);
    this.zone.run(() => this.snack.dismiss());
  }

  private onActivity() {
    if (!this.running) return;
    const now = Date.now();
    this.lastActivityAt = now;
    localStorage.setItem(this.storageKey, String(now));

    if (this.warningShown) {
      this.warningShown = false;
      this.zone.run(() => this.snack.dismiss());
    }
    this.scheduleFromLastActivity();

    // Throttle heartbeat requests. Activity, not arbitrary API traffic, is what
    // advances the server-side inactivity clock.
    if (now - this.lastHeartbeatAt >= this.heartbeatIntervalMs) {
      this.lastHeartbeatAt = now;
      this.http.post(`${environment.apiUrl}/auth/activity`, {}).subscribe({ error: () => { /* 401 interceptor logs out */ } });
    }
  }

  private scheduleFromLastActivity() {
    this.clearTimers();
    const remaining = this.timeoutMs - (Date.now() - this.lastActivityAt);
    if (remaining <= 0) {
      this.triggerLogout();
      return;
    }
    const warnDelay = Math.max(remaining - this.warnBeforeMs, 0);
    this.warnTimer = setTimeout(() => this.showWarning(), warnDelay);
    this.idleTimer = setTimeout(() => this.triggerLogout(), remaining);
  }

  private showWarning() {
    if (!this.running) return;
    this.warningShown = true;
    this.zone.run(() => {
      this.snack.open(
        "You'll be signed out shortly due to inactivity. Select 'Stay signed in' or interact with the page to continue.",
        "Stay signed in",
        { duration: this.warnBeforeMs }
      ).onAction().subscribe(() => this.onActivity());
    });
  }

  private triggerLogout() {
    if (!this.running) return;
    this.zone.run(() => {
      this.stop();
      localStorage.removeItem(this.storageKey);
      this.logoutCallback?.();
      this.snack.open("You've been signed out due to inactivity.", "×", { duration: 4000 });
    });
  }

  private clearTimers() {
    if (this.idleTimer) clearTimeout(this.idleTimer);
    if (this.warnTimer) clearTimeout(this.warnTimer);
    this.idleTimer = null;
    this.warnTimer = null;
  }

  ngOnDestroy() { this.stop(); }
}
