/*
 * Copyright (C) 1999-2011 University of Connecticut Health Center
 *
 * Licensed under the MIT License (the "License").
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at:
 *
 *  http://www.opensource.org/licenses/mit-license.php
 */

package cbit.vcell.server;

import cbit.vcell.client.server.AsyncMessageManagerInterface;
import cbit.vcell.simdata.VCDataManager;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.User;

/**
 * Insert the type's description here.
 * Creation date: (5/25/2004 12:50:01 PM)
 * @author: Ion Moraru
 */
public interface SessionManager {

VCDataManager getVCDataManager();
	
/**
 * Insert the method's description here.
 * Creation date: (5/25/2004 12:50:55 PM)
 * @return cbit.vcell.server.User
 */
User getUser();

/**
 * Whether a VCell user is signed in to this session, with its credentials (docs/api-v2-anonymous-access-design.md
 * §4.1). Every feature that needs a login is gated on this, never on a user name. Not signed in: offline, or
 * connected without signing in.
 */
default boolean isSignedIn() {
	return getUser() != null;
}
/**
 * Insert the method's description here.
 * Creation date: (5/25/2004 12:51:14 PM)
 * @return cbit.vcell.server.UserMetaDbServer
 */
UserMetaDbServer getUserMetaDbServer() throws DataAccessException;

SimulationController getSimulationController() throws DataAccessException;


AsyncMessageManagerInterface getAsynchMessageManager();
}
