package org.vcell.api.client;

import cbit.vcell.resource.ClientIdentification;
import com.nimbusds.oauth2.sdk.ParseException;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.CustomApiClientCode;
import org.vcell.restclient.CustomObjectMapper;
import org.vcell.restclient.api.*;
import org.vcell.restclient.auth.InteractiveLogin;
import org.vcell.restclient.auth.SystemBrowser;
import org.vcell.restclient.model.UserIdentityJSONSafe;
import org.vcell.util.UserCancelException;

import java.io.*;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;

/**
 * The desktop's client of the VCell API ({@code /api/v1} and {@code /api/v2}, through the generated client): sign-in,
 * the signed-in and signed-out clients, and their watches. The desktop no longer speaks {@code /api/v0} (D-26).
 */
public class VCellApiClient implements AutoCloseable {
	
	private static final Logger lg = LogManager.getLogger(VCellApiClient.class);
	private String username;
	boolean bIgnoreCertProblems = true;
	boolean bIgnoreHostMismatch = true;
	boolean bSkipSSL = true;
	private final URL quarkusURL;
	private ApiClient apiClient = null;
	/** Notices a signed-in session's lost sign-in on /api/v2 (a 401, a failed token refresh), once per sign-in. */
	private final SignInWatch signInWatch = new SignInWatch();
	/** Notices the server refusing this desktop as too old ({@code 426 client-too-old}) mid-session, once. */
	private final ClientTooOldWatch clientTooOldWatch = new ClientTooOldWatch();
	private final CustomObjectMapper customObjectMapper = new CustomObjectMapper();

	public VCellApiClient(String host, int port) {
		this(host, port, false, false, false);
	}

	/** The API at {@code host:port} (its {@code /api/v1} and {@code /api/v2}), over HTTP with {@code bSkipSSL}. */
	public VCellApiClient(String host, int port, boolean bSkipSSL, boolean bIgnoreCertProblems, boolean bIgnoreHostMismatch) {
		this.bIgnoreCertProblems = bIgnoreCertProblems;
		this.bIgnoreHostMismatch = bIgnoreHostMismatch;
		this.bSkipSSL = bSkipSSL;
        try {
            this.quarkusURL = new URL((bSkipSSL?"http":"https"), host, port, "");
        } catch (MalformedURLException e) {
            throw new RuntimeException(e);
        }
	}

	/** Nothing to release: the generated clients' HTTP client is shared and lives as long as the application. */
	public void close() {
	}

	public void createDefaultQuarkusClient(boolean bIgnoreCertProblems){
		apiClient = new org.vcell.restclient.SharedHttpClientApiClient(){{
			// always, not only for insecure certs: the builder also carries the HTTP/1.1
			// retry workaround for issue #2051
			setHttpClientBuilder(CustomApiClientCode.createHttpClientBuilder(bIgnoreCertProblems));
			setHost(quarkusURL.getHost());
			setPort(quarkusURL.getPort());
			setBasePath(quarkusURL.getPath());
			setScheme(quarkusURL.getProtocol());
			// the generated default mapper's settings (unknown fields ignored, D-15), but reading text answers such
			// as vcml_download's XML as text, which the generated mapper fails on: without it a session that is not
			// signed in could not open a model
			setObjectMapper(textReadingDefaultMapper());
		}};
		identify(apiClient);
		signInWatch.watch(apiClient, false);
		clientTooOldWatch.watch(apiClient);
	}

	/**
	 * The REST client of a session that is not signed in (docs/api-v2-anonymous-access-design.md §4.2): no credentials,
	 * and an operation the server answers 401 (or 302) is sign-in-only for the rest of the session, never asked again.
	 */
	public void createNotSignedInClient(boolean bIgnoreCertProblems){
		createDefaultQuarkusClient(bIgnoreCertProblems);
		signInOnlyOperations = SignInOnlyOperations.watch(apiClient, URI.create(InteractiveLogin.authDomain));
	}

	/** The marks of the client without credentials, if it is the current client (null otherwise). */
	private volatile SignInOnlyOperations signInOnlyOperations = null;

	/** A (re)connect asks every operation again: a refusal seen before (an outage, a redirect) does not outlive it. */
	public void clearSignInOnlyOperations() {
		SignInOnlyOperations marks = signInOnlyOperations;
		if (marks != null) {
			marks.clear();
		}
	}

