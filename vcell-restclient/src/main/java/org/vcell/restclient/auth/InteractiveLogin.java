package org.vcell.restclient.auth;

import com.nimbusds.oauth2.sdk.*;
import com.nimbusds.oauth2.sdk.http.HTTPRequest;
import com.nimbusds.oauth2.sdk.http.HTTPResponse;
import com.nimbusds.oauth2.sdk.id.Audience;
import com.nimbusds.oauth2.sdk.id.ClientID;
import com.nimbusds.oauth2.sdk.id.State;
import com.nimbusds.oauth2.sdk.pkce.CodeChallengeMethod;
import com.nimbusds.oauth2.sdk.pkce.CodeVerifier;
import com.nimbusds.openid.connect.sdk.OIDCTokenResponse;
import com.nimbusds.openid.connect.sdk.OIDCTokenResponseParser;
import com.nimbusds.openid.connect.sdk.op.OIDCProviderMetadata;
import com.nimbusds.openid.connect.sdk.token.OIDCTokens;
import com.sun.net.httpserver.HttpServer;
import net.minidev.json.JSONObject;
import org.vcell.util.UserCancelException;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.reflect.InvocationTargetException;
import java.net.*;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Predicate;

public class InteractiveLogin {
    public final static String authClientID = "cjoWhd7W8A8znf7Z7vizyvKJCiqTgRtf";
    public final static String authDomain = "https://dev-dzhx7i2db3x3kkvq.us.auth0.com";

    /** Queued in place of a redirect URI when the user cancels; redirect URIs always start with a path. */
    private static final String LOGIN_CANCELLED = "login cancelled";

    /** What the login window's Contact VCell button does, given the window to own any dialog; null hides it. */
    private static volatile Consumer<Component> contactVCellAction = null;

    /** Set by the desktop client, so the login window can offer to contact VCell. */
    public static void setContactVCellAction(Consumer<Component> action) {
        InteractiveLogin.contactVCellAction = action;
    }

    /** Opens the login page in a browser; false if it could not. */
    private static volatile Predicate<URI> browserOpener = SystemBrowser::open;

    /**
     * Replaces how the login page is opened (tests, and the debug bridge's stand-in for a browser); null restores the
     * system browser. The opener answers whether it opened the page: false shows the login address instead.
     */
    public static void setBrowserOpener(Predicate<URI> opener) {
        InteractiveLogin.browserOpener = opener == null ? SystemBrowser::open : opener;
    }

    /**
     * A login in progress, from its start until it returns: the browser's redirect reaches it through its queue, and
     * cancelling it ends its wait at once with {@link UserCancelException#CANCEL_GENERIC}, before or during the wait.
     */
    static final class PendingLogin {
        private final BlockingQueue<String> redirects = new LinkedBlockingQueue<>();  // unbounded: a cancel is never refused
        private volatile boolean cancelled = false;

        void cancel() {
            this.cancelled = true;
            this.redirects.offer(LOGIN_CANCELLED);
        }

        void redirected(String redirectURI) {
            this.redirects.offer(redirectURI);
        }

        /** The browser's redirect, or null if none came in time; throws if the login was cancelled. */
        String awaitRedirect(long timeout, TimeUnit unit) throws InterruptedException {
            this.throwIfCancelled();
            String redirectURI = this.redirects.poll(timeout, unit);
            this.throwIfCancelled();
            return redirectURI;
        }

        void throwIfCancelled() {
            if (this.cancelled) throw UserCancelException.CANCEL_GENERIC;
        }

        boolean isCancelled() {
            return this.cancelled;
        }
    }

    /** The login in progress, if any: at most one, since a new login supersedes the one before it. */
    private static final AtomicReference<PendingLogin> pendingLogin = new AtomicReference<>();

    /** Starts a login, cancelling any login still in progress: the newest sign-in is the one the user wants. */
    static PendingLogin beginLogin() {
        PendingLogin login = new PendingLogin();
        PendingLogin superseded = pendingLogin.getAndSet(login);
        if (superseded != null) superseded.cancel();
        return login;
    }

