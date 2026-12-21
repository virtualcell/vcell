package org.vcell.restq.v0;

/**
 * vcell-api's choice between its {@code json} and {@code html} variants (#2658). Measured on dev: no {@code Accept}, a
 * bare wildcard and {@code application/json} get JSON; {@code text/html} and a browser's
 * {@code text/html,...,*}{@code /*;q=0.8} get HTML. Restlet ranks a variant by the quality of the {@code Accept} range
 * that matches it, a more specific range first, and takes JSON (declared first) on a tie. This does the same.
 */
public final class V0Negotiation {

	private V0Negotiation() {
	}

	/** Does {@code accept} prefer {@code text/html} to {@code application/json}? */
	public static boolean prefersHtml(String accept) {
		if (accept == null || accept.isBlank()) {
			return false;
		}
		Match html = best(accept, "text", "html");
		Match json = best(accept, "application", "json");
		if (html.quality != json.quality) {
			return html.quality > json.quality;
		}
		return html.quality > 0 && html.specificity > json.specificity;
	}

	/** The quality and specificity of the most specific range of {@code accept} that matches {@code type/subtype}. */
	static Match best(String accept, String type, String subtype) {
		Match best = new Match(0, -1);
		for (String part : accept.split(",")) {
			String[] fields = part.trim().split(";");
			String range = fields[0].trim().toLowerCase();
			int slash = range.indexOf('/');
			if (slash < 0) {
				continue;
			}
			String rangeType = range.substring(0, slash);
			String rangeSubtype = range.substring(slash + 1);
			int specificity;
			if (rangeType.equals(type) && rangeSubtype.equals(subtype)) {
				specificity = 2;
			} else if (rangeType.equals(type) && rangeSubtype.equals("*")) {
				specificity = 1;
			} else if (rangeType.equals("*") && rangeSubtype.equals("*")) {
				specificity = 0;
			} else {
				continue;
			}
			double quality = 1.0;
			for (int i = 1; i < fields.length; i++) {
				String parameter = fields[i].trim();
				if (parameter.length() > 1 && Character.toLowerCase(parameter.charAt(0)) == 'q' && parameter.charAt(1) == '=') {   // q or Q
					try {
						quality = Double.parseDouble(parameter.substring(2).trim());
					} catch (NumberFormatException e) {
						quality = 0;
					}
				}
			}
			if (specificity > best.specificity) {
				best = new Match(quality, specificity);
			}
		}
		return best;
	}

	record Match(double quality, int specificity) {
	}
}
