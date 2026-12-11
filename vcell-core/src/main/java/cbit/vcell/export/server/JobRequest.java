/*
 * Copyright (C) 1999-2011 University of Connecticut Health Center
 *
 * Licensed under the MIT License (the "License").
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at:
 *
 *  http://www.opensource.org/licenses/mit-license.php
 */

package cbit.vcell.export.server;

import java.security.SecureRandom;

import org.vcell.util.document.User;
/**
 * Insert the type's description here.
 * Creation date: (4/3/2001 3:01:34 PM)
 * @author: Ion Moraru
 */
public class JobRequest {
	public static final int EXPORT_JOB = 1000;
	/**
	 * Export job ids are random positive 63-bit values from a {@link SecureRandom}, the same rule as the v2 export
	 * ids (docs/api-v2-exports-postprocessing-design.md, EX-4). The id names the output file in the export directory
	 * ({@code <id>.zip}, {@code <id>.hdf5}, ...), so it must not be predictable from earlier ids, and two jobs must not
	 * share one. It stays a {@code long}: the desktop's {@code ExportEvent.jobID}, the event mapper and the desktop's
	 * de-duplication are unchanged.
	 */
	private static final SecureRandom random = new SecureRandom();
	private User user = null;
	private long jobID;
	private int jobType;
/**
 * Insert the method's description here.
 * Creation date: (4/3/2001 3:09:30 PM)
 * @param user cbit.vcell.server.User
 * @param jobType int
 */
private JobRequest(User user, int jobType) {
	this.user = user;
	this.jobType = jobType;
	this.jobID = newExportJobId();
}

/**
 * A new export job id: uniformly random in {@code [1, Long.MAX_VALUE]}.
 */
public static long newExportJobId() {
	long id;
	do {
		id = random.nextLong() & Long.MAX_VALUE;
	} while (id == 0L);
	return id;
}
private JobRequest(User user, int jobType, long jobID) {
	this.user = user;
	this.jobType = jobType;
	this.jobID = jobID;
}
/**
 * Insert the method's description here.
 * Creation date: (4/3/2001 3:48:06 PM)
 * @return cbit.vcell.export.server.JobRequest
 * @param user cbit.vcell.server.User
 */
public static JobRequest createExportJobRequest(User user) {
	if (user == null) {
		throw new NullPointerException("User cannot be null");
	} else {
		return new JobRequest(user, EXPORT_JOB);
	}
}

public static JobRequest createExportJobRequest(User user, long jobID) {
	if (user == null) {
		throw new NullPointerException("User cannot be null");
	} else {
		return new JobRequest(user, EXPORT_JOB, jobID);
	}
}

/**
 * Insert the method's description here.
 * Creation date: (4/3/2001 4:21:34 PM)
 * @return long
 */
public long getExportJobID() {
	return jobID;
}
/**
 * Insert the method's description here.
 * Creation date: (4/3/2001 4:21:59 PM)
 * @return int
 */
public int getJobType() {
	return jobType;
}
/**
 * Insert the method's description here.
 * Creation date: (4/3/2001 4:22:26 PM)
 * @return cbit.vcell.server.User
 */
public User getUser() {
	return user;
}
}
