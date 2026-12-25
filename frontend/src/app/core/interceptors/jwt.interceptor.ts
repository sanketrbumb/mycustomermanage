import { HttpInterceptorFn } from "@angular/common/http";
import { inject }           from "@angular/core";
import { AuthService }      from "../services/auth.service";
import { TenancyAdminService } from "../services/tenancy-admin.service";

export const jwtInterceptor: HttpInterceptorFn = (req, next) => {
  const isTenancyAdminReq = req.url.includes("/tenancy-admin");
  const token = isTenancyAdminReq
    ? inject(TenancyAdminService).getToken()
    : inject(AuthService).getToken();
  if (token) {
    req = req.clone({ setHeaders: { Authorization: `Bearer ${token}` } });
  }
  return next(req);
};
