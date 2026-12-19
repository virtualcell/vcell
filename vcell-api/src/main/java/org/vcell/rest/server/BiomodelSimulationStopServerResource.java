package org.vcell.rest.server;

import java.util.ArrayList;
import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.restlet.data.MediaType;
import org.restlet.data.Status;
import org.restlet.ext.wadl.MethodInfo;
import org.restlet.ext.wadl.ParameterInfo;
import org.restlet.ext.wadl.ParameterStyle;
import org.restlet.ext.wadl.RepresentationInfo;
import org.restlet.ext.wadl.RequestInfo;
import org.restlet.representation.Representation;
import org.restlet.representation.StringRepresentation;
import org.restlet.representation.Variant;
import org.restlet.resource.ResourceException;
import org.vcell.rest.VCellApiApplication;
import org.vcell.rest.common.BiomodelSimulationStopResource;

public class BiomodelSimulationStopServerResource extends AbstractServerResource implements BiomodelSimulationStopResource {
	private final static Logger lg = LogManager.getLogger(BiomodelSimulationStopServerResource.class);

	private String biomodelid;
	
	
    @Override
    protected RepresentationInfo describe(MethodInfo methodInfo,
            Class<?> representationClass, Variant variant) {
        RepresentationInfo result = new RepresentationInfo(variant);
        result.setReference("biomodel");
        return result;
    }

    /**
     * Retrieve the account identifier based on the URI path variable
     * "accountId" declared in the URI template attached to the application
     * router.
     */
    @Override
    protected void doInit() throws ResourceException {
        String simTaskIdAttribute = getAttribute(VCellApiApplication.BIOMODELID);

        if (simTaskIdAttribute != null) {
            this.biomodelid = simTaskIdAttribute;
            setName("Resource for biomodel \"" + this.biomodelid + "\"");
            setDescription("The resource describing the simulation task id \"" + this.biomodelid + "\"");
        } else {
            setName("simulation task resource");
            setDescription("The resource describing a simulation task");
        }
    }
	

	@Override
	protected void describePost(MethodInfo info) {
		super.describePost(info);
		RequestInfo requestInfo = new RequestInfo();
        List<ParameterInfo> parameterInfos = new ArrayList<ParameterInfo>();
        parameterInfos.add(new ParameterInfo(VCellApiApplication.BIOMODELID,false,"string",ParameterStyle.TEMPLATE,"VCell biomodel id"));
        parameterInfos.add(new ParameterInfo(VCellApiApplication.SIMULATIONID,false,"string",ParameterStyle.TEMPLATE,"VCell simulation id"));
 		requestInfo.setParameters(parameterInfos);
		info.setRequest(requestInfo);
	}

	/**
	 * Gone (410): v0 no longer stops simulations (plan §5.1.2 item 2, D-26). It sent the stop to sched over RPC
	 * ({@code simReq}), which is being removed; stop a simulation with {@code /api/v2} run control, which records a
	 * run request in the database for sched. The guest is still refused first (401, {@code GuestReadOnlyFilter}).
	 */
	static final String GONE_MESSAGE = "v0 stopSimulation has been removed; stop simulations with /api/v2 run control: POST /api/v2/simulations/{simulationId}/runs/{runId}/stop";

	@Override
	public Representation stop() {
		setStatus(Status.CLIENT_ERROR_GONE, GONE_MESSAGE);
		return new StringRepresentation(GONE_MESSAGE, MediaType.TEXT_PLAIN);
	}


}
