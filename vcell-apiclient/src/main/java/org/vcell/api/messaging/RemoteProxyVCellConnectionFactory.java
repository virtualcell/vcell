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

import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.server.VCellConnection;
import cbit.vcell.server.VCellConnectionFactory;
import com.google.inject.Inject;
import com.google.inject.name.Named;
import org.vcell.DependencyConstants;
import org.vcell.api.client.VCellApiClient;
import org.vcell.api.utils.Auth0ConnectionUtils;
import org.vcell.restclient.ApiException;
import org.vcell.util.document.UserLoginInfo;

/**
 * The desktop's connections to the VCell server, over {@code /api/v1} and {@code /api/v2} only (D-26): no RPC, no
 * {@code /api/v0}, and no legacy token.
 */
public class RemoteProxyVCellConnectionFactory implements VCellConnectionFactory {

	private final VCellApiClient vcellApiClient;
	private final Auth0ConnectionUtils auth0ConnectionUtils;

	/** {@code GET /api/v2/users/me}: the connection's user (name and key, ID-6). */
	private IdentityV2.MyAccountSource myAccountSource;

	@Inject
	public RemoteProxyVCellConnectionFactory(
			@Named(DependencyConstants.VCELL_QUARKUS_API_HOST) String quarkusApiHost,
			@Named(DependencyConstants.VCELL_QUARKUS_API_PORT) Integer quarkusApiPort) {
		boolean bIgnoreCertProblems = PropertyLoader.getBooleanProperty(PropertyLoader.sslIgnoreCertProblems,false);
		boolean bIgnoreHostMismatch = PropertyLoader.getBooleanProperty(PropertyLoader.sslIgnoreHostMismatch,false);
		boolean isHTTP = PropertyLoader.getBooleanProperty(PropertyLoader.isHTTP,false);
		this.vcellApiClient = new VCellApiClient(quarkusApiHost, quarkusApiPort, isHTTP, bIgnoreCertProblems, bIgnoreHostMismatch);
		this.auth0ConnectionUtils = new Auth0ConnectionUtils(this.vcellApiClient);
		this.myAccountSource = IdentityV2.MyAccountSource.of(this.vcellApiClient);
	}

	/**
	 * A connection for {@code userLoginInfo}. With a user name, a signed-in session: its user (name and key) comes from
	 * {@code GET /api/v2/users/me} (ID-6). With none, a session that is not signed in
	 * (docs/api-v2-anonymous-access-design.md §4.2): the user stays null, and its /api/v1 and /api/v2 calls go through
	 * the client built without credentials, which refuses the sign-in-only ones locally.
	 */
	@Override
	public VCellConnection createVCellConnection(UserLoginInfo userLoginInfo) {
		if (userLoginInfo.getUserName() != null) {
			try {
				userLoginInfo.setUser(IdentityV2.connectionUser(myAccountSource.read()));
			} catch (ApiException apiException) {
				throw new RuntimeException(apiException);
			}
		}
		return new LocalVCellConnectionMessaging(userLoginInfo, vcellApiClient);
	}

	/** Tests: {@code users/me}. */
	void setMyAccountSourceForTests(IdentityV2.MyAccountSource myAccountSource) {
		this.myAccountSource = myAccountSource;
	}

	public Auth0ConnectionUtils getAuth0ConnectionUtils() {
		return auth0ConnectionUtils;
	}

public VCellApiClient getVCellApiClient() {
	return vcellApiClient;
}
}
