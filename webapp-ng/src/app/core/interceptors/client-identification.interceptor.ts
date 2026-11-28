import { Injectable } from '@angular/core';
import { HttpEvent, HttpHandler, HttpInterceptor, HttpRequest } from '@angular/common/http';
import { Observable } from 'rxjs';

import { siteOrigin } from '../../site-origin';
import { clientVersion } from '../../client-version';

export const CLIENT_HEADER = 'VCell-Client';
export const CLIENT_VERSION_HEADER = 'VCell-Client-Version';
export const CLIENT_NAME = 'vcell-webapp';

/**
 * Identifies the webapp on every call to the VCell API, so the server can log which client and version
 * made each request (docs/api-style-guide.md §6.3 and §7.1). Requests to other hosts (Auth0, CDNs) are
 * left alone.
 */
@Injectable()
export class ClientIdentificationInterceptor implements HttpInterceptor {

  intercept(req: HttpRequest<unknown>, next: HttpHandler): Observable<HttpEvent<unknown>> {
    if (!isVCellApi(req.url)) {
      return next.handle(req);
    }
    return next.handle(req.clone({
      setHeaders: { [CLIENT_HEADER]: CLIENT_NAME, [CLIENT_VERSION_HEADER]: clientVersion }
    }));
  }
}

/** True for a request to this site's API: `<siteOrigin>/api/...`, or a relative `/api/...` URL. */
export function isVCellApi(url: string): boolean {
  return url.startsWith(`${siteOrigin}/api/`) || url.startsWith('/api/');
}
