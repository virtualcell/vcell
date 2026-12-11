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

import cbit.rmi.event.*;
import org.vcell.api.types.events.*;
import org.vcell.api.types.utils.DTOModelTransformerV0;
import cbit.vcell.message.VCRpcRequest;
import cbit.vcell.message.VCellQueue;
import cbit.vcell.message.server.bootstrap.client.RpcSender;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.VCellConnection;
import cbit.vcell.server.VCellConnectionFactory;
import com.google.gson.Gson;
import com.google.inject.Inject;
import com.google.inject.name.Named;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.DependencyConstants;
import org.vcell.api.client.VCellApiClient;
import org.vcell.api.types.rpc.VCellApiRpcBody;
import org.vcell.api.types.rpc.VCellApiRpcRequest;
import org.vcell.api.utils.Auth0ConnectionUtils;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.model.AccesTokenRepresentationRecord;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.UserLoginInfo;
import cbit.vcell.client.server.SignInRequired;
import cbit.vcell.client.server.SignInRequiredException;

import java.io.IOException;
import java.security.KeyManagementException;
import java.security.KeyStoreException;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicLong;

public class RemoteProxyVCellConnectionFactory implements VCellConnectionFactory {

	private final String apihost;
	private final Integer apiport;
	private final String pathPrefix_v0;
	private final VCellApiClient vcellApiClient;
	private final Auth0ConnectionUtils auth0ConnectionUtils;
	private final static AtomicLong lastProcessedEventTimestamp = new AtomicLong(0);
	private final static Logger lg = LogManager.getLogger(RemoteProxyVCellConnectionFactory.class);

	private RpcSender rpcSender = new RemoteProxyRpcSender();
	/** With the events switch on, v0 /events is read only while an RPC waits for its events (EV-1). */
	private V0EventsOnDemand v0Demand = new V0EventsOnDemand();
	/** The user of the last connection made; another user's (or none) forgets the v0 demand. */
	private String lastConnectionUser = null;
	private final Object lastConnectionLock = new Object();

	/**
	 * The RPC sender of a session that is not signed in (docs/api-v2-anonymous-access-design.md §4.2): RPC and v0
	 * {@code /events} need a token, and this session has none, so every call is refused here and nothing is sent. A
	 * feature with no /api/v2 endpoint yet is therefore not offered without sign-in (plan D-25: no RPC fallback).
	 */
	static final class NotSignedInRpcSender implements RpcSender {
		@Override
		public Object sendRpcMessage(VCellQueue queue, VCRpcRequest vcRpcRequest, boolean returnRequired, int timeoutMS,
				String[] specialProperties, Object[] specialValues, UserLoginInfo userLoginInfo) {
			lg.info("not signed in: RPC " + vcRpcRequest.getMethodName() + " refused locally, not sent");
			throw new SignInRequiredException(refusal(queue));
		}

		@Override
		public MessageEvent[] getMessageEvents() {
			throw new SignInRequiredException(SignInRequired.USE_FEATURE);
		}

		/** What the user is told: results for the data queue, running for the simulation queue. */
		static String refusal(VCellQueue queue) {
			if (VCellQueue.DataRequestQueue.equals(queue)) {
				return SignInRequired.VIEW_RESULTS;
			}
			if (VCellQueue.SimReqQueue.equals(queue)) {
				return SignInRequired.RUN_ON_SERVER;
			}
			return SignInRequired.USE_FEATURE;
		}
	}

	public class RemoteProxyRpcSender implements RpcSender {
		@Override
		public Object sendRpcMessage(VCellQueue queue, VCRpcRequest vcRpcRequest, boolean returnRequired, int timeoutMS,
				String[] specialProperties, Object[] specialValues, UserLoginInfo userLoginInfo) throws Exception {
			final VCellApiRpcBody.RpcDestination rpcDestination;
			if (queue.equals(VCellQueue.DataRequestQueue)) {
				rpcDestination = VCellApiRpcBody.RpcDestination.DataRequestQueue;
			}else if (queue.equals(VCellQueue.DbRequestQueue)) {
				rpcDestination = VCellApiRpcBody.RpcDestination.DbRequestQueue;
			}else if (queue.equals(VCellQueue.SimReqQueue)) {
				rpcDestination = VCellApiRpcBody.RpcDestination.SimReqQueue;
			}else {
				throw new RuntimeException("RpcDestination "+queue.getName()+" not implemented for VCellApi RPC");
			}

			VCellApiRpcRequest apiRpcRequest = new VCellApiRpcRequest(
					userLoginInfo.getUserName(), 
					rpcDestination, vcRpcRequest.getMethodName(), vcRpcRequest.getArguments());
			// an RPC whose results arrive as v0 events (switch on): v0 /events is read until they have
			V0EventsOnDemand.Ticket ticket = v0Demand.beforeRpc(vcRpcRequest.getMethodName(), vcRpcRequest.getArguments(), this::readV0Events);
			try {
				return vcellApiClient.sendRpcMessage(rpcDestination,apiRpcRequest,returnRequired,timeoutMS,specialProperties,specialValues);
			} finally {
				if (ticket != null) {
					v0Demand.afterRpc(ticket);
				}
			}
		}