	/**
	 * A mapper with the generated client's settings ({@code ApiClient.createDefaultObjectMapper}) that reads a
	 * {@code String} or {@code File} answer as its raw content ({@link CustomObjectMapper}), as text answers such as
	 * VCML need.
	 */
	static com.fasterxml.jackson.databind.ObjectMapper textReadingDefaultMapper() {
		CustomObjectMapper mapper = new CustomObjectMapper();
		mapper.setSerializationInclusion(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL);
		mapper.configure(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
		mapper.configure(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_INVALID_SUBTYPE, false);
		mapper.enable(com.fasterxml.jackson.databind.SerializationFeature.WRITE_ENUMS_USING_TO_STRING);
		mapper.enable(com.fasterxml.jackson.databind.DeserializationFeature.READ_ENUMS_USING_TO_STRING);
		mapper.disable(com.fasterxml.jackson.databind.DeserializationFeature.ADJUST_DATES_TO_CONTEXT_TIME_ZONE);
		return mapper;
	}

	/** The watch on this client's sign-in: the desktop sets its listener (prompt to sign in again). */
	public SignInWatch getSignInWatch() {
		return signInWatch;
	}

	/** The watch on the server refusing this desktop as too old: the desktop sets its listener (disconnect, update). */
	public ClientTooOldWatch getClientTooOldWatch() {
		return clientTooOldWatch;
	}

	/**
	 * {@code GET /api/v2/version} (migration plan D-16, decision C): the server's version and the desktop versions its
	 * site accepts. Asked without a sign-in, on a client of its own (so neither the sign-in watch nor the too-old watch
	 * hears it), with the identification headers.
	 */
	public org.vcell.api.dto.meta.VersionInfo getVersionInfo(java.time.Duration readTimeout) throws ApiException {
		ApiClient anonymous = new ApiClient();
		anonymous.setHttpClientBuilder(CustomApiClientCode.createHttpClientBuilder(bIgnoreCertProblems));
		anonymous.setHost(quarkusURL.getHost());
		anonymous.setPort(quarkusURL.getPort());
		anonymous.setBasePath(quarkusURL.getPath());
		anonymous.setScheme(quarkusURL.getProtocol());
		anonymous.setConnectTimeout(readTimeout);
		anonymous.setReadTimeout(readTimeout);
		identify(anonymous);
		return new ServerApi(anonymous).getVersion();
	}

	/** Adds the client identification headers to every /api/v1 request, before any existing interceptor. */
	private static void identify(ApiClient client) {
		client.setRequestInterceptor(ClientIdentification.withIdentification(client.getRequestInterceptor()));
	}

	public void authenticate(boolean ignoreSSLCertProblems) throws URISyntaxException, IOException, ParseException, ApiException {
		this.authenticate(ignoreSSLCertProblems, false);
	}

	/**
	 * As {@link #authenticate(boolean)}, but opening the browser on the sign-up screen if {@code signUp}. The signed-in
	 * client is kept apart ({@link #beginSignIn}) until its VCell identity is confirmed ({@link #commitSignIn}); the
	 * session's current client, signed in or not, stays as it is meanwhile, and stays if the sign-in is abandoned.
	 */
	public void authenticate(boolean ignoreSSLCertProblems, boolean signUp) throws URISyntaxException, IOException, ParseException, ApiException {
		long signInsCancelled = this.signInsCancelled;
		ApiClient signedIn = InteractiveLogin.login(new URI(InteractiveLogin.authDomain + "/authorize"),
				this.quarkusURL.toURI(), ignoreSSLCertProblems, signUp);
		signedIn.setScheme(this.quarkusURL.getProtocol());
		synchronized (this) {
			// cancelled after the browser came back, but before the sign-in was held: it is not wanted either
			if (signInsCancelled != this.signInsCancelled) {
				throw UserCancelException.CANCEL_GENERIC;
			}
			beginSignIn(signedIn);
		}
	}

	/** How many times a sign-in has been cancelled ({@link #cancelPendingSignIn}): a sign-in begun before one is not wanted. */
	private volatile long signInsCancelled = 0;

	/**
	 * Cancels any browser sign-in still under way, from any thread, as the user chooses something else (to continue
	 * without signing in, to sign in or up again, to log out, to work offline): a sign-in waiting for the browser stops
	 * waiting and its {@link #authenticate} throws {@link UserCancelException#CANCEL_GENERIC}; one whose VCell identity
	 * is still being looked up is abandoned ({@link #abandonSignIn}), so it is never committed. The session's client,
	 * signed in or not, is unchanged.
	 */
	public void cancelPendingSignIn() {
		synchronized (this) {
			this.signInsCancelled++;
			abandonSignIn();
		}
		InteractiveLogin.cancelPendingLogin();
	}

	/** A sign-in's client, until its identity mapping is confirmed; the identity mapping is read through it. */
	private volatile ApiClient pendingSignIn = null;

	/**
	 * Holds {@code signedIn} apart until {@link #commitSignIn} (tests give their own client). A sign-in begun before and
	 * never committed (its dispatch cancelled, say) is abandoned by this one.
	 */
	void beginSignIn(ApiClient signedIn) {
		identify(signedIn);
		pendingUserName = null;
		pendingSignIn = signedIn;
	}

	/**
	 * The sign-in's VCell identity is confirmed: its client becomes the session's, watched for a lost sign-in and for
	 * a refused version. A sign-in from a session that was not signed in replaces that session's client only now.
	 */
	public synchronized boolean commitSignIn() {
		ApiClient signedIn = pendingSignIn;
		if (signedIn == null) {
			return false;   // abandoned or cancelled: nothing to commit
		}
		pendingSignIn = null;
		apiClient = signedIn;
		if (pendingUserName != null) {
			this.username = pendingUserName;   // the identity the sign-in was committed on
		}
		pendingUserName = null;
		signInOnlyOperations = null;   // a signed-in client marks nothing
		signInWatch.watch(apiClient, true);
		signInWatch.signedIn();
		clientTooOldWatch.watch(apiClient);
		return true;
	}

	/**
	 * The sign-in did not complete (no VCell identity mapped in time, or the mapping failed): its client is dropped, and
	 * the session's client, with what it has marked sign-in-only, is unchanged.
	 */
	public synchronized void abandonSignIn() {
		pendingSignIn = null;
		pendingUserName = null;
	}

	/** The user name a pending sign-in's identity lookup found; the session's only once committed. */
	private volatile String pendingUserName = null;

	/** The client the session uses now (tests). */
	ApiClient currentClient() {
		return apiClient;
	}

	public void logOut(){
		// for now redirect back to browser
		// in future automatic logout, https://auth0.com/docs/authenticate/login/logout/log-users-out-of-auth0

		java.net.http.HttpRequest.Builder httpRequestBuilder = java.net.http.HttpRequest.newBuilder();
		String postLogoutRedirect = "";
		String idToken = "";
		httpRequestBuilder.uri(URI.create(InteractiveLogin.authDomain + "/oidc/logout"));
		httpRequestBuilder.header("Content-Type", "application/x-www-form-urlencoded");
//		httpRequestBuilder.method("GET");
		String logoutPath = "";

		URI logoutURI = URI.create(InteractiveLogin.authDomain + "/oidc/logout");
		if (!SystemBrowser.open(logoutURI)) {
			lg.warn("Could not open a browser to end the Auth0 session at " + logoutURI);
			return;
		}
		SystemBrowser.requestForeground();
	}

	public FieldDataResourceApi getFieldDataApi(){
		return new FieldDataResourceApi(apiClient);
	}

	public BioModelResourceApi getBioModelApi(){
		return new BioModelResourceApi(apiClient);
	}

	public VcInfoContainerResourceApi getVcInfoContainerApi(){
		return new VcInfoContainerResourceApi(apiClient);
	}

	public MathModelResourceApi getMathModelApi(){
		return new MathModelResourceApi(apiClient);
	}

	public GeometryResourceApi getGeometryApi(){return new GeometryResourceApi(apiClient);}

	public VcImageResourceApi getVcImageApi(){return new VcImageResourceApi(apiClient);}

	public ExportResourceApi getExportApi(){return new ExportResourceApi(apiClient);}

	public OptimizationResourceApi getOptimizationApi(){return new OptimizationResourceApi(apiClient);}

	/** /api/v2 "Users &amp; accounts": the signed-in user's own resources (preferences). */
	public UsersAccountsApi getUsersAccountsApi(){return new UsersAccountsApi(apiClient);}

	/**
	 * /api/v2 "Simulations": run control and run status (docs/api-v2-run-control-design.md §2.1), with a read timeout
	 * for these calls only: every other caller keeps the shared client's settings.
	 */
	public SimulationsApi getSimulationsApi(java.time.Duration readTimeout){return new SimulationsApi(withReadTimeout(apiClient, readTimeout));}

	/** /api/v2 "Server": what this server serves ({@code GET /api/v2/capabilities}, migration plan D-16), with a read timeout. */
	public ServerApi getServerApi(java.time.Duration readTimeout){return new ServerApi(withReadTimeout(apiClient, readTimeout));}

	/** /api/v2 "Users & accounts" (the signed-in user's event log, {@code GET /api/v2/users/me/events}), with a read timeout. */
	public UsersAccountsApi getUsersAccountsApi(java.time.Duration readTimeout){return new UsersAccountsApi(withReadTimeout(apiClient, readTimeout));}

	/**
	 * The shared client with its own read timeout ({@link #withReadTimeout}), for building any generated API class:
	 * the /api/v2 document calls (docs/api-v2-database-families-design.md §4.1) build theirs from it.
	 */
	public ApiClient getApiClient(java.time.Duration readTimeout){return withReadTimeout(apiClient, readTimeout);}

	/**
	 * The shared client as a generated API class sees it (HTTP client, mapper, base URI, interceptors, so the same
	 * sign-in and identification headers), but with its own read timeout. A generated API copies these when it is
	 * built, so the shared client itself is never changed.
	 */
	static ApiClient withReadTimeout(ApiClient base, java.time.Duration readTimeout) {
		return new ApiClient() {
			@Override public java.net.http.HttpClient getHttpClient() { return base.getHttpClient(); }
			@Override public com.fasterxml.jackson.databind.ObjectMapper getObjectMapper() { return base.getObjectMapper(); }
			@Override public String getBaseUri() { return base.getBaseUri(); }
			@Override public java.util.function.Consumer<java.net.http.HttpRequest.Builder> getRequestInterceptor() { return base.getRequestInterceptor(); }
			@Override public java.util.function.Consumer<java.net.http.HttpResponse<java.io.InputStream>> getResponseInterceptor() { return base.getResponseInterceptor(); }
			@Override public java.util.function.Consumer<java.net.http.HttpResponse<String>> getAsyncResponseInterceptor() { return base.getAsyncResponseInterceptor(); }
			@Override public java.time.Duration getReadTimeout() { return readTimeout; }
		};
	}

	public String getVCellUserNameFromAuth0Mapping() throws ApiException {
		// a sign-in in progress asks with its own client, and its answer is its own: the session's client and the
		// session's cached user name are untouched until the sign-in is committed
		ApiClient pending = pendingSignIn;
		if (pending != null) {
			String mapped = mappedUserName(pending);
			pendingUserName = mapped;
			return mapped;
		}
		String mapped = mappedUserName(apiClient);
		if (mapped != null) {
			this.username = mapped;
		}
		return mapped;
	}

	/** The VCell user name {@code client}'s sign-in is mapped to; null if none (404). */
	private static String mappedUserName(ApiClient client) throws ApiException {
		try {
			UserIdentityJSONSafe vcellIdentity = new UsersResourceApi(client).getMappedUser();
			return vcellIdentity.getUserName();
		}catch (ApiException e){
			if (e.getCode() == 404){
				return null;
			}else{
				throw e;
			}
		}
	}

	public String getCachedVCellUserName(){
		return this.username;
	}

	public boolean isVCellIdentityMapped() throws ApiException {
		return getVCellUserNameFromAuth0Mapping() != null;
	}

	/**
	 * Whether the pending sign-in's VCell identity is found, asked with the sign-in's own client. Throws
	 * {@link UserCancelException#CANCEL_GENERIC} if there is no sign-in pending any more (cancelled, or abandoned), rather
	 * than asking with the session's client, which may be one not signed in.
	 */
	public boolean isPendingSignInMapped() throws ApiException {
		ApiClient pending = pendingSignIn;
		if (pending == null) {
			throw UserCancelException.CANCEL_GENERIC;
		}
		String mapped = mappedUserName(pending);
		synchronized (this) {
			if (pendingSignIn != pending) {
				throw UserCancelException.CANCEL_GENERIC;   // cancelled, or superseded, while it was asked
			}
			pendingUserName = mapped;
		}
		return mapped != null;
	}
}