    /** The login has returned, one way or another: nothing is left to cancel. */
    static void endLogin(PendingLogin login) {
        pendingLogin.compareAndSet(login, null);
    }

    /**
     * Cancels the login in progress, if any, from any thread: a login waiting for the browser stops waiting, closes its
     * callback server and throws {@link UserCancelException#CANCEL_GENERIC}; one not yet waiting throws as soon as it
     * gets there, and one past the browser throws before it returns. True if there was one to cancel.
     */
    public static boolean cancelPendingLogin() {
        PendingLogin login = pendingLogin.getAndSet(null);
        if (login == null) return false;
        login.cancel();
        return true;
    }

    /** Whether a login is in progress (waiting for the browser, typically). */
    public static boolean isLoginPending() {
        return pendingLogin.get() != null;
    }



    private InteractiveLogin() {
    }

    public static AuthApiClient login() throws URISyntaxException, IOException, ParseException {
        return login(new URI(authDomain), new URI("https://vcell.cam.uchc.edu"), false);
    }

    /**
     *  1. Goes to the authorization server, gather metadata about it's OIDC configuration
     *  (ex. Scopes supported, signing methods supported, auth and token endpoint, response types...)
     *  <br>
     *  2. Find a port available on local host, specifying the server to be created with a preset path for authentication related calls.
     *  The path, port, and domain (localhost) need to be approved on the Auth0 end pre-emptively.
     *  <br>
     *  3. Create a custom URI that contains scope, callback URL, code-verifier, state, and OIDC metadata
     *  <br>
     *  4. Spin up the local host callback URL, waiting to receive notification from the Auth0 server
     *  <br>
     *  5. Once the Auth0 server responds to the callback URL, which in this case is our local host server. The exchange token is given.
     *  <br>
     *  6. The exchange token is sent to Auth0 server, used to receive an OIDC token. One time use only.
     *  <br>
     *  7. Create an HTTP client with the OIDC token suite (refresh, ID, access, etc...), and return it.
     *  <br>
     *  P.S: This HTTP client created has an automated refresh capability for the access token, allowing users to stay logged in
     *  for an extended period of time.
     * @param authServerUri
     * @param apiBaseUri
     * @param ignoreSSLCertProblems
     * @return
     * @throws URISyntaxException
     * @throws IOException
     * @throws ParseException
     */

    public static AuthApiClient login(URI authServerUri, URI apiBaseUri, boolean ignoreSSLCertProblems) throws URISyntaxException, IOException, ParseException {
        return login(authServerUri, apiBaseUri, ignoreSSLCertProblems, false);
    }

    /** As {@link #login(URI, URI, boolean)}, but opening the authorization server's sign-up screen if {@code signUp}. */
    public static AuthApiClient login(URI authServerUri, URI apiBaseUri, boolean ignoreSSLCertProblems, boolean signUp) throws URISyntaxException, IOException, ParseException {
        PendingLogin login = beginLogin();
        try {
            AuthApiClient signedIn = login(login, authServerUri, apiBaseUri, ignoreSSLCertProblems, signUp);
            login.throwIfCancelled();   // cancelled while the code was exchanged for tokens: the sign-in is not wanted
            return signedIn;
        } finally {
            endLogin(login);
        }
    }