		/**
		 * v0 /events. With the events switch on ({@link V0EventsOnDemand#PROPERTY}), only while an RPC waits for its
		 * events, and then only those events; otherwise no request at all. With it off, every event, as before.
		 */
		@Override
		public MessageEvent[] getMessageEvents() throws IOException {
			if (v0Demand.v2Only()) {
				return v0Demand.poll(this::readV0Events);
			}
			return readV0Events();
		}

		/** One read of v0 /events after the last timestamp read, advancing it. */
		private MessageEvent[] readV0Events() throws IOException {
			long previousTimestamp = lastProcessedEventTimestamp.get();
			long latestTimestapRetrieved = previousTimestamp;
			// on demand (the events switch on): with a timeout, as an RPC may be waiting to register
			EventWrapper[] eventWrappers = vcellApiClient.getEvents(previousTimestamp,
					v0Demand.v2Only() ? V0EventsOnDemand.READ_TIMEOUT : null);
			if (eventWrappers == null || eventWrappers.length==0) {
				return new MessageEvent[0];
			}
			for (EventWrapper eventWrapper : eventWrappers) {
				latestTimestapRetrieved = Math.max(eventWrapper.timestamp, latestTimestapRetrieved);
			}
			if (!lastProcessedEventTimestamp.compareAndSet(previousTimestamp, latestTimestapRetrieved)) {
				throw new RuntimeException("concurrent update failure of event timestamp - aborting processing of retrieved events");
			}

			ArrayList<MessageEvent> messageEvents = new ArrayList<MessageEvent>();
			Gson gson = new Gson();
			for (EventWrapper eventWrapper : eventWrappers) {
				if (lg.isTraceEnabled()) lg.trace("received event: ("+eventWrapper.id+", "+eventWrapper.timestamp+", "+eventWrapper.userid+", "+eventWrapper.eventJSON+")");
				switch (eventWrapper.eventType) {
				case Broadcast:{
					BroadcastEventRepresentation broadcastEventRepresentation = gson.fromJson(eventWrapper.eventJSON, BroadcastEventRepresentation.class);
					VCellMessageEvent vcMessageEvent = new VCellMessageEvent(new Object(), System.currentTimeMillis()+"", new MessageData(broadcastEventRepresentation.message),VCellMessageEvent.VCELL_MESSAGEEVENT_TYPE_BROADCAST , null);
					messageEvents.add(vcMessageEvent);
					break;
				}
				case SimJob:{
					// see example below of EventWrapper with the JSON inside, as string
					SimulationJobStatusEventRepresentation simJobStatusEventRep =
							gson.fromJson(eventWrapper.eventJSON, SimulationJobStatusEventRepresentation.class);
					SimulationJobStatusEvent simJobStatusEvent = DTOModelTransformerV0.simulationJobStatusEventFromJsonRep(this, simJobStatusEventRep);
					messageEvents.add(simJobStatusEvent);
					break;
				}
				case ExportEvent:{
					ExportEventRepresentation exportEventRep = gson.fromJson(eventWrapper.eventJSON, ExportEventRepresentation.class);
					ExportEvent exportEvent = DTOModelTransformerV0.exportEventFromJsonRep(this, exportEventRep);
					messageEvents.add(exportEvent);
					break;
				}
				case DataJob:{
					DataJobEventRepresentation dataJobEventRep = gson.fromJson(eventWrapper.eventJSON, DataJobEventRepresentation.class);
					DataJobEvent dataJobEvent = DTOModelTransformerV0.dataJobEventFromJsonRep(this, dataJobEventRep);
					messageEvents.add(dataJobEvent);
					break;
				}
				default:{
					throw new RuntimeException("unsupported event type: "+eventWrapper.eventType);
				}
				}
			}
			return messageEvents.toArray(new MessageEvent[0]);
		}
	}

	public RemoteProxyVCellConnectionFactory(
			String apihost,
		  	Integer apiport,
			String pathPrefix_v0) {
		this(apihost, apiport, pathPrefix_v0,
				apihost, apiport);
	}

