package org.vcell.api.client;

import cbit.vcell.resource.ClientIdentification;
import org.vcell.api.types.rpc.VCellApiRpcBody;
import org.vcell.api.types.rpc.VCellApiRpcRequest;
import com.google.gson.Gson;
import com.nimbusds.oauth2.sdk.ParseException;
import org.vcell.api.types.events.EventWrapper;
import org.apache.http.*;
import org.apache.http.client.ClientProtocolException;
import org.apache.http.client.HttpResponseException;
import org.apache.http.client.ResponseHandler;
import org.apache.http.client.config.RequestConfig;
import org.apache.http.client.methods.HttpGet;
import org.apache.http.client.methods.HttpPost;
import org.apache.http.client.protocol.HttpClientContext;
import org.apache.http.conn.ssl.*;
import org.apache.http.entity.ByteArrayEntity;
import org.apache.http.entity.ContentType;
import org.apache.http.entity.StringEntity;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.DefaultRedirectStrategy;
import org.apache.http.impl.client.HttpClientBuilder;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.util.EntityUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.restclient.ApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.CustomApiClientCode;
import org.vcell.restclient.CustomObjectMapper;
import org.vcell.restclient.api.*;
import org.vcell.restclient.auth.InteractiveLogin;
import org.vcell.restclient.auth.SystemBrowser;
import org.vcell.restclient.model.AccesTokenRepresentationRecord;
import org.vcell.restclient.model.UserIdentityJSONSafe;
import org.vcell.api.types.utils.DTOModelTransformerV0;
import org.vcell.util.UserCancelException;

import java.io.*;
import java.net.MalformedURLException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.security.KeyManagementException;
import java.security.KeyStoreException;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.stream.Collectors;
import java.util.zip.InflaterInputStream;

/**
 * This example demonstrates the use of the {@link ResponseHandler} to simplify
 * the process of processing the HTTP response and releasing associated
 * resources.
 */
public class VCellApiClient implements AutoCloseable {
	
	private static final Logger lg = LogManager.getLogger(VCellApiClient.class);
	private final HttpHost httpHost;
	private final String pathPrefix_v0;
	private String username;
	private final String clientID;
	private CloseableHttpClient httpclient;
	private HttpClientContext httpClientContext;
	boolean bIgnoreCertProblems = true;
	boolean bIgnoreHostMismatch = true;
	boolean bSkipSSL = true;
	private final static String DEFAULT_CLIENTID = "85133f8d-26f7-4247-8356-d175399fc2e6";
	private final static int DATA_ACCESS_EXCEPTION_HTTP_CODE = 500;
	private final URL quarkusURL;
	private ApiClient apiClient = null;
	/** Notices a signed-in session's lost sign-in on /api/v2 (a 401, a failed token refresh), once per sign-in. */
	private final SignInWatch signInWatch = new SignInWatch();
	/** Notices the server refusing this desktop as too old ({@code 426 client-too-old}) mid-session, once. */
	private final ClientTooOldWatch clientTooOldWatch = new ClientTooOldWatch();
	private final CustomObjectMapper customObjectMapper = new CustomObjectMapper();

	// Create a custom response handler
	public static class VCellStringResponseHandler implements ResponseHandler<String> {

		private final String methodCallString;
		private final HttpGet httpget;
		private final HttpPost httppost;
		
		public VCellStringResponseHandler(String methodCallString, HttpGet httpget) {
			this.methodCallString = methodCallString;
			this.httpget = httpget;
			this.httppost = null;
		}

		public VCellStringResponseHandler(String methodCallString, HttpPost httppost) {
			this.methodCallString = methodCallString;
			this.httpget = null;
			this.httppost = httppost;
		}
		
		@Override
		public String handleResponse(HttpResponse response) throws HttpResponseException, IOException {
			int status = response.getStatusLine().getStatusCode();
			if (status >= 200 && status < 300) {
				HttpEntity entity = response.getEntity();
				return entity != null ? EntityUtils.toString(entity) : null;
			} else {
				HttpEntity entity = response.getEntity();
				String message = null;
				try (BufferedReader reader = new BufferedReader(new InputStreamReader(entity.getContent()));){
					message = reader.lines().collect(Collectors.joining());
				}
				final URI uri;
				if (httpget!=null) {
					uri = httpget.getURI();
				}else {
					uri = httppost.getURI();
				}
				lg.error(methodCallString+" ("+uri+") failed: response status: " + status + "\nreason: " + message);
				throw new HttpResponseException(status, methodCallString+" failed: response status: " + status + "\nreason: " + message);
			}
		}
	}

