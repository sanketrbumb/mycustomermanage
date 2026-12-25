import { inject } from "@angular/core";
import { CanActivateFn, Router } from "@angular/router";
import { TenancyAdminService } from "../services/tenancy-admin.service";

export const tenancyAdminGuard: CanActivateFn = () => {
  const adminSvc = inject(TenancyAdminService);
  const router = inject(Router);
  if (!adminSvc.isLoggedIn()) {
    return router.createUrlTree(["/tenancy-admin/login"]);
  }
  if (adminSvc.mustResetPassword()) {
    return router.createUrlTree(["/tenancy-admin/reset-password"]);
  }
  return true;
};

export const tenancyAdminResetGuard: CanActivateFn = () => {
  const adminSvc = inject(TenancyAdminService);
  const router = inject(Router);
  if (!adminSvc.isLoggedIn()) {
    return router.createUrlTree(["/tenancy-admin/login"]);
  }
  if (!adminSvc.mustResetPassword()) {
    return router.createUrlTree(["/tenancy-admin"]);
  }
  return true;
};
