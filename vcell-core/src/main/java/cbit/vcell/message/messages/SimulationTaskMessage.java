/*
 * Copyright (C) 1999-2011 University of Connecticut Health Center
 *
 * Licensed under the MIT License (the "License").
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at:
 *
 *  http://www.opensource.org/licenses/mit-license.php
 */

package cbit.vcell.message.messages;


import cbit.vcell.field.FieldDataIdentifierSpec;
import cbit.vcell.message.VCMessage;
import cbit.vcell.message.VCMessageSession;
import cbit.vcell.message.VCMessagingConstants;
import cbit.vcell.message.VCMessagingException;
import cbit.vcell.message.VCellQueue;
import cbit.vcell.messaging.server.SimulationTask;
import cbit.vcell.parser.ExpressionException;
import cbit.vcell.xml.XmlHelper;
import cbit.vcell.xml.XmlParseException;

public class SimulationTaskMessage {
	private SimulationTask simTask = null;

public SimulationTaskMessage(SimulationTask simTask0) {
	super();
	simTask = simTask0;
}

public SimulationTaskMessage(VCMessage message) throws XmlParseException {
	parse(message);
}

public SimulationTask getSimulationTask() {
	return simTask;
}


private void parse(VCMessage message) throws XmlParseException {
	if (message == null || message.getTextContent()==null){
		return;
	}		
		
	String xmlString = message.getTextContent();
	try {
		simTask = XmlHelper.XMLToSimTask(xmlString);
	} catch (ExpressionException e) {
		throw new RuntimeException(e.getMessage(),e);
	}
}

/**
 * How long a dispatch message may wait on simJob for submit: 10 minutes less than the time after which sched fails a
 * dispatched job that never reached the cluster
 * ({@link MessageConstants#INTERVAL_SIMULATIONJOBSTATUS_DISPATCHED_NOT_SUBMITTED_TIMEOUT_MS}). The broker drops it
 * after that, so submit can never sbatch a job sched has already failed; the 10 minutes cover an sbatch begun just
 * before expiry (seconds, or the 2-minute ssh timeout) reporting its batch job id.
 */
public static final long TIME_TO_LIVE_MS =
		MessageConstants.INTERVAL_SIMULATIONJOBSTATUS_DISPATCHED_NOT_SUBMITTED_TIMEOUT_MS - 10L * MessageConstants.MINUTE_IN_MS;

public void sendSimulationTask(VCMessageSession session) throws VCMessagingException {
	sendSimulationTask(session, TIME_TO_LIVE_MS);
}

/** As {@link #sendSimulationTask(VCMessageSession)} with another time to live (tests). */
public void sendSimulationTask(VCMessageSession session, long timeToLiveMS) throws VCMessagingException {
	session.sendQueueMessage(VCellQueue.SimJobQueue, toMessage(session),true,timeToLiveMS);
}

private VCMessage toMessage(VCMessageSession session) throws VCMessagingException {
	VCMessage message;
	try {
		message = session.createTextMessage(XmlHelper.simTaskToXML(simTask));
	} catch (XmlParseException e) {
		throw new VCMessagingException("failed to restore Simulation Task from XML",e);
	}		

	message.setStringProperty(VCMessagingConstants.MESSAGE_TYPE_PROPERTY, MessageConstants.MESSAGE_TYPE_SIMULATION_JOB_VALUE); // must have
	message.setIntProperty(MessageConstants.JOBINDEX_PROPERTY, simTask.getSimulationJob().getJobIndex()); // must have
	message.setIntProperty(MessageConstants.TASKID_PROPERTY, simTask.getTaskID()); // must have
	
	message.setStringProperty(VCMessagingConstants.USERNAME_PROPERTY, simTask.getUserName()); // might be used to remove from the job queue when do stopSimulation
	message.setLongProperty(MessageConstants.SIMKEY_PROPERTY, Long.parseLong(simTask.getSimKey() + "")); // might be used to remove from the job queue when do stopSimulation

	message.setDoubleProperty(MessageConstants.SIZE_MB_PROPERTY, simTask.getEstimatedMemorySizeMB()); // for worker message filter
	
	if (simTask.getComputeResource() != null) {
		message.setStringProperty(MessageConstants.COMPUTE_RESOURCE_PROPERTY, simTask.getComputeResource()); // for worker message filter
	}

	FieldDataIdentifierSpec[] fieldDataIDs = simTask.getSimulationJob().getFieldDataIdentifierSpecs();
	if (fieldDataIDs != null && fieldDataIDs.length > 0) {
		StringBuffer sb = new StringBuffer();
		for (int i = 0; i < fieldDataIDs.length; i ++) {
			sb.append(fieldDataIDs[i].toCSVString() + "\n");
		}
		message.setStringProperty(MessageConstants.FIELDDATAID_PROPERTY, sb.toString());
	}
	return message;
}
}
