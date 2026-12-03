package org.vcell.rest.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Date;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.restlet.Request;
import org.restlet.Response;
import org.restlet.data.ChallengeResponse;
import org.restlet.data.ChallengeScheme;
import org.restlet.data.Method;
import org.restlet.security.Verifier;
import org.vcell.rest.UserService;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import cbit.vcell.modeldb.ApiAccessToken;

/** The token verifiers hand the verified user to the v0 request log line, at no extra database cost. */
@Tag("Fast")
public class VerifierRecordsUserTest {

	private static final String USER_ATTRIBUTE = "org.vcell.rest.telemetry.user";
	private static final String GOOD = "good-token";

	private static final class FakeUserService extends UserService {
		FakeUserService() { super(null); }

		@Override
		public ApiAccessToken getApiAccessToken(String token, boolean validateJwt) {
			if (!GOOD.equals(token)) {
				return null;
			}
			return new ApiAccessToken(new KeyValue("1"), token, new KeyValue("2"), new User("alice", new KeyValue("17")),
					new Date(), new Date(System.currentTimeMillis() + 60_000), ApiAccessToken.AccessTokenStatus.created);
		}
	}

	private static Request request(ChallengeScheme scheme, String token) {
		Request request = new Request(Method.GET, "http://localhost/api/v0/biomodel");
		ChallengeResponse cr = new ChallengeResponse(scheme);
		if (scheme.equals(ChallengeScheme.HTTP_COOKIE)) {
			cr.setSecret(token);
		} else {
			cr.setRawValue(token);
		}
		request.setChallengeResponse(cr);
		return request;
	}

	@Test
	public void aValidBearerTokenRecordsItsUser() {
		Request request = request(ChallengeScheme.HTTP_OAUTH_BEARER, GOOD);
		assertEquals(Verifier.RESULT_VALID, new BearerTokenVerifier(new FakeUserService()).verify(request, new Response(request)));
		assertEquals("alice", request.getAttributes().get(USER_ATTRIBUTE));
	}

	@Test
	public void aValidCookieRecordsItsUser() {
		Request request = request(ChallengeScheme.HTTP_COOKIE, GOOD);
		assertEquals(Verifier.RESULT_VALID, new CookieVerifier(new FakeUserService()).verify(request, new Response(request)));
		assertEquals("alice", request.getAttributes().get(USER_ATTRIBUTE));
	}

	@Test
	public void anUnknownTokenRecordsNoUser() {
		Request request = request(ChallengeScheme.HTTP_OAUTH_BEARER, "other");
		assertEquals(Verifier.RESULT_INVALID, new BearerTokenVerifier(new FakeUserService()).verify(request, new Response(request)));
		assertNull(request.getAttributes().get(USER_ATTRIBUTE));
	}
}
