/*
 * Copyright (C) 1999-2011 University of Connecticut Health Center
 *
 * Licensed under the MIT License (the "License").
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at:
 *
 *  http://www.opensource.org/licenses/mit-license.php
 */

package org.vcell.api.messaging;

import cbit.rmi.event.MessageEvent;
import cbit.vcell.message.server.bootstrap.client.LocalSimulationControllerMessaging;
import cbit.vcell.message.server.bootstrap.client.RemoteProxyException;
import cbit.vcell.message.server.bootstrap.client.RpcSender;
import cbit.vcell.mongodb.VCMongoMessage;
import cbit.vcell.resource.ErrorUtils;
import cbit.vcell.server.DataSetController;
import cbit.vcell.server.SimulationController;
import cbit.vcell.server.UserMetaDbServer;
import cbit.vcell.server.VCellConnection;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.api.client.VCellApiClient;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.UserLoginInfo;

import java.io.IOException;

/**
 * The user's connection to the Virtual Cell.  It is obtained from the VCellServer
 * after the user has been authenticated.
 * Creation date: (Unknown)
 * @author: Jim Schaff.
 */
public class LocalVCellConnectionMessaging implements VCellConnection {
	private LocalDataSetControllerMessaging dataSetControllerMessaging = null;
	private SimulationControllerV2Facade simulationControllerMessaging = null;
	private LocalUserMetaDbServerMessaging userMetaDbServerMessaging = null;
	private static Logger lg = LogManager.getLogger(LocalVCellConnectionMessaging.class);
	
	private UserLoginInfo userLoginInfo;
	
	private RpcSender rpcSender;
	private final VCellApiClient vCellApiClient;
	
	public LocalVCellConnectionMessaging(UserLoginInfo userLoginInfo, RpcSender rpcSender, VCellApiClient vCellApiClient) {
		this.userLoginInfo = userLoginInfo;
		this.rpcSender = rpcSender;
		this.vCellApiClient = vCellApiClient;
	}	

	
@Override
public DataSetController getDataSetController() throws DataAccessException {
	if (lg.isTraceEnabled()) lg.trace("LocalVCellConnectionMessaging.getDataSetController()");
	if (dataSetControllerMessaging == null) {
		dataSetControllerMessaging = new LocalDataSetControllerMessaging(getUserLoginInfo(), rpcSender, vCellApiClient);
	}
	return dataSetControllerMessaging;
}

@Override
public SimulationController getSimulationController() {
	if (simulationControllerMessaging == null){
		// /api/v2 run control, status and job queries, with no capability check and no RPC fallback (run-control
		// design §4.1, steps 8a and 8b; decision of 2026-12-02); the caller owns the jobs a v2 job query answers
		simulationControllerMessaging = new SimulationControllerV2Facade(
				new LocalSimulationControllerMessaging(getUserLoginInfo(), rpcSender),
				SimulationRunsClient.of(vCellApiClient), () -> getUserLoginInfo().getUser());
	}
	return simulationControllerMessaging;
}

@Override
public UserLoginInfo getUserLoginInfo() {
	return userLoginInfo;
}

@Override
public UserMetaDbServer getUserMetaDbServer() throws DataAccessException {
	if (lg.isTraceEnabled()) lg.trace("LocalVCellConnectionMessaging.getUserMetaDbServer(" + getUserLoginInfo().getUser() + ")");
	if (userMetaDbServerMessaging == null) {
		userMetaDbServerMessaging = new LocalUserMetaDbServerMessaging(getUserLoginInfo(), rpcSender, vCellApiClient);
	}
	return userMetaDbServerMessaging;
}

@Override
public void sendErrorReport(Throwable exception) {
	VCMongoMessage.sendClientException(exception, getUserLoginInfo());
	ErrorUtils.sendErrorReport(exception, null);
}

@Override
public void sendErrorReport(Throwable exception, ExtraContext extra) {
	VCMongoMessage.sendClientException(exception, getUserLoginInfo());
	ErrorUtils.sendErrorReport(exception,(extra == null?null:extra.toString()));
	
}

@Override
public MessageEvent[] getMessageEvents() throws RemoteProxyException, IOException {
	return rpcSender.getMessageEvents();
}

}
