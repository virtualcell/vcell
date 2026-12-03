package cbit.vcell.client.server;

/**
 * A request that needs a sign-in, refused by the desktop itself before it reaches a server: a session that is not
 * signed in sends no token, so it never makes an RPC call, and an {@code /api/v1} or {@code /api/v2} operation the
 * server answered {@code 401} (or {@code 302} from a site still on {@code hybrid}) is not asked again in the session
 * (docs/api-v2-anonymous-access-design.md §4.2, §4.3). The message says what signing in allows
 * ({@link SignInRequired}).
 */
public class SignInRequiredException extends RuntimeException {

	public SignInRequiredException(String message) {
		super(message);
	}
}