	public VCellApiClient(String host, int port, String pathPrefix_v0) throws KeyManagementException, NoSuchAlgorithmException, KeyStoreException {
		this(host, port, pathPrefix_v0, false, false, false);
	}

	public VCellApiClient(String host, int port, String pathPrefix_v0, boolean bSkipSSL, boolean bIgnoreCertProblems, boolean bIgnoreHostMismatch) throws NoSuchAlgorithmException, KeyStoreException, KeyManagementException {
		this(host, port, pathPrefix_v0, host, port,
				bSkipSSL, bIgnoreCertProblems, bIgnoreHostMismatch);
	}

	public VCellApiClient(String host, int port, String pathPrefix_v0,
						  String quarkusHost, int quarkusPort,
						  boolean bSkipSSL, boolean bIgnoreCertProblems, boolean bIgnoreHostMismatch) throws KeyManagementException, NoSuchAlgorithmException, KeyStoreException{
		this.httpHost = new HttpHost(host,port,(bSkipSSL?"http":"https"));
		this.pathPrefix_v0 = pathPrefix_v0;
		this.clientID = DEFAULT_CLIENTID;
		this.bIgnoreCertProblems = bIgnoreCertProblems;
		this.bIgnoreHostMismatch = bIgnoreHostMismatch;
		this.bSkipSSL = bSkipSSL;
        try {
            this.quarkusURL = new URL((bSkipSSL?"http":"https"), quarkusHost, quarkusPort, "");
        } catch (MalformedURLException e) {
            throw new RuntimeException(e);
        }
        initClient();
	}

	private void initClient() throws NoSuchAlgorithmException, KeyStoreException, KeyManagementException {

		SSLContextBuilder builder = new SSLContextBuilder();
		
		if (bIgnoreCertProblems){
			builder.loadTrustMaterial(null, new TrustSelfSignedStrategy());
		}
		SSLConnectionSocketFactory sslsf = null;

		if (bIgnoreHostMismatch){
			X509HostnameVerifier hostNameVerifier = new AllowAllHostnameVerifier();
			sslsf = new SSLConnectionSocketFactory(builder.build(),hostNameVerifier);
		}else{
			sslsf = new SSLConnectionSocketFactory(builder.build());
		}

		HttpClientBuilder httpClientBuilder = HttpClients.custom();
		try {
			HttpHost proxy = null;
			if(System.getProperty("http.proxyHost") != null && System.getProperty("http.proxyPort") != null){
//				System.getProperty(NetworkProxyUtils.PROXY_HTTP_HOST);
				proxy = new HttpHost(System.getProperty("http.proxyHost"), Integer.parseUnsignedInt(System.getProperty("http.proxyPort")), "http");
			}else if(System.getProperty("socksProxyHost") != null && System.getProperty("socksProxyPort") != null){
//				System.getProperty(NetworkProxyUtils.PROXY_SOCKS_HOST);
				proxy = new HttpHost(System.getProperty("socksProxyHost"), Integer.parseUnsignedInt(System.getProperty("socksProxyPort")), "socks");
			}
			this.proxy = proxy;
			if(proxy != null){
				RequestConfig config = RequestConfig.custom().setProxy(proxy).build();
				httpClientBuilder.setDefaultRequestConfig(config);
			}
		} catch (Exception e) {
			e.printStackTrace();
			//continue, try connections anyway 
		}

		if (!bSkipSSL){
			httpClientBuilder.setSSLSocketFactory(sslsf);
		}
		httpclient = httpClientBuilder.setRedirectStrategy(new DefaultRedirectStrategy())
				.setDefaultHeaders(ClientIdentification.apacheHeaders())
				.build();
		httpClientContext = HttpClientContext.create();
	}
	
	public void close() throws IOException {
		if (httpclient!=null){
			httpclient.close();
		}
	}

