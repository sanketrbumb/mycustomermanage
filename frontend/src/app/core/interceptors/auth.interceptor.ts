import { HttpInterceptorFn, HttpErrorResponse } from "@angular/common/http";
import { inject } from "@angular/core";
import { catchError, throwError } from "rxjs";
import { AuthService } from "../services/auth.service";
import { TenancyAdminService } from "../services/tenancy-admin.service";

/**
 * Handles 401 Unauthorized responses globally.
 *
 * Token attachment is already handled by jwtInterceptor.
 * This interceptor's only job is to catch 401s — which happen when:
 *   - The server restarted (token's "srv" claim no longer matches)
 *   - The JWT expired
 * In both cases, silently log the user out and redirect to /login.
 */
export const authInterceptor: HttpInterceptorFn = (req, next) => {
  const auth = inject(AuthService);
  const tenancyAdmin = inject(TenancyAdminService);

  return next(req).pipe(
    catchError((err: HttpErrorResponse) => {
      if (err.status === 401) {
        if (req.url.includes("/tenancy-admin")) {
          if (!req.url.includes("/tenancy-admin/auth/login") && !req.url.includes("/tenancy-admin/auth/logout")) {
            tenancyAdmin.logout();
          }
        } else if (!req.url.includes("/auth/login") && !req.url.includes("/auth/logout")) {
          auth.logout();
        }
      }
      return throwError(() => err);
    })
  );
};