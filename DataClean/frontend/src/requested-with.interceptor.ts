import { HttpInterceptorFn } from '@angular/common/http';

/**
 * Adds the header the API requires on state-changing requests. Browsers cannot send it cross-site
 * without a CORS preflight, which this API never grants, so it protects against forged requests.
 */
export const requestedWithInterceptor: HttpInterceptorFn = (request, next) =>
  next(request.clone({setHeaders: {'X-Requested-With': 'DataClean'}}));