    private static AuthApiClient login(PendingLogin login, URI authServerUri, URI apiBaseUri, boolean ignoreSSLCertProblems, boolean signUp) throws URISyntaxException, IOException, ParseException {
        URI successRedirectURI = new URI(apiBaseUri+( apiBaseUri.getHost().equals("localhost")?  "" : "/login_success"));

        // Retrieve OpenID Provider Metadata
        URI metadata_endpoint = new URI(authServerUri + "/.well-known/openid-configuration");
        HTTPRequest httpRequest = new HTTPRequest(HTTPRequest.Method.GET, metadata_endpoint);
        HTTPResponse metaDataResponse = httpRequest.send();
        JSONObject jsonObject = metaDataResponse.getContentAsJSONObject();
        OIDCProviderMetadata oidcProviderMetadata = OIDCProviderMetadata.parse(jsonObject);

        State state = new State();

        // all ports must be registered as http://localhost:<port>/oidc_test_callback in Auth0 redirect URI.
        // specific ports (ending with 111) are chosen from dynamic/private port range 49152-65535
        // to avoid conflicts with other services and be tolerated by firewalls.
        //
        // corresponding redirect URI registration in Auth0:
        //   http://localhost:51111/oidc_test_callback,http://localhost:52111/oidc_test_callback,
        //   http://localhost:53111/oidc_test_callback,http://localhost:54111/oidc_test_callback,
        //   http://localhost:55111/oidc_test_callback,http://localhost:56111/oidc_test_callback,
        //   http://localhost:57111/oidc_test_callback,http://localhost:58111/oidc_test_callback,
        //   http://localhost:59111/oidc_test_callback,http://localhost:60111/oidc_test_callback,
        //   http://localhost:61111/oidc_test_callback,http://localhost:62111/oidc_test_callback,
        //   http://localhost:63111/oidc_test_callback,http://localhost:64111/oidc_test_callback,
        //   http://localhost:65111/oidc_test_callback

        // selected ports which are registered
        List<Integer> auth0_redirect_ports = Arrays.asList(51111, 52111, 53111, 54111, 55111, 56111, 57111, 58111, 59111,
                60111, 61111, 62111, 63111, 64111, 65111);
        // Bound up front, because the redirect URI has to name the port we actually hold.
        HttpServer callbackServer = createCallbackServer(auth0_redirect_ports);
        int localHttpServerPort = callbackServer.getAddress().getPort();
        String callback_endpoint_path = "/oidc_test_callback";

        URI redirectURI = new URI("http://" + "localhost" + ":" + localHttpServerPort + callback_endpoint_path);
        Scope scope = new Scope("openid", "email", "profile", "offline_access"); //, "email"); //, "profile", "offline_access");

        CodeVerifier codeVerifier = new CodeVerifier();
        URI authRequestURI = getAuthRequestURI(oidcProviderMetadata, redirectURI, new ClientID(authClientID), scope, state, codeVerifier, apiBaseUri, signUp);

        final AuthorizationResponse authorizationResponse;
        if (GraphicsEnvironment.isHeadless()) {
            // no window to show the login address in, so copy/paste it and the redirect URL through the console
            callbackServer.stop(0);   // nothing will call back into it on this path
            authorizationResponse = getAuthorizationResponseManual(authRequestURI);
        } else {
            // the browser is redirected back to the local web server, however the login page was opened
            authorizationResponse = getAuthorizationResponseAutomated(login, callbackServer, callback_endpoint_path, authRequestURI, successRedirectURI);
            SystemBrowser.requestForeground();
        }

        OIDCTokens oidcTokens = exchangeCodeForTokens(authorizationResponse, oidcProviderMetadata.getTokenEndpointURI(), new ClientID(authClientID), scope, redirectURI, codeVerifier);

        return new AuthApiClient(apiBaseUri, oidcProviderMetadata.getTokenEndpointURI(), oidcTokens.getAccessToken(), oidcTokens.getRefreshToken(), ignoreSSLCertProblems);
    }

