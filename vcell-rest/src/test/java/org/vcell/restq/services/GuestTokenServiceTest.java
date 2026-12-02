package org.vcell.restq.services;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import cbit.vcell.modeldb.ApiAccessToken;

/** The guest token is shared and reused; a new one is written only when the current one is near its end. */
@Tag("Fast")
public class GuestTokenServiceTest {

	private static final long DAY = Duration.ofDays(1).toMillis();
	private static final long MINUTE = Duration.ofMinutes(1).toMillis();

	/** Tokens kept in memory, like the table: insert adds a row, the finder applies the same rule as the SQL. */
	private static final class MemoryStore implements GuestTokenService.Store {
		final List<ApiAccessToken> rows = new ArrayList<>();
		final Set<String> unsigned = new HashSet<>();
		int inserts;
		int finds;

		@Override
		public ApiAccessToken findReusable(Date expiresAfter, Date expiresNoLaterThan) {
			finds++;
			return rows.stream()
					.filter(t -> t.getStatus() == ApiAccessToken.AccessTokenStatus.created)
					.filter(t -> t.getExpiration().after(expiresAfter) && !t.getExpiration().after(expiresNoLaterThan))
					.max((a, b) -> a.getExpiration().compareTo(b.getExpiration()))
					.orElse(null);
		}

		@Override
		public ApiAccessToken insert(Date expires) {
			inserts++;
			return add("guest-" + inserts, expires, ApiAccessToken.AccessTokenStatus.created);
		}

		ApiAccessToken add(String value, Date expires, ApiAccessToken.AccessTokenStatus status) {
			ApiAccessToken token = new ApiAccessToken(new KeyValue(Integer.toString(rows.size() + 1)), value, new KeyValue("2"),
					User.VCELL_GUEST, new Date(), expires, status);
			rows.add(token);
			return token;
		}

		@Override
		public ApiAccessToken reread(String token) {
			return rows.stream().filter(t -> t.getToken().equals(token)).findFirst().orElse(null);
		}

		@Override
		public boolean isSigned(ApiAccessToken token) {
			return !unsigned.contains(token.getToken());
		}

		void invalidate(String token) {
			ApiAccessToken old = reread(token);
			rows.set(rows.indexOf(old), new ApiAccessToken(old.getKey(), old.getToken(), old.getApiClientKey(), old.getUser(),
					old.getCreationDate(), old.getExpiration(), ApiAccessToken.AccessTokenStatus.invalidated));
		}
	}

	private final AtomicLong now = new AtomicLong(1_800_000_000_000L);
	private final MemoryStore store = new MemoryStore();

	private GuestTokenService service(int maxRequestsPerMinute) {
		return new GuestTokenService(store, now::get, maxRequestsPerMinute, Duration.ofMinutes(1));
	}

	@Test
	public void manyCallsShareOneTokenAndWriteOneRow() throws Exception {
		GuestTokenService service = service(10_000);
		ApiAccessToken first = service.guestToken();
		for (int i = 0; i < 1000; i++) {
			now.addAndGet(500);
			assertSame(first, service.guestToken());
		}
		assertEquals(1, store.inserts);
		assertEquals(now.get() - 1000 * 500 + GuestTokenService.LIFETIME.toMillis(), first.getExpiration().getTime(), "a 7-day token");
	}

	@Test
	public void aNewTokenOnlyWithinADayOfExpiry() throws Exception {
		GuestTokenService service = service(10_000);
		ApiAccessToken first = service.guestToken();
		now.addAndGet(6 * DAY - MINUTE); // more than a day left
		assertEquals(first.getToken(), service.guestToken().getToken());
		now.addAndGet(2 * MINUTE); // under a day left
		ApiAccessToken second = service.guestToken();
		assertTrue(!second.getToken().equals(first.getToken()));
		assertEquals(2, store.inserts);
		assertTrue(second.getExpiration().getTime() - now.get() > GuestTokenService.LIFETIME.toMillis() - MINUTE);
	}

	@Test
	public void aStoredTokenIsReusedAfterARestart() throws Exception {
		ApiAccessToken stored = store.add("from-another-pod", new Date(now.get() + 3 * DAY), ApiAccessToken.AccessTokenStatus.created);
		assertEquals(stored.getToken(), service(10_000).guestToken().getToken());
		assertEquals(0, store.inserts);
	}

	@Test
	public void aStoredTokenIsNotReusedPastTheLifetimeCapOrNearItsEnd() throws Exception {
		store.add("thirty-day", new Date(now.get() + 30 * DAY), ApiAccessToken.AccessTokenStatus.created);
		store.add("near-end", new Date(now.get() + DAY - MINUTE), ApiAccessToken.AccessTokenStatus.created);
		store.add("invalidated", new Date(now.get() + 3 * DAY), ApiAccessToken.AccessTokenStatus.invalidated);
		assertEquals("guest-1", service(10_000).guestToken().getToken());
	}

	@Test
	public void aTokenTheLegacyApiWouldRefuseIsNotHandedOut() throws Exception {
		store.add("other-key", new Date(now.get() + 3 * DAY), ApiAccessToken.AccessTokenStatus.created);
		store.unsigned.add("other-key");
		GuestTokenService service = service(10_000);
		assertEquals("guest-1", service.guestToken().getToken());
		store.unsigned.add("guest-1"); // the signing key changed
		now.addAndGet(2 * MINUTE);
		assertEquals("guest-2", service.guestToken().getToken());
	}

	@Test
	public void anInvalidatedTokenIsReplacedAtTheNextRecheck() throws Exception {
		GuestTokenService service = service(10_000);
		String first = service.guestToken().getToken();
		store.invalidate(first);
		now.addAndGet(GuestTokenService.RECHECK_EVERY.toMillis() / 2);
		assertEquals(first, service.guestToken().getToken(), "not read back before the recheck interval");
		now.addAndGet(GuestTokenService.RECHECK_EVERY.toMillis());
		assertTrue(!first.equals(service.guestToken().getToken()));
	}

	@Test
	public void callsOverThePerProcessLimitAreRefused() throws Exception {
		GuestTokenService service = service(5);
		for (int i = 0; i < 5; i++) {
			service.guestToken();
		}
		GuestTokenService.TooManyGuestTokenRequestsException refused =
				assertThrows(GuestTokenService.TooManyGuestTokenRequestsException.class, service::guestToken);
		assertEquals(429, refused.getResponse().getStatus());
		now.addAndGet(MINUTE);
		service.guestToken(); // the next minute
		assertEquals(1, store.inserts);
	}

	@Test
	public void atMostOneNewRowAMinute() throws Exception {
		GuestTokenService service = service(10_000);
		store.unsigned.add("guest-1"); // every new token unusable at once: a fault, not a flood of rows
		store.unsigned.add("guest-2");
		service.guestToken();
		assertThrows(GuestTokenService.TooManyGuestTokenRequestsException.class, service::guestToken);
		assertEquals(1, store.inserts);
		now.addAndGet(MINUTE);
		service.guestToken();
		assertEquals(2, store.inserts);
	}
}
