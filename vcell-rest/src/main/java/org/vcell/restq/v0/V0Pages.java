package org.vcell.restq.v0;

import com.google.gson.Gson;
import freemarker.template.Configuration;
import freemarker.template.DefaultObjectWrapper;
import freemarker.template.Template;
import freemarker.template.TemplateException;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.vcell.util.document.User;

import java.io.IOException;
import java.io.StringWriter;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * The HTML pages of the ported {@code /api/v0} routes (#2658 step 2): vcell-api's FreeMarker templates, copied unchanged
 * to {@code v0-templates/}, rendered from the data model each of vcell-api's {@code get_html} methods built.
 *
 * <p>FreeMarker is configured as vcell-api's {@code VCellApiMain} configured it: a {@code new Configuration()} (so the
 * 2.3.0 language rules, no auto-escaping) with a {@link DefaultObjectWrapper}. Pages are {@code text/html;
 * charset=UTF-8}, as Restlet answered on dev.
 *
 * <p>The pages' login and logout links point at vcell-api's {@code /api/v0/loginform} and {@code /api/v0/logout}, which
 * are not ported (step 4 answers them {@code 410}). The data model keeps them as vcell-api built them; nothing here
 * signs anyone in. The pages' scripts ({@code /scripts/...}) are at the site root, outside {@code /api/v0}, and were not
 * reachable through the ingress before either.
 */
@ApplicationScoped
public class V0Pages {

	static final String HTML = "text/html; charset=UTF-8";

	/** vcell-api's {@code VCellApiApplication} names of the sign-in routes the pages link to. */
	static final String LOGINFORM = "loginform";
	static final String LOGOUT = "logout";
	static final String REDIRECTURL_FORMNAME = "redirecturl";

	private final Configuration configuration;

	/** {@code vcell.serverPrefix.v0} ({@code VCELL_SERVERPREFIX_V0}): {@code /api/v0} at every site. */
	@ConfigProperty(name = "vcell.serverPrefix.v0", defaultValue = "/api/v0")
	String pathPrefix;

	@SuppressWarnings("deprecation")
	public V0Pages() {
		configuration = new Configuration(Configuration.VERSION_2_3_0);
		configuration.setObjectWrapper(new DefaultObjectWrapper(Configuration.VERSION_2_3_0));
		configuration.setClassForTemplateLoading(V0Pages.class, "/v0-templates");
		configuration.setDefaultEncoding("UTF-8");
		configuration.setLocale(Locale.US);
	}

	String pathPrefix() {
		return pathPrefix;
	}

	/**
	 * What every page's data model starts with: the sign-in links, the caller's name (signed in only) and the path
	 * prefix. {@code loginPrefixed} is false only for the job-values page, whose links vcell-api left unprefixed.
	 */
	Map<String, Object> baseModel(User vcellUser, UriInfo uriInfo, boolean loginPrefixed) {
		Map<String, Object> dataModel = new HashMap<>();
		String linkPrefix = loginPrefixed ? pathPrefix : "";
		dataModel.put("loginurl", linkPrefix + "/" + LOGINFORM);
		dataModel.put("logouturl", linkPrefix + "/" + LOGOUT + "?" + REDIRECTURL_FORMNAME + "="
				+ URLEncoder.encode(uriInfo.getRequestUri().toString(), StandardCharsets.UTF_8));
		if (vcellUser != null) {
			dataModel.put("userid", vcellUser.getName());
		}
		dataModel.put("pathPrefix", pathPrefix);
		return dataModel;
	}

	/** vcell-api's {@code jsonResponse}: a plain {@code new Gson()}, not the converter's (no ISO dates). */
	static String jsonResponse(Object value) {
		return new Gson().toJson(value);
	}

	/** {@code startRow} and {@code maxRows}, with vcell-api's page defaults of 1 and 10. */
	static void putRows(Map<String, Object> dataModel, V0Query query) {
		Long startRow = query.longValue(V0DatabaseService.PARAM_START_ROW);
		dataModel.put("startRow", startRow != null ? (Object) startRow : (Object) 1);
		Long maxRows = query.longValue(V0DatabaseService.PARAM_MAX_ROWS);
		dataModel.put("maxRows", maxRows != null ? (Object) maxRows : (Object) 10);
	}

	String render(String templateName, Map<String, Object> dataModel) {
		try {
			Template template = configuration.getTemplate(templateName);
			StringWriter html = new StringWriter();
			template.process(dataModel, html);
			return html.toString();
		} catch (IOException | TemplateException e) {
			throw V0Error.internal("failed to render " + templateName + ": " + e.getMessage(), e);
		}
	}

	Response page(int status, String templateName, Map<String, Object> dataModel) {
		return Response.status(status).type(HTML).entity(render(templateName, dataModel)).build();
	}

	Response page(String templateName, Map<String, Object> dataModel) {
		return page(200, templateName, dataModel);
	}
}