    /**
     * Bind the login callback server to the first of {@code potentialPorts} that is free, and
     * return it still bound. The caller owns it and must {@code stop} it.
     * <p>
     * Deliberately no separate "is this port free" probe. Two ways that went wrong:
     * <ul>
     * <li>a plain {@code new ServerSocket(port)} binds the wildcard address, which macOS allows
     *     even while another process holds {@code 127.0.0.1:port} — so it called a port free that
     *     the loopback-scoped {@link HttpServer} then could not bind. A second running VCell
     *     client is exactly that case.</li>
     * <li>probing with an {@code HttpServer} and stopping it does not help either: {@code stop}
     *     does not release the socket promptly, so the real bind that follows fails on the very
     *     port just found to be free.</li>
     * </ul>
     * Binding once and keeping it removes both the address mismatch and the gap between checking
     * and using.
     */
    static HttpServer createCallbackServer(List<Integer> potentialPorts) throws IOException {
        IOException lastFailure = null;
        for (int port: potentialPorts) {
            try {
                return HttpServer.create(new InetSocketAddress("localhost", port), 0);
            } catch (IOException e) {
                lastFailure = e;    // in use, try the next one
            }
        }
        throw new IOException("Could not open a login callback server on any registered port "
                + potentialPorts + ". Another VCell client is probably already running - close it "
                + "and try again.", lastFailure);
    }

    private static AuthorizationResponse getAuthorizationResponseManual(URI authRequestURI) throws IOException, ParseException {
        AuthorizationResponse authorizationResponse;
        System.out.println(
                "1) Please open the following URL in your browser:\n    " + authRequestURI + "\n" +
                        "2) Grant the requested permissions\n" +
                        "3) Copy the URL of the page you are redirected to and paste it below:");
        // read code from console
        try (BufferedReader br = new BufferedReader(new InputStreamReader(System.in))) {
            String authorizationResponseURL = br.readLine();
            if (authorizationResponseURL == null) {
                throw new IOException("No redirect URL was entered on the console, so the login could not finish.");
            }
            authorizationResponse = AuthorizationResponse.parse(URI.create(authorizationResponseURL));
        }
        return authorizationResponse;
    }

    /**
     * 1. Create an HTTP server with a /ping endpoint for ensuring it's alive, and a call back endpoint that has already been approved by
     * Auth0.
     * <br>
     * 2. Set the call back path to accept the redirect URI given in an HTTP data packet.
     * <br>
     * 3. Redirect the user to the auth request URI in their browser, which either prompts them to a login screen or directly
     * takes them to the redirect URL if they are already logged in.
     * <br>
     * 4. Receive the authorization response when the Auth0 endpoint redirects us to our localhost server
     * @param localHttpServerPort
     * @param callback_endpoint_path
     * @param authRequestURI
     * @param successRedirectURI
     * @return AuthorizationResponse
     * @throws IOException
     * @throws ParseException
     */