	@Inject
	public RemoteProxyVCellConnectionFactory(
			@Named(DependencyConstants.VCELL_API_HOST) String apihost,
			@Named(DependencyConstants.VCELL_API_PORT) Integer apiport,
			@Named(DependencyConstants.VCELL_API_PATH_PREFIX_V0) String pathPrefix_v0,
			@Named(DependencyConstants.VCELL_QUARKUS_API_HOST) String quarkusApiHost,
			@Named(DependencyConstants.VCELL_QUARKUS_API_PORT) Integer quarkusApiPort) {
		this.apihost = apihost;
		this.apiport = apiport;
		this.pathPrefix_v0 = pathPrefix_v0;
		boolean bIgnoreCertProblems = PropertyLoader.getBooleanProperty(PropertyLoader.sslIgnoreCertProblems,false);
		boolean bIgnoreHostMismatch = PropertyLoader.getBooleanProperty(PropertyLoader.sslIgnoreHostMismatch,false);
		boolean isHTTP = PropertyLoader.getBooleanProperty(PropertyLoader.isHTTP,false);
		try {
			this.vcellApiClient = new VCellApiClient(this.apihost, this.apiport, this.pathPrefix_v0,
					quarkusApiHost, quarkusApiPort,
					isHTTP, bIgnoreCertProblems, bIgnoreHostMismatch);
			this.auth0ConnectionUtils = new Auth0ConnectionUtils(this.vcellApiClient);
			this.myAccountSource = IdentityV2.MyAccountSource.of(this.vcellApiClient);
		} catch (KeyManagementException | NoSuchAlgorithmException | KeyStoreException e) {
			throw new RuntimeException("VCellApiClient configuration exception: "+e.getMessage(),e);
		}
	}

	/**
	 * A connection for {@code userLoginInfo}. With a user name, a signed-in session: its legacy token is requested for
	 * v0 and the user is mapped. With none, a session that is not signed in (docs/api-v2-anonymous-access-design.md
	 * §4.2): no token is requested, the user stays null, and every RPC is refused locally ({@link NotSignedInRpcSender});
	 * its /api/v1 and /api/v2 calls go through the client built without credentials.
	 */
	@Override
	public VCellConnection createVCellConnection(UserLoginInfo userLoginInfo) {
		synchronized (lastConnectionLock) {
			if (!java.util.Objects.equals(lastConnectionUser, userLoginInfo.getUserName())) {
				v0Demand.clear();   // signed out, or another user: the earlier user's RPCs wait for nothing here
			}
			lastConnectionUser = userLoginInfo.getUserName();
		}
		if (userLoginInfo.getUserName() == null) {
			return new LocalVCellConnectionMessaging(userLoginInfo, new NotSignedInRpcSender(), vcellApiClient);
		}
		if (identityV2.getAsBoolean()) {
			// the user (name and key) from /api/v2/users/me (ID-6); the legacy token only when an RPC or v0 read needs it
			try {
				userLoginInfo.setUser(IdentityV2.connectionUser(myAccountSource.read()));
			} catch (ApiException apiException) {
				throw new RuntimeException(apiException);
			}
			this.getVCellApiClient().requestLegacyTokenWhenNeeded();
			if (!v0Demand.v2Only()) {
				// the events switch off: v0 /events is polled at once and needs the token; a failure fails the connect
				// as before, rather than a connected session that disconnects and reconnects every few seconds
				try {
					this.getVCellApiClient().requestLegacyTokenNow();
				} catch (java.io.IOException e) {
					throw new RuntimeException(e.getMessage(), e);
				}
			}
			return new LocalVCellConnectionMessaging(userLoginInfo, rpcSender, vcellApiClient);
		}
		try {
			AccesTokenRepresentationRecord accessTokenRep = this.getVCellApiClient().getLegacyToken();
			userLoginInfo.setUser(new User(accessTokenRep.getUserId(), new KeyValue(accessTokenRep.getUserKey())));
			return new LocalVCellConnectionMessaging(userLoginInfo,rpcSender, vcellApiClient);
		} catch (ApiException apiException){
			throw new RuntimeException(apiException);
		}
//		return null;
	}

	/** The identity switch (IdentityV2.PROPERTY): the connection's user from users/me, the legacy token on demand. */
	private java.util.function.BooleanSupplier identityV2 = IdentityV2::fromProperty;
	private IdentityV2.MyAccountSource myAccountSource = null;

	/** Tests: the identity switch (tests must not set a JVM-wide property). */
	void setIdentityV2ForTests(java.util.function.BooleanSupplier identityV2) {
		this.identityV2 = identityV2;
	}

	/** Tests: the v0 demand with its own switch (tests must not set a JVM-wide property). */
	void setV0DemandForTests(V0EventsOnDemand v0Demand) {
		this.v0Demand = v0Demand;
	}

	public Auth0ConnectionUtils getAuth0ConnectionUtils() {
		return auth0ConnectionUtils;
	}

public VCellApiClient getVCellApiClient() {
	return vcellApiClient;
}
}

/*
					 EventWrapper example with the JSON inside, as string
					 {
					   "id": 4711,
					   "timestamp": 1792610055123,
					   "userid": "danv",
					   "eventType": "SimJob",
					   "eventJSON": "{\"jobStatus\":{...},\"progress\":0.42,\"estimatedTime\":172800,\"timePoint\":0.00168,\"username\":\"danv\"}"
					 }
*/
