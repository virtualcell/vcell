/*
 * Copyright (C) 1999-2011 University of Connecticut Health Center
 *
 * Licensed under the MIT License (the "License").
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at:
 *
 *  http://www.opensource.org/licenses/mit-license.php
 */

package cbit.vcell.solver;

import cbit.vcell.export.server.FormatSpecificSpecs;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.eclipse.microprofile.openapi.annotations.enums.SchemaType;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.media.SchemaProperty;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.SimResampleInfoProvider;
import org.vcell.util.document.VCDataIdentifier;

/**
 * Insert the type's description here.
 * Creation date: (8/24/2004 10:55:36 AM)
 * @author: Jim Schaff
 */
@Schema(allOf = VCDataIdentifier.class, requiredProperties = {"type"}, properties = {@SchemaProperty(name = "type", defaultValue = "VCSimulationDataIdentifier", type = SchemaType.STRING)})
public class VCSimulationDataIdentifier
	implements
		java.io.Serializable,
		SimResampleInfoProvider{
	private static final long serialVersionUID = 6194572172060041992L;


	private VCSimulationIdentifier vcSimID = null;
	private int jobIndex = -1;
	private final String type = "VCSimulationDataIdentifier";

/**
 * VCSimulationIdentifier constructor comment.
 */
@JsonCreator
public VCSimulationDataIdentifier(@JsonProperty("vcSimID") VCSimulationIdentifier vcSimID, @JsonProperty("jobIndex") int jobIndex) {
	this.vcSimID = vcSimID;
	this.jobIndex = jobIndex;
}


/**
 * Insert the method's description here.
 * Creation date: (8/24/2004 10:56:16 AM)
 * @return boolean
 * @param object java.lang.Object
 */
public boolean equals(Object object) {
	if (object instanceof VCSimulationDataIdentifier){
		VCSimulationDataIdentifier other = (VCSimulationDataIdentifier)object;
		if (other.getID().equals(getID()) && other.getJobIndex() == getJobIndex()){
			return true;
		}
	}
	return false;
}


/**
 * Insert the method's description here.
 * Creation date: (8/24/2004 2:07:52 PM)
 * @return java.lang.String
 */
public java.lang.String getID() {
	return SimulationJob.createSimulationJobID(Simulation.createSimulationID(getSimulationKey()), jobIndex);
}


/**
 * Insert the method's description here.
 * Creation date: (10/14/2005 1:09:00 PM)
 * @return int
 */
public int getJobIndex() {
	return jobIndex;
}


/**
 * Insert the method's description here.
 * Creation date: (8/24/2004 11:12:39 AM)
 * @return cbit.vcell.server.User
 */
public org.vcell.util.document.User getOwner() {
	return vcSimID.getOwner();
}


/**
 * Insert the method's description here.
 * Creation date: (8/24/2004 10:59:23 AM)
 * @return cbit.sql.KeyValue
 */
@Override
public org.vcell.util.document.KeyValue getSimulationKey() {
	return vcSimID.getSimulationKey();
}


/**
 * Insert the method's description here.
 * Creation date: (10/14/2005 12:02:27 PM)
 * @return cbit.vcell.solver.VCSimulationIdentifier
 */
public VCSimulationIdentifier getVcSimID() {
	return vcSimID;
}


/**
 * Insert the method's description here.
 * Creation date: (1/25/01 12:28:06 PM)
 * @return int
 */
public int hashCode() {
	return getID().toString().hashCode() + getJobIndex();
}

public boolean isParameterScanType() {
	return true;
}

/**
 * Insert the method's description here.
 * Creation date: (8/24/2004 1:12:48 PM)
 * @return java.lang.String
 */
public String toString() {
	return "VCSimulationIdentifier["+getSimulationKey()+","+jobIndex+","+getOwner()+"]";
}


@Override
public KeyValue getDataKey() {
	return getSimulationKey();
}
}