    static AuthorizationResponse getAuthorizationResponseAutomated(PendingLogin login, HttpServer httpServer, String callback_endpoint_path, URI authRequestURI, URI successRedirectURI) throws IOException, ParseException {
        AuthorizationResponse authorizationResponse;
        JDialog loginAddressWindow = null;

        InetSocketAddress addr = httpServer.getAddress();
        int localHttpServerPort = addr.getPort();
        try {
            String expectedPingResponse = "alive";
            httpServer.createContext("/ping", exchange -> {
                exchange.sendResponseHeaders(200, expectedPingResponse.length());
                exchange.getResponseBody().write(expectedPingResponse.getBytes());
                exchange.getResponseBody().close();
            });
            httpServer.createContext(callback_endpoint_path, exchange -> {
                System.out.println("received redirect URI with authorization code from web server");
                login.redirected(exchange.getRequestURI().toString());
                System.out.println("added redirect URI to queue");
                // redirect the user to https://vcellapi-test.cam.uchc.edu with a 303 status
                exchange.getResponseHeaders().add("Location", String.valueOf(successRedirectURI));
                //exchange.getResponseHeaders().add("Location", "https://vcellapi-test.cam.uchc.edu/login_success");
                exchange.sendResponseHeaders(303, -1);
                exchange.close();
            });

            httpServer.setExecutor(null);
            httpServer.start();
            System.out.println("http server started on port "+localHttpServerPort+" and listening on paths "+callback_endpoint_path+" and /ping");

            // ping http server to make sure it is running at path /ping, expecting response of "alive"
            //URL url = new URL("http://" + addr.getHostName() + ":" + addr.getPort() + "/ping?hello=world");
            URL url = new URL("http://" + "localhost" + ":" + addr.getPort() + "/ping?hello=world");
            System.out.println("pinging http server at "+url);
            pingHttpServer(url, expectedPingResponse);
            System.out.println("ping response received - http server is running");

            // open browser to authRequestURI
            System.out.println("opening browser to "+authRequestURI);
            login.throwIfCancelled();   // cancelled before the browser was asked: don't open it
            if (!InteractiveLogin.browserOpener.test(authRequestURI)) {
                System.out.println("no browser could be opened, showing the login address instead");
                loginAddressWindow = InteractiveLogin.showLoginAddress(authRequestURI, login::cancel);
            }

            System.out.println("waiting up to 10 minutes for authorization code from web server via queue");
            // wait for authorization response from web server; a cancel (the login address window's, or the user
            // choosing something else in VCell: cancelPendingLogin) ends the wait at once
            String authorizationCodeURI = login.awaitRedirect(600, TimeUnit.SECONDS);
            System.out.println("authorization code " + authorizationCodeURI + " received from web server via queue");
            if (authorizationCodeURI == null) {
                String message = "If you desire to login, please click Account -> Login, for the login window has expired.";
                JOptionPane.showMessageDialog(null, message,
                        "Restart the Application", JOptionPane.ERROR_MESSAGE, null);
                throw new RuntimeException("Authorization code not received");
            }
            authorizationResponse = AuthorizationResponse.parse(URI.create(authorizationCodeURI));
            System.out.println("authorization code parsed");
        } catch (InterruptedException e) {
            throw new RuntimeException(e);
        } finally {
            if (loginAddressWindow != null) EventQueue.invokeLater(loginAddressWindow::dispose);
            System.out.println("shutting down http server");
            httpServer.stop(0);
            System.out.println("shut down http server");
        }
        return authorizationResponse;
    }

    /**
     * Show the login address in a window, for when no browser could be opened. The user opens it in a browser
     * themselves; the redirect still reaches the local web server, so there is nothing to paste back.
     * Closing or cancelling the window runs {@code onCancel}. The caller disposes the window.
     */
    private static JDialog showLoginAddress(URI authRequestURI, Runnable onCancel) throws InterruptedException {
        AtomicReference<JDialog> loginAddressWindow = new AtomicReference<>();
        Runnable createWindow = () -> loginAddressWindow.set(InteractiveLogin.createLoginAddressWindow(authRequestURI, onCancel));
        if (EventQueue.isDispatchThread()) {
            createWindow.run();
            return loginAddressWindow.get();
        }
        try {
            EventQueue.invokeAndWait(createWindow);
        } catch (InvocationTargetException e) {
            throw new RuntimeException("Could not show the login address", e.getCause());
        }
        return loginAddressWindow.get();
    }

