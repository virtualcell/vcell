package org.vcell.restq.v0;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonSerializer;

import java.text.DateFormat;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Date;

/**
 * JSON as vcell-api wrote it (#2658). vcell-api answered {@code json} through Restlet's Gson converter
 * ({@code org.restlet.ext.gson.GsonRepresentation}, Restlet 2.4.3). That converter builds
 * {@code new GsonBuilder().setDateFormat(DateFormat.FULL)} with a {@link Date} adapter that writes Joda's
 * {@code new DateTime(date).toString()}: ISO 8601 with milliseconds and the offset, in the server's time zone (both
 * pods run with {@code -Duser.timezone=America/New_York}), for example {@code 2026-08-08T00:00:00.000-04:00}. Gson's
 * default HTML-safe escaping is kept ({@code &} is written {@code &}), as vcell-api sent it.
 */
public final class V0Json {

	/**
	 * Joda's {@code DateTime.toString()} ({@code ISODateTimeFormat.dateTime()}): {@code XXX} writes {@code Z} for a zero
	 * offset, as Joda does (seen in CI, which runs in UTC), and {@code -04:00} otherwise.
	 */
	static final DateTimeFormatter ISO = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSXXX");

	private static final Gson GSON = new GsonBuilder()
			.setDateFormat(DateFormat.FULL)
			.registerTypeAdapter(Date.class, (JsonSerializer<Date>) (date, type, context) ->
					new JsonPrimitive(ISO.format(date.toInstant().atZone(ZoneId.systemDefault()))))
			.create();

	private V0Json() {
	}

	public static String toJson(Object value) {
		return GSON.toJson(value);
	}
}
