package org.vcell.restq.v0;

import jakarta.ws.rs.core.MultivaluedMap;

import java.util.Map;

/**
 * A request's query parameters, read as vcell-api's {@code AbstractServerResource} read them (#2658): the first value of
 * a name; a number that does not parse, or an empty value, counts as absent; a boolean is {@code true}, {@code on} or
 * {@code yes} (any case), and absent or empty takes the default. This replaces the Restlet resource that vcell-api's
 * {@code RestDatabaseService} took only to read these.
 */
public final class V0Query {

	private final MultivaluedMap<String, String> parameters;

	public V0Query(MultivaluedMap<String, String> parameters) {
		this.parameters = parameters;
	}

	/** For tests: one value per name. */
	public static V0Query of(Map<String, String> values) {
		jakarta.ws.rs.core.MultivaluedHashMap<String, String> map = new jakarta.ws.rs.core.MultivaluedHashMap<>();
		values.forEach(map::add);
		return new V0Query(map);
	}

	public String value(String name) {
		return parameters == null ? null : parameters.getFirst(name);
	}

	public Long longValue(String name) {
		String text = value(name);
		if (text != null && text.length() > 0) {
			try {
				return Long.parseLong(text);
			} catch (NumberFormatException e) {
				// as vcell-api: a malformed number is no number
			}
		}
		return null;
	}

	public boolean booleanValue(String name, boolean defaultValue) {
		String text = value(name);
		if (text != null && text.length() > 0) {
			return text.equalsIgnoreCase("true") || text.equalsIgnoreCase("on") || text.equalsIgnoreCase("yes");
		}
		return defaultValue;
	}
}