    private static JDialog createLoginAddressWindow(URI authRequestURI, Runnable onCancel) {
        JTextField addressField = new JTextField(authRequestURI.toString(), 40);
        addressField.setEditable(false);
        addressField.getAccessibleContext().setAccessibleName("Login address");
        InteractiveLogin.selectFromStart(addressField);

        JButton copyButton = new JButton("Copy Link");
        copyButton.addActionListener(event -> {
            StringSelection address = new StringSelection(authRequestURI.toString());
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(address, null);
            addressField.requestFocusInWindow();
            InteractiveLogin.selectFromStart(addressField);
        });
        JButton cancelButton = new JButton("Cancel");
        cancelButton.addActionListener(event -> onCancel.run());

        JDialog loginAddressWindow = new JDialog((Frame) null, "Log In to VCell", false);

        JPanel message = new JPanel();
        message.setLayout(new BoxLayout(message, BoxLayout.Y_AXIS));
        InteractiveLogin.addLine(message, new JLabel("VCell was not able to open your web browser."));
        InteractiveLogin.addGap(message);
        InteractiveLogin.addLine(message, new JLabel("If you paste the following link into your browser, VCell can complete its login procedure:"));
        InteractiveLogin.addLine(message, addressField);
        boolean isLinux = SystemBrowser.isFreedesktopPlatform();
        if (isLinux) {
            InteractiveLogin.addGap(message);
            InteractiveLogin.addLine(message, new JLabel("You may be missing a system library necessary for VCell to open a web browser."));
            InteractiveLogin.addLine(message, new JLabel("Try to install the following packages:"));
            InteractiveLogin.addIndentedLine(message, new JLabel("<html>Debian based systems: <code>gvfs-backends</code>, <code>xdg-utils</code></html>"));
            InteractiveLogin.addIndentedLine(message, new JLabel("<html>Fedora / Arch based: <code>gvfs</code>, <code>xdg-utils</code></html>"));
        }
        Consumer<Component> contactAction = InteractiveLogin.contactVCellAction;
        if (contactAction != null) {
            JButton contactButton = new JButton("Contact VCell");
            contactButton.addActionListener(event -> contactAction.accept(loginAddressWindow));
            InteractiveLogin.addGap(message);
            InteractiveLogin.addLine(message, new JLabel(isLinux
                    ? "If adding the packages does not fix the problem, please contact VCell here:"
                    : "If this keeps happening, please contact VCell here:"));
            InteractiveLogin.addLine(message, contactButton);
        }

        JOptionPane optionPane = new JOptionPane(message, JOptionPane.WARNING_MESSAGE, JOptionPane.DEFAULT_OPTION,
                null, new Object[]{copyButton, cancelButton}, copyButton);
        loginAddressWindow.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        loginAddressWindow.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent event) {
                onCancel.run();
            }
        });
        loginAddressWindow.setContentPane(optionPane);
        loginAddressWindow.getRootPane().setDefaultButton(copyButton);
        loginAddressWindow.pack();
        loginAddressWindow.setLocationRelativeTo(null);
        loginAddressWindow.setVisible(true);
        return loginAddressWindow;
    }

    private static void addLine(JPanel panel, JComponent line) {
        line.setAlignmentX(Component.LEFT_ALIGNMENT);
        // only the link field widens with the window; a button keeps its own size
        int maximumWidth = line instanceof JTextField ? Integer.MAX_VALUE : line.getPreferredSize().width;
        line.setMaximumSize(new Dimension(maximumWidth, line.getPreferredSize().height));
        panel.add(line);
    }

    private static void addIndentedLine(JPanel panel, JComponent line) {
        line.setBorder(BorderFactory.createEmptyBorder(0, 16, 0, 0));
        InteractiveLogin.addLine(panel, line);
    }

    private static void addGap(JPanel panel) {
        panel.add(Box.createVerticalStrut(12));
    }

    /** Select all of the field's text with the caret at the start, so it shows the address's beginning. */
    private static void selectFromStart(JTextField field) {
        field.setCaretPosition(field.getText().length());
        field.moveCaretPosition(0);
    }

    private static void pingHttpServer(URL url, String expectedPingResponse) throws IOException, InterruptedException {
        System.out.println("sleeping 1 second to allow http server to start");
        //Thread.sleep(1000);
        HttpURLConnection con = (HttpURLConnection) url.openConnection();
        con.setRequestMethod("GET");
        con.setConnectTimeout(600 * 100); //milliseconds to seconds
        con.connect();
        int responseCode = con.getResponseCode();
        if (responseCode != 200) {
            throw new RuntimeException("http server ping failed with response code " + responseCode);
        }
        BufferedReader in = new BufferedReader(new InputStreamReader(con.getInputStream()));
        String inputLine;
        StringBuilder response = new StringBuilder();
        while ((inputLine = in .readLine()) != null) {
            response.append(inputLine);
        }
        in .close();
        if (!expectedPingResponse.contentEquals(response)) {
            throw new RuntimeException("http server ping failed with response " + response);
        }
        System.out.println("http server ping successful");
    }

    /**
     * Create a URI that contains the clientID, scope, redirectURI, state (essentially a session ID for the current transaction),
     * and a challenge code.
     * This URI is used to initiate the authentication process.
     * @param oidcProviderMetadata
     * @param redirectURI
     * @param clientID
     * @param scope
     * @param state
     * @param codeVerifier
     * @return URI
     * @throws URISyntaxException
     * @throws IOException
     * @throws ParseException
     */
    private static URI getAuthRequestURI(OIDCProviderMetadata oidcProviderMetadata, URI redirectURI, ClientID clientID,
                                         Scope scope, State state, CodeVerifier codeVerifier, URI audience, boolean signUp) throws URISyntaxException, IOException, ParseException {
        // Create the authorization request
        URI authorizationEndpoint = oidcProviderMetadata.getAuthorizationEndpointURI();

        String audiencePort = audience.getHost().equals("localhost") ? ":" + audience.getPort() : "";
        var authorizationRequest = new AuthorizationRequest.Builder(new ResponseType("code"), clientID)
                .endpointURI(authorizationEndpoint)
                .redirectionURI(redirectURI)
                .customParameter("audience", audience.getScheme() + "://" + audience.getHost() + audiencePort)
                .customParameter("prompt", "select_account")
                .state(state)
                .scope(scope) // Add any other required scopes
                .codeChallenge(codeVerifier, CodeChallengeMethod.S256);
        // Auth0's hosted login opens on its sign-up screen rather than its log-in screen
        if (signUp) authorizationRequest.customParameter("screen_hint", "signup");
        return authorizationRequest.build().toURI();
    }

    /**
     * 1. Take the authorization response. Inside it has a one use token which gets extracted.
     * <br>
     * 2. With this one use token in conjecture with the code verifier, they can be exchanged for the ID token, access token, and refresh token
     * if that is allowed.
     * <br>
     * P.S: The code verifier is used so that Auth0 is sure that who started this authentication process is the same individual who's
     * exchanging this token.
     * @param authorizationResponse
     * @param tokenEndpoint
     * @param clientID
     * @param scope
     * @param redirectURI
     * @param codeVerifier
     * @return
     * @throws URISyntaxException
     * @throws IOException
     * @throws ParseException
     */

    private static OIDCTokens exchangeCodeForTokens(AuthorizationResponse authorizationResponse, URI tokenEndpoint, ClientID clientID, Scope scope, URI redirectURI, CodeVerifier codeVerifier) throws URISyntaxException, IOException, ParseException {

        if (!authorizationResponse.indicatesSuccess()) {
            throw new RuntimeException("Authorization failed!");
        }

        AuthorizationSuccessResponse successResponse = (AuthorizationSuccessResponse) authorizationResponse;

        final AuthorizationCode authorizationCode = successResponse.getAuthorizationCode();

        AuthorizationCodeGrant codeGrant = new AuthorizationCodeGrant(authorizationCode, redirectURI, codeVerifier);

        TokenRequest tokenRequest = new TokenRequest(tokenEndpoint, clientID, codeGrant, scope);
        System.out.println("tokenRequest URL = " + tokenRequest.toHTTPRequest().getURL());
        System.out.println("tokenRequest Query = " + tokenRequest.toHTTPRequest().getQuery());
        System.out.println("tokenRequest Headers = " + tokenRequest.toHTTPRequest().getHeaderMap());
        System.out.println("tokenRequest Method = " + tokenRequest.toHTTPRequest().getMethod());
        HTTPResponse tokenHTTPResp = tokenRequest.toHTTPRequest().send();
        TokenResponse response = OIDCTokenResponseParser.parse(tokenHTTPResp);

        if (!response.indicatesSuccess()) {
            // The request failed, check the error message
            TokenErrorResponse errorResponse = (TokenErrorResponse) response;
            throw new RuntimeException("Request failed, error: " + errorResponse.getErrorObject());
        }

        OIDCTokenResponse oidcTokenResponse = (OIDCTokenResponse) response;
        return oidcTokenResponse.getOIDCTokens();
    }

    public static void logOut(){

    }
}