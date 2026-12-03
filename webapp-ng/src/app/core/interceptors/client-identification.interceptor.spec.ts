import { TestBed } from '@angular/core/testing';
import { HTTP_INTERCEPTORS, HttpClient } from '@angular/common/http';
import { HttpClientTestingModule, HttpTestingController } from '@angular/common/http/testing';

import { siteOrigin } from '../../site-origin';
import { clientVersion } from '../../client-version';
import { CLIENT_HEADER, CLIENT_NAME, CLIENT_VERSION_HEADER, ClientIdentificationInterceptor } from './client-identification.interceptor';

describe('ClientIdentificationInterceptor', () => {
  let http: HttpClient;
  let backend: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [HttpClientTestingModule],
      providers: [{ provide: HTTP_INTERCEPTORS, useClass: ClientIdentificationInterceptor, multi: true }]
    });
    http = TestBed.inject(HttpClient);
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => backend.verify());

  it('identifies the webapp on calls to the VCell API', () => {
    http.get(`${siteOrigin}/api/v1/publications`).subscribe();
    const req = backend.expectOne(`${siteOrigin}/api/v1/publications`);
    expect(req.request.headers.get(CLIENT_HEADER)).toBe(CLIENT_NAME);
    expect(req.request.headers.get(CLIENT_VERSION_HEADER)).toBe(clientVersion);
    req.flush([]);
  });

  it('leaves requests to other hosts alone', () => {
    http.get('https://example.auth0.com/userinfo').subscribe();
    const req = backend.expectOne('https://example.auth0.com/userinfo');
    expect(req.request.headers.has(CLIENT_HEADER)).toBeFalse();
    expect(req.request.headers.has(CLIENT_VERSION_HEADER)).toBeFalse();
    req.flush({});
  });
});
