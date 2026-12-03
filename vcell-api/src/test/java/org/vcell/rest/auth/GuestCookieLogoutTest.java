package org.vcell.rest.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.restlet.Context;
import org.restlet.Request;
import org.restlet.Response;
import org.restlet.data.ChallengeResponse;
import org.restlet.data.ChallengeScheme;
import org.restlet.data.Cookie;
import org.restlet.data.Method;
import org.vcell.rest.UserService;
import org.vcell.rest.VCellCookieAuthenticator;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import cbit.vcell.modeldb.ApiAccessToken;

/**
 * Logging out of the v0 web pages invalidates the session's access token, except the guest's: that token is shared by
 * every guest desktop, so logging out ends the browser session without invalidating it.
 */
@Tag("Fast")
public class GuestCookieLogoutTest {

	private static final String COOKIE = "org.vcell.auth";

	private static final class FakeUserService extends UserService {
		final List<String> invalidated = new ArrayList<>();

		FakeUserService() { super(null); }

		@Override
		public ApiAccessToken getApiAccessToken(String token, boolean validateJwt) {
			User user = token.startsWith("guest") ? User.VCELL_GUEST : new User("alice", new KeyValue("17"));
			return new ApiAccessToken(new KeyValue("1"), token, new KeyValue("2"), user,
					new Date(), new Date(System.currentTimeMillis() + 60_000), ApiAccessToken.AccessTokenStatus.created);
		}

		@Override
		public void invalidateApiAccessToken(String accessToken) {
			invalidated.add(accessToken);
		}
	}

	private static final class TestAuthenticator extends VCellCookieAuthenticator {
		TestAuthenticator(FakeUserService userService) {
			super(userService, new CookieVerifier(userService), new Context(), true, "realm", "MyExtraSecretKey".getBytes());
			setCookieName(COOKIE);
		}

		void logoutWith(String token) throws Exception {
			String cookieValue = formatCredentials(new ChallengeResponse(ChallengeScheme.HTTP_COOKIE, CustomAuthHelper.ACCESS_TOKEN, token));
			Request request = new Request(Method.GET, "http://localhost:8080/api/v0/logout");
			request.getCookies().add(new Cookie(COOKIE, cookieValue));
			logout(request, new Response(request));
		}
	}

	@Test
	public void loggingOutKeepsTheSharedGuestToken() throws Exception {
		FakeUserService users = new FakeUserService();
		TestAuthenticator authenticator = new TestAuthenticator(users);
		authenticator.logoutWith("guest-shared-token");
		assertEquals(List.of(), users.invalidated);
		authenticator.logoutWith("alice-token");
		assertEquals(List.of("alice-token"), users.invalidated, "a normal user's logout still invalidates their token");
	}
}