	private String getApiUrlPrefix() {
		final String scheme = httpHost.getSchemeName();
		if (httpHost.getPort() != 443) {
			return scheme+"://"+httpHost.getHostName()+":"+httpHost.getPort()+this.pathPrefix_v0;
		}else{
			return scheme+"://"+httpHost.getHostName()+this.pathPrefix_v0;
		}
	}
	
	public EventWrapper[] getEvents(long beginTimestamp) throws IOException {
		return getEvents(beginTimestamp, null);
	}

	/** The HTTP proxy of the v0 client, if one is configured. */
	private HttpHost proxy = null;

	/**
	 * v0 {@code /events} after {@code beginTimestamp}; with a timeout, the request (connecting and each read) gives up
	 * after it (the events switch's on-demand reads must not hang the RPCs waiting to register).
	 */
	public EventWrapper[] getEvents(long beginTimestamp, java.time.Duration timeout) throws IOException {
		  
		HttpGet httpget = new HttpGet(getApiUrlPrefix()+"/events?beginTimestamp="+beginTimestamp);
		if (timeout != null) {
			int millis = (int) Math.min(Integer.MAX_VALUE, timeout.toMillis());
			httpget.setConfig(RequestConfig.custom().setProxy(proxy).setConnectTimeout(millis)
					.setConnectionRequestTimeout(millis).setSocketTimeout(millis).build());
		}
		httpget.addHeader("Authorization","Bearer "+legacyToken());

		if (lg.isInfoEnabled()) {
			lg.info("Executing request to retrieve user events " + httpget.getRequestLine());
		}

		String responseBody = httpclient.execute(httpget, new VCellStringResponseHandler("getEvents()", httpget), httpClientContext);
		String eventWrappersJson = responseBody;
		if (lg.isInfoEnabled()) {
			lg.info("returned: "+toStringTruncated(eventWrappersJson));
		}

		Gson gson = new Gson();
		EventWrapper[] eventWrappers = gson.fromJson(eventWrappersJson,EventWrapper[].class);
		return eventWrappers;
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

	/** Whether the legacy token is requested only when an RPC or v0 /events read needs it (identity switch on). */
	private volatile boolean legacyTokenOnDemand = false;

	/**
	 * The identity switch on, at connect (IdentityV2, G9): the connection's user came from {@code users/me}, so the
	 * legacy token is not requested now; the first RPC or v0 {@code /events} read of this connection requests it. Any
	 * token of an earlier connection is dropped.
	 */
	public void requestLegacyTokenWhenNeeded() {
		synchronized (legacyTokenLock) {
			httpClientContext = HttpClientContext.create();
			legacyTokenOnDemand = true;
			lastLegacyTokenFailureNanos = null;
		}
	}

	/**
	 * Serializes the on-demand legacy token request (several RPC threads make one request). Its own lock, not this
	 * client's: the sign-in methods synchronized on the client run on the Swing thread and must not wait for it.
	 */
	private final Object legacyTokenLock = new Object();
	/** How long the on-demand legacy token request waits for its answer. */
	static final java.time.Duration LEGACY_TOKEN_TIMEOUT = java.time.Duration.ofSeconds(30);
	/** After a failed on-demand request, how long requests fail at once instead of asking again. */
	static final java.time.Duration LEGACY_TOKEN_RETRY_AFTER = java.time.Duration.ofSeconds(60);
	/** When the last on-demand request failed (monotonic); null if it did not. Guarded by legacyTokenLock. */
	private Long lastLegacyTokenFailureNanos = null;

	/**
	 * The identity switch with the events switch off: the v0 /events poll needs the token within seconds, so it is
	 * requested at connect, and a failure fails the connect (and the reconnector backs off) as before.
	 */
	public void requestLegacyTokenNow() throws IOException {
		legacyToken();
	}

	/** The legacy token for /api/v0: this connection's, requested now if it is requested on demand and not yet held. */
	private String legacyToken() throws IOException {
		if (!legacyTokenOnDemand) {
			return httpClientContext.getUserToken(String.class);   // the identity switch off: as before
		}
		synchronized (legacyTokenLock) {
			String token = httpClientContext.getUserToken(String.class);
			if (token != null) {
				return token;
			}
			long now = System.nanoTime();
			if (lastLegacyTokenFailureNanos != null && now - lastLegacyTokenFailureNanos < LEGACY_TOKEN_RETRY_AFTER.toNanos()) {
				throw new IOException("the legacy token for /api/v0 could not be requested a moment ago; asking again in "
						+ LEGACY_TOKEN_RETRY_AFTER.toSeconds() + " s");
			}
			try {
				AccesTokenRepresentationRecord record =
						new UsersResourceApi(withReadTimeout(apiClient, LEGACY_TOKEN_TIMEOUT)).getLegacyApiToken();
				HttpClientContext context = HttpClientContext.create();
				context.setUserToken(record.getToken());
				httpClientContext = context;
				lastLegacyTokenFailureNanos = null;
				return record.getToken();
			} catch (ApiException | RuntimeException e) {
				if (Thread.currentThread().isInterrupted() || e.getCause() instanceof InterruptedException) {
					// cancelled here (a progress dialog's Cancel, a poll stopped), not a failed request: no back-off
					Thread.currentThread().interrupt();
				} else {
					lastLegacyTokenFailureNanos = now;
				}
				throw new IOException("the legacy token for /api/v0 could not be requested ("
						+ (e instanceof ApiException a ? "HTTP " + a.getCode() : e.getMessage()) + ")", e);
			}
		}
	}

	public AccesTokenRepresentationRecord getLegacyToken() throws ApiException {
		UsersResourceApi usersResourceApi = new UsersResourceApi(apiClient);
		AccesTokenRepresentationRecord accesTokenRepresentationRecord = usersResourceApi.getLegacyApiToken();

		// Add AuthCache to the execution context
		httpClientContext = HttpClientContext.create();
		httpClientContext.setUserToken(accesTokenRepresentationRecord.getToken());

		return accesTokenRepresentationRecord;
	}

	


	public Serializable sendRpcMessage(VCellApiRpcBody.RpcDestination rpcDestination, VCellApiRpcRequest rpcRequest, boolean returnRequired, int timeoutMS, String[] specialProperties, Object[] specialValues) throws ClientProtocolException, IOException {
		HttpPost httppost = new HttpPost(getApiUrlPrefix()+"/rpc");
		VCellApiRpcBody vcellapiRpcBody = new VCellApiRpcBody(rpcDestination, rpcRequest, returnRequired, timeoutMS, specialProperties, specialValues);
		byte[] compressedSerializedRpcBody = null;
		try {
			compressedSerializedRpcBody = DTOModelTransformerV0.toCompressedSerialized(vcellapiRpcBody);
		} catch (IOException e2) {
			e2.printStackTrace();
			throw new RuntimeException("vcellapi rpc failure serializing request body, method="+rpcRequest.methodName+": "+e2.getMessage(),e2);
		}
		ByteArrayEntity input = new ByteArrayEntity(compressedSerializedRpcBody);
		input.setContentType(ContentType.APPLICATION_OCTET_STREAM.getMimeType());
		httppost.setEntity(input);
		httppost.addHeader("username", rpcRequest.username);
		httppost.addHeader("destination", rpcRequest.rpcDestination.name());
		httppost.addHeader("method", rpcRequest.methodName);
		httppost.addHeader("returnRequired", Boolean.toString(returnRequired));
		httppost.addHeader("timeoutMS", Integer.toString(timeoutMS));
		httppost.addHeader("compressed", "zip");
		httppost.addHeader("class",VCellApiRpcBody.class.getCanonicalName());
		httppost.addHeader("Authorization", "Bearer "+legacyToken());
		if (specialProperties!=null) {
			httppost.addHeader("specialProperties", Arrays.asList(specialProperties).toString());
		}
	
		if (lg.isInfoEnabled()) {
			lg.info("Executing request to submit rpc call " + httppost.getRequestLine());
		}

		ResponseHandler<Serializable> handler = new ResponseHandler<Serializable>() {

			public Serializable handleResponse(final HttpResponse response) throws ClientProtocolException, IOException {
				int status = response.getStatusLine().getStatusCode();
				if (lg.isInfoEnabled()) {
					lg.info("in rpc response handler, status="+status);
				}
				if (status == 200) {
					HttpEntity entity = response.getEntity();
					try {
						ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
						entity.writeTo(byteArrayOutputStream);
						byte[] returnValueBytes = byteArrayOutputStream.toByteArray();
						Serializable returnValue = fromCompressedSerialized(returnValueBytes);
						if (returnRequired) {
							if (returnValue instanceof Exception){
								Exception e = (Exception)returnValue;
								e.printStackTrace();
								lg.error("vcellapi rpc failure, method="+rpcRequest.methodName+": "+e.getMessage(),e);
								throw new ClientProtocolException("vcellapi rpc failure, method="+rpcRequest.methodName+": "+e.getMessage(),e);
							} else {
								if (lg.isInfoEnabled()) {
									lg.info("returning normally from rpc response handler ("+toStringTruncated(returnValue)+")");
								}
								return returnValue;
							}
						} else {
							if (lg.isInfoEnabled()) {
								lg.info("returning null from rpc response handler (returnRequired==false)");
							}
							return null;
						}
					} catch (ClassNotFoundException | IllegalStateException e1) {
						e1.printStackTrace();
						lg.error("vcellapi rpc failure deserializing return value, method="+rpcRequest.methodName+": "+e1.getMessage(),e1);
						throw new RuntimeException("vcellapi rpc failure deserializing return value, method="+rpcRequest.methodName+": "+e1.getMessage(),e1);
					}
					
				} else {
					return throwExceptionWithCause(response.getEntity(), rpcDestination.toString(), rpcRequest.methodName, status);
				}
			}

		};
		Serializable returnedValue = httpclient.execute(httppost,handler,httpClientContext);
		if (lg.isInfoEnabled()) {
			lg.info("returned from vcellapi rpc method="+rpcDestination+":"+rpcRequest.methodName+"()");
		}
		return returnedValue;
	}
	
	private static String toStringTruncated(Object obj) {
		return toStringTruncated(obj, 30);
	}

	private static String toStringTruncated(Object obj, int maxlength) {
		if (obj == null) {
			return "null";
		}
		String str = obj.toString();
		if (str.length() <= maxlength) {
			return str;
		}else {
			return str.substring(0, maxlength-4)+"...";
		}
	}


	
	public static Serializable fromCompressedSerialized(byte[] objData) throws ClassNotFoundException, java.io.IOException {
		java.io.ByteArrayInputStream bis = new java.io.ByteArrayInputStream(objData);
		InflaterInputStream iis = new InflaterInputStream(bis);
		java.io.ObjectInputStream ois = new java.io.ObjectInputStream(iis);
		Serializable cacheClone = (Serializable) ois.readObject();
		ois.close();
		bis.close();
		return cacheClone;
	}

	public static Serializable throwExceptionWithCause(HttpEntity entity,String rpcDestinationStr,String rpcRequestMethodName,int status) throws IOException, ClientProtocolException {
//		HttpEntity entity = response.getEntity();
		Serializable returnValue = null;
		ByteArrayOutputStream byteArrayOutputStream = new ByteArrayOutputStream();
		entity.writeTo(byteArrayOutputStream);
		byte[] returnValueBytes = byteArrayOutputStream.toByteArray();
		try {
			returnValue = fromCompressedSerialized(returnValueBytes);
		} catch (Exception e) {
			//ignore, later code will read response as plain text if necessary
		}
		if(returnValue instanceof Exception) {//e.g.ServerRejectedSaveException
			throw new ClientProtocolException(((Exception)returnValue).getMessage(),(Exception)returnValue);
		}
		String message = null;
		try (BufferedReader reader = new BufferedReader(new InputStreamReader(new ByteArrayInputStream(returnValueBytes)));){
			message = reader.lines().collect(Collectors.joining());
		}
		lg.error("RPC method "+rpcDestinationStr+":"+rpcRequestMethodName+"() failed: response status: " + status + "\nreason: " + message);
		throw new ClientProtocolException("RPC method "+rpcDestinationStr+":"+rpcRequestMethodName+"() failed: response status: " + status + "\nreason: " + message,(returnValue instanceof Exception?(Exception)returnValue:null));
	}
	
}
