package org.vcell.restclient.auth;

/**
 * The sign-in cannot be renewed: the token endpoint refused the refresh token (an error response), or there is no
 * refresh token. Unlike a transport failure on the way to the token endpoint (a network blip), asking again will not
 * help; the user has to sign in again.
 */
public class TokenRefreshRefusedException extends RuntimeException {

    public TokenRefreshRefusedException(String message) {
        super(message);
    }
}
