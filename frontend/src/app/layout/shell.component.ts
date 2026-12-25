import { Component, OnInit, computed, signal } from "@angular/core";
import { Router, RouterLink, RouterLinkActive, RouterOutlet, NavigationEnd } from "@angular/router";
import { CommonModule } from "@angular/common";
import { filter } from "rxjs/operators";
import { AuthService }      from "../core/services/auth.service";
import { NavLabelService }  from "../core/services/nav-label.service";

interface NavItem  { icon: string; label: string; route: string; permissions?: string[]; }
interface NavGroup { label: string; items: NavItem[]; permissions?: string[]; }

@Component({
  selector: "app-shell",
  standalone: true,
  imports: [CommonModule, RouterOutlet, RouterLink, RouterLinkActive],
  template: `
    <div class="app-shell">

      <!-- ══ TOP HEADER ════════════════════════════════════════ -->
      <header class="top-header">
        <a class="logo" routerLink="/">
          <div class="logo-icon">✿</div>
          <span class="logo-text">{{ auth.currentUser()?.practiceName || 'Your Own CRM' }}</span>
        </a>
        <div class="hdr-spacer"></div>
        <div class="hdr-user">
          <div class="avatar">{{ userInitials() }}</div>
          <span>{{ auth.currentUser()?.fullName }}</span>
          <a class="sign-out" (click)="auth.logout()">Sign out</a>
        </div>
      </header>

      <div class="body-row">

        <!-- ══ SIDEBAR ═══════════════════════════════════════════ -->
        <nav class="sidebar">
          @for (group of visibleGroups(); track group.label) {
            <div class="band-label">{{ group.label }}</div>
            @for (item of group.items; track item.route) {
              <a class="nav-item"
                 [routerLink]="item.route"
                 routerLinkActive="active">
                <span class="nav-icon">{{ item.icon }}</span>
                {{ item.label }}
              </a>
            }
            <div class="band-divider"></div>
          }
        </nav>

        <!-- ══ MAIN CONTENT ══════════════════════════════════════ -->
        <main class="main" [class.main-compact]="isVisitNotes()">
          <router-outlet/>
        </main>

      </div>
    </div>
  `,
  styles: [`
    /* exact copy of serenity-shared.css layout classes */
    .app-shell { display: flex; flex-direction: column; height: 100vh; }
    .body-row   { flex: 1; display: flex; min-height: 0; overflow: clip; }

    /* Header */
    .top-header {
      height: var(--header-h);
      background: var(--jade);
      display: flex;
      align-items: center;
      padding: 0 20px;
      gap: 16px;
      flex-shrink: 0;
      box-shadow: 0 2px 8px rgba(0,0,0,.2);
    }
    .logo { display: flex; align-items: center; gap: 10px; text-decoration: none; cursor: pointer; }
    .logo-icon {
      width: 32px; height: 32px;
      background: var(--gold);
      border-radius: 7px;
      display: flex; align-items: center; justify-content: center;
      font-size: 16px;
    }
    .logo-text { font-family: var(--font-display); font-size: 18px; color: var(--white); font-weight: 500; }
    .hdr-spacer { flex: 1; }
    .hdr-user { display: flex; align-items: center; gap: 8px; color: var(--white); font-size: 13px; }
    .avatar {
      width: 30px; height: 30px;
      background: var(--gold); border-radius: 50%;
      display: flex; align-items: center; justify-content: center;
      font-size: 11px; font-weight: 700; color: var(--jade); flex-shrink: 0;
    }
    .sign-out { color: rgba(255,255,255,.6); font-size: 12px; margin-left: 8px; cursor: pointer; }
    .sign-out:hover { color: var(--white); }

    /* Sidebar */
    .sidebar {
      width: var(--sidebar-w);
      background: var(--white);
      border-right: 1px solid var(--stone-mid);
      display: flex;
      flex-direction: column;
      overflow-y: auto;
      flex-shrink: 0;
    }
    .band-label {
      font-size: 10px; font-weight: 700;
      color: var(--ink-light);
      text-transform: uppercase; letter-spacing: .1em;
      padding: 10px 18px 4px;
    }
    .band-divider { height: 1px; background: var(--stone-mid); margin: 6px 10px; }
    .nav-item {
      display: flex; align-items: center; gap: 10px;
      padding: 9px 18px; cursor: pointer; transition: all .15s;
      color: var(--ink-mid); font-size: 13px; position: relative;
      text-decoration: none;
    }
    .nav-item:hover { background: var(--jade-mist); color: var(--jade); }
    .nav-item.active { background: var(--jade-mist); color: var(--jade); font-weight: 600; }
    .nav-item.active::before {
      content: ""; position: absolute; left: 0; top: 0; bottom: 0;
      width: 3px; background: var(--jade); border-radius: 0 2px 2px 0;
    }
    .nav-icon { font-size: 15px; width: 20px; text-align: center; }

    /* Main */
    .main { flex: 1; overflow-y: auto; padding: 24px; min-height: 0; }
    .main.main-compact { padding: 4px 14px 8px; }
  `]
})
export class ShellComponent implements OnInit {
  // DEFAULT_NAV defines the built-in structure: group, icon, label, route, permissions.
  // NavLabelService overrides label/icon per-tenant; the shell calls nav.label(route, default)
  // so every item dynamically reflects the tenant's customisation.
  private readonly DEFAULT_NAV: NavGroup[] = [
    {
      label: "Operations",
      items: [
        { icon: "📅", label: "Schedule",   route: "/schedule",         permissions: ["SCHEDULE_VIEW"] },
        { icon: "👥", label: "Customers",  route: "/admin/customers",  permissions: ["CUSTOMER_VIEW"] },
      ]
    },
    {
      label: "Billing",
      items: [
        { icon: "🧾", label: "Invoices",   route: "/billing/invoices",  permissions: ["BILLING_VIEW"] },
        { icon: "💳", label: "Payments",   route: "/billing/payments",  permissions: ["BILLING_VIEW"] },
        { icon: "↩",  label: "Refunds",    route: "/billing/refunds",   permissions: ["BILLING_VIEW"] },
        { icon: "📊", label: "Reports",    route: "/reports",           permissions: ["REPORT_VIEW"] },
      ]
    },
    {
      label: "Admin",
      items: [
        { icon: "👤", label: "Staff",          route: "/admin/staff",          permissions: ["USER_VIEW"] },
        { icon: "🏠", label: "Resources",      route: "/admin/resources",      permissions: ["RESOURCE_MANAGE"] },
        { icon: "🏷️", label: "Appt Types",     route: "/admin/visit-types",    permissions: ["VISIT_TYPE_MANAGE"] },
        { icon: "🔄", label: "Appt Status",    route: "/admin/visit-statuses", permissions: ["VISIT_TYPE_MANAGE"] },
        { icon: "📍", label: "Locations",      route: "/admin/locations",      permissions: ["LOCATION_MANAGE"] },
        { icon: "🕐", label: "Resource Hours", route: "/admin/resource-hours", permissions: ["RESOURCE_MANAGE"] },
        { icon: "📚", label: "Library",        route: "/admin/library",        permissions: ["LIBRARY_VIEW", "LIBRARY_MANAGE"] },
        { icon: "🔐", label: "Roles",          route: "/admin/roles",          permissions: ["SUBSCRIPTION_MANAGE"] },
        { icon: "💰", label: "Subscription",   route: "/settings/billing",     permissions: ["SUBSCRIPTION_MANAGE"] },
        { icon: "⚙️", label: "Settings",       route: "/admin/settings",       permissions: ["SETTINGS_VIEW"] },
      ]
    }
  ];

  visibleGroups = computed(() => {
    return this.DEFAULT_NAV
      .map(g => ({
        ...g,
        items: g.items
          .filter(i => !i.permissions || this.auth.canAny(...i.permissions))
          .map(i => ({
            ...i,
            label: this.nav.label(i.route, i.label),
            icon:  this.nav.icon(i.route, i.icon),
          }))
      }))
      .filter(g => g.items.length > 0);
  });

  userInitials = computed(() => {
    const name = this.auth.currentUser()?.fullName ?? "";
    return name.split(" ").map((p: string) => p[0]).join("").toUpperCase().slice(0, 2);
  });

  isVisitNotes = signal(false);

  constructor(public auth: AuthService, private router: Router, public nav: NavLabelService) {
    this.isVisitNotes.set(this.router.url.includes("/visit-notes"));
    this.router.events
      .pipe(filter((e): e is NavigationEnd => e instanceof NavigationEnd))
      .subscribe(e => this.isVisitNotes.set(e.urlAfterRedirects.includes("/visit-notes")));
  }

  ngOnInit() {
    if (this.auth.isLoggedIn()) {
      this.nav.ensureLoaded().subscribe();
    }
  }
}
