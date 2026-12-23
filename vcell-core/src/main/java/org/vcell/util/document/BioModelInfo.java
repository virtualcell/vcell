/*
 * Copyright (C) 1999-2011 University of Connecticut Health Center
 *
 * Licensed under the MIT License (the "License").
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at:
 *
 *  http://www.opensource.org/licenses/mit-license.php
 */

package org.vcell.util.document;

import org.vcell.util.BigString;
import org.vcell.util.document.VCDocument.VCDocumentType;

import java.util.ArrayList;


/**
 * Insert the type's description here.
 * Creation date: (11/13/00 4:54:24 PM)
 * @author: Jim Schaff
 */
@SuppressWarnings("serial")
public class BioModelInfo implements org.vcell.util.document.VCDocumentInfo {
	private static final long serialVersionUID = -3226108980708689771L;
	private Version version = null;
	private BioModelChildSummary bioModelChildSummary = null; // Used for caching on server side
	private BigString bioModelChildSummaryString = null; // String Required
	private String[] simKeys = null; // issue #1746 Phase 2: sim keys joined from vc_biomodelsim, injected into the child summary on parse

	private VCellSoftwareVersion softwareVersion = null;
	private final ArrayList<PublicationInfo> publicationInfos = new ArrayList<>();
	private String givenName = null; // the version's name; null when it has none (docs/api-v2-database-families-design.md §2.10)

public BioModelInfo(Version argVersion, BioModelChildSummary argBioModelChildSummary, VCellSoftwareVersion softwareVersion) {
	this.version = argVersion;
	this.bioModelChildSummary = argBioModelChildSummary;
	this.softwareVersion = softwareVersion;
}
public BioModelInfo(Version argVersion, String argBioModelChildSummaryString, VCellSoftwareVersion softwareVersion) {
	this.version = argVersion;
	if (argBioModelChildSummaryString != null) {
		this.bioModelChildSummaryString = new BigString(argBioModelChildSummaryString);
	}
	this.softwareVersion = softwareVersion;
}
/**
 * Insert the method's description here.
 * Creation date: (1/25/01 12:24:41 PM)
 * @return boolean
 * @param object java.lang.Object
 */
public boolean equals(Object object) {
	if (object instanceof BioModelInfo){
		if (!getVersion().getVersionKey().equals(((BioModelInfo)object).getVersion().getVersionKey())){
			return false;
		}
		return true;
	}
	return false;
}

@Override
public PublicationInfo[] getPublicationInfos() {
	return publicationInfos.toArray(new PublicationInfo[0]);
}
@Override
public void addPublicationInfo(PublicationInfo publicationInfo) {
	publicationInfos.add(publicationInfo);
}

/**
 * Insert the method's description here.
 * Creation date: (8/21/2004 10:35:26 AM)
 * @return cbit.vcell.biomodel.BioModelChildSummary
 */
public BioModelChildSummary getBioModelChildSummary() {
	if (bioModelChildSummary == null && bioModelChildSummaryString != null) {
		bioModelChildSummary = BioModelChildSummary.fromDatabaseSerialization(bioModelChildSummaryString.toString());
		bioModelChildSummaryString = null;
	}
	if (bioModelChildSummary != null && simKeys != null) {
		bioModelChildSummary.setSimKeys(simKeys); // issue #1746 Phase 2: inject DB-joined sim keys
	}
	return bioModelChildSummary;
}

/**
 * The version's name, or null when it has none.
 */
@Override
public String getGivenName() {
	return this.givenName;
}
/**
 * Set by the info query, from vc_softwareversion.givenName, and by the client from the summary it reads.
 */
public void setGivenName(String givenName) {
	this.givenName = givenName;
}
/** issue #1746 Phase 2: sim keys joined from vc_biomodelsim (set by BioModelTable.getInfo). */
public void setSimKeys(String[] simKeys) {
	this.simKeys = simKeys;
}
/**
 * This method was created in VisualAge.
 * @return cbit.sql.Version
 */
public org.vcell.util.document.Version getVersion() {
	return version;
}
/**
 * Insert the method's description here.
 * Creation date: (1/25/01 12:28:06 PM)
 * @return int
 */
public int hashCode() {
	return getVersion().getVersionKey().hashCode();
}
/**
 * Insert the method's description here.
 * Creation date: (11/14/00 7:44:59 PM)
 * @return java.lang.String
 */
public String toString() {
	String swVersion = (softwareVersion == null ? "null" : softwareVersion.getSoftwareVersionString());
	String bioModelKey = (version == null) ? "null" : String.valueOf(version.getVersionKey());
	return "BioModelInfo(modelKey="+bioModelKey+",Version="+version+",softwareVersion="+swVersion+")";
}
public VersionableType getVersionType() {	
	return VersionableType.BioModelMetaData;
}
public VCellSoftwareVersion getSoftwareVersion() {
	return softwareVersion;
}
public VCDocumentType getVCDocumentType(){
	return VCDocument.VCDocumentType.BIOMODEL_DOC;
}

}
