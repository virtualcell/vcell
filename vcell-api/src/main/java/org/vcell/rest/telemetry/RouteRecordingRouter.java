package org.vcell.rest.telemetry;

import org.restlet.Context;
import org.restlet.Request;
import org.restlet.Response;
import org.restlet.Restlet;
import org.restlet.routing.Router;
import org.restlet.routing.TemplateRoute;

/**
 * A {@link Router} that records the template of the route it picks (for example
 * {@code /api/v0/biomodel/{biomodelid}}) in the request attribute {@link V0RequestLogFilter#ROUTE_ATTRIBUTE},
 * so the request log line names the route and never the raw path.
 */
public class RouteRecordingRouter extends Router {

	public RouteRecordingRouter(Context context) {
		super(context);
	}

	@Override
	public Restlet getNext(Request request, Response response) {
		Restlet next = super.getNext(request, response);
		if (next instanceof TemplateRoute && ((TemplateRoute) next).getTemplate() != null) {
			request.getAttributes().put(V0RequestLogFilter.ROUTE_ATTRIBUTE, ((TemplateRoute) next).getTemplate().getPattern());
		}
		return next;
	}
}
