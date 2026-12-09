package org.vcell.api.utils;

import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.resource.ResourceUtil;
import com.google.gson.Gson;
import com.nimbusds.oauth2.sdk.ParseException;
import org.vcell.api.client.VCellApiClient;
import org.vcell.restclient.ApiException;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyManagementException;
import java.security.KeyStoreException;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;

public final class Auth0ConnectionUtils {
    private static String showLoginPopUpIndexString = "showLoginPopUp";

    private final VCellApiClient vcellApiClient;

    /**
    Only use this constructor for VCell admin dev main, and to create the injector
     */
    public Auth0ConnectionUtils(){
        try {
            this.vcellApiClient = new VCellApiClient("vcell-dev.cam.uchc.edu", 443, "/api/v0");
        } catch (KeyManagementException | NoSuchAlgorithmException | KeyStoreException e) {
            throw new RuntimeException(e);
        }
    }
    public Auth0ConnectionUtils(VCellApiClient vcellApiClient) {this.vcellApiClient = vcellApiClient;}

    public boolean isVCellIdentityMapped() throws ApiException {
        return vcellApiClient.isVCellIdentityMapped();
    }

    public void auth0SignIn(boolean withoutSigningIn) throws ApiException {
        this.auth0SignIn(withoutSigningIn, false);
    }

    /**
     * Signs in through the browser (signing up first, on Auth0's sign-up screen, if {@code signUp}); or, if
     * {@code withoutSigningIn}, builds the REST client with no credentials, for a session that is not signed in
     * (docs/api-v2-anonymous-access-design.md §4.2), which sends no token on any request.
     */
    public void auth0SignIn(boolean withoutSigningIn, boolean signUp) throws ApiException {
        try{
            boolean bIgnoreHostMismatch = PropertyLoader.getBooleanProperty(PropertyLoader.sslIgnoreHostMismatch, false);
            boolean bIgnoreCertProblems = PropertyLoader.getBooleanProperty(PropertyLoader.sslIgnoreCertProblems, false);
            boolean ignoreSSLCertProblems = bIgnoreCertProblems || bIgnoreHostMismatch;
            if (!withoutSigningIn) vcellApiClient.authenticate(ignoreSSLCertProblems, signUp);
            else vcellApiClient.createNotSignedInClient(ignoreSSLCertProblems);
        } catch (ApiException | URISyntaxException | IOException | ParseException e){
            throw new RuntimeException(e);
        }
    }

    /**
     * Whether the pending browser sign-in's VCell identity is found ({@link VCellApiClient#isPendingSignInMapped}); throws
     * {@link org.vcell.util.UserCancelException} if the sign-in was cancelled meanwhile.
     */
    public boolean isSignInIdentityMapped() throws ApiException {
        return vcellApiClient.isPendingSignInMapped();
    }

    /**
     * The browser sign-in's VCell identity is confirmed: it becomes the session's ({@link VCellApiClient#commitSignIn}).
     * False if there was none to commit, because it was cancelled.
     */
    public boolean commitSignIn() {
        return vcellApiClient.commitSignIn();
    }

    /**
     * Cancels any browser sign-in still under way ({@link VCellApiClient#cancelPendingSignIn}): the user chose something
     * else. Safe from any thread, and when there is none.
     */
    public void cancelPendingSignIn() {
        vcellApiClient.cancelPendingSignIn();
    }

    /** The sign-in did not complete: the session's client stays as it was ({@link VCellApiClient#abandonSignIn}). */
    public void abandonSignIn() {
        vcellApiClient.abandonSignIn();
    }

    public String getAuth0MappedUser() throws ApiException {
        try {
            return vcellApiClient.getVCellUserNameFromAuth0Mapping();
        } catch (ApiException e) {
            throw new RuntimeException(e);
        }
    }

    public void logOut(){
        vcellApiClient.logOut();
    }

    private static Path getAppPropertiesPath() throws IOException {
        Path appProperties = Path.of(ResourceUtil.getVcellHome().getAbsolutePath(), "/properties.json");
        if (!Files.exists(appProperties)) {
            Files.createFile(appProperties);
        }
        return appProperties;
    }

    public static boolean shouldWeShowLoginPopUp() throws IOException {
        Path appPropertiesPath = getAppPropertiesPath();
        Gson gson = new Gson();
        HashMap<String, Object> jsonMap = gson.fromJson(Files.readString(appPropertiesPath), HashMap.class);

        if (jsonMap == null || !jsonMap.containsKey(showLoginPopUpIndexString)) {
            return true;
        }
        boolean loggedIn = (boolean) jsonMap.get(showLoginPopUpIndexString);
        return loggedIn;
    }

    public static void setShowLoginPopUp(boolean showLoginPopUp) {
        Path appPropertiesPath = null;
        try {
            appPropertiesPath = getAppPropertiesPath();
            Gson gson = new Gson();
            HashMap<String, Object> jsonMap = gson.fromJson(Files.readString(appPropertiesPath), HashMap.class);
            jsonMap = jsonMap == null ? new HashMap<>() : jsonMap;
            jsonMap.put(showLoginPopUpIndexString, showLoginPopUp);
            String jsonString = gson.toJson(jsonMap);
            Files.write(appPropertiesPath, jsonString.getBytes());
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

}
