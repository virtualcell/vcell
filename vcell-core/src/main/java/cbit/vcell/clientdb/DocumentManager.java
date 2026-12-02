/*
 * Copyright (C) 1999-2011 University of Connecticut Health Center
 *
 * Licensed under the MIT License (the "License").
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at:
 *
 *  http://www.opensource.org/licenses/mit-license.php
 */

package cbit.vcell.clientdb;

import cbit.image.VCImage;
import cbit.image.VCImageInfo;
import cbit.rmi.event.SimulationJobStatusEvent;
import cbit.vcell.biomodel.BioModel;
import cbit.vcell.field.FieldDataAllDBEntries;
import cbit.vcell.field.io.FieldData;
import cbit.vcell.field.io.FieldDataShape;
import cbit.vcell.field.io.FieldDataSpec;
import cbit.vcell.geometry.Geometry;
import cbit.vcell.geometry.GeometryInfo;
import cbit.vcell.math.MathException;
import cbit.vcell.mathmodel.MathModel;
import cbit.vcell.message.server.bootstrap.client.RemoteProxyException;
import cbit.vcell.model.*;
import cbit.vcell.numericstest.TestSuiteInfoNew;
import cbit.vcell.numericstest.TestSuiteNew;
import cbit.vcell.numericstest.TestSuiteOP;
import cbit.vcell.numericstest.TestSuiteOPResults;
import cbit.vcell.parser.ExpressionException;
import cbit.vcell.server.DocumentAccessSetting;
import cbit.vcell.server.ReferencingDocuments;
import cbit.vcell.server.SessionManager;
import cbit.vcell.server.SimulationStatus;
import cbit.vcell.solver.VCSimulationIdentifier;
import org.vcell.util.DataAccessException;
import org.vcell.util.DependencyException;
import org.vcell.util.Preference;
import org.vcell.util.document.*;

/**
 * Insert the type's description here.
 * Creation date: (10/28/00 12:05:57 AM)
 * @author: 
 */
public interface DocumentManager {
	
	/**
	 * identifying string, for hashtable passing, et. al
	 */
	public static final String IDENT = "DocumentManager";

/**
 * 
 * @param newListener cbit.vcell.clientdb.DatabaseListener
 */
public void addDatabaseListener(DatabaseListener newListener);

public void addFieldDataDBListener(FieldDataDBEventListener newFieldDataDBEventListener);


/**
 * Insert the method's description here.
 * Creation date: (11/28/00 5:43:16 PM)
 * @param bioModelInfo cbit.vcell.biomodel.BioModelInfo
 * @exception org.vcell.util.DataAccessException The exception description.
 */
VCImageInfo addUserToGroup(VCImageInfo imageInfo,String user) throws DataAccessException, DependencyException;


/**
 * Insert the method's description here.
 * Creation date: (11/28/00 5:43:16 PM)
 * @param bioModelInfo cbit.vcell.biomodel.BioModelInfo
 * @exception org.vcell.util.DataAccessException The exception description.
 */
BioModelInfo addUserToGroup(BioModelInfo bioModelInfo,String user) throws DataAccessException, DependencyException;


/**
 * Insert the method's description here.
 * Creation date: (11/28/00 5:43:16 PM)
 * @param bioModelInfo cbit.vcell.biomodel.BioModelInfo
 * @exception org.vcell.util.DataAccessException The exception description.
 */
GeometryInfo addUserToGroup(GeometryInfo geometryInfo,String user) throws DataAccessException, DependencyException;


/**
 * Insert the method's description here.
 * Creation date: (11/28/00 5:43:16 PM)
 * @param bioModelInfo cbit.vcell.biomodel.BioModelInfo
 * @exception org.vcell.util.DataAccessException The exception description.
 */
MathModelInfo addUserToGroup(MathModelInfo mathModelInfo,String user) throws DataAccessException, DependencyException;


/**
 * Insert the method's description here.
 * Creation date: (5/23/2006 9:28:15 AM)
 * @param vcDocumentInfo cbit.vcell.document.VCDocumentInfo
 * @param curateFunction int
 */
void curate(CurateSpec curateSpec) throws DataAccessException;


/**
 * Insert the method's description here.
 * Creation date: (11/28/00 5:43:16 PM)
 * @param bioModelInfo cbit.vcell.biomodel.BioModelInfo
 * @exception org.vcell.util.DataAccessException The exception description.
 */
void delete(VCImageInfo vcImageInfo) throws DataAccessException;


/**
 * Insert the method's description here.
 * Creation date: (11/28/00 5:43:16 PM)
 * @param bioModelInfo cbit.vcell.biomodel.BioModelInfo
 * @exception org.vcell.util.DataAccessException The exception description.
 */
void delete(BioModelInfo bioModelInfo) throws DataAccessException;


/**
 * Insert the method's description here.
 * Creation date: (11/28/00 5:43:16 PM)
 * @param bioModelInfo cbit.vcell.biomodel.BioModelInfo
 * @exception org.vcell.util.DataAccessException The exception description.
 */
void delete(GeometryInfo geometryInfo) throws DataAccessException;


/**
 * Insert the method's description here.
 * Creation date: (3/26/2001 11:20:28 PM)
 * @param mathModelInfo cbit.vcell.mathmodel.MathModelInfo
 * @exception org.vcell.util.DataAccessException The exception description.
 */
void delete(MathModelInfo mathModelInfo) throws DataAccessException;


/**
 * Insert the method's description here.
 * Creation date: (11/28/00 5:43:16 PM)
 * @param bioModelInfo cbit.vcell.biomodel.BioModelInfo
 * @exception org.vcell.util.DataAccessException The exception description.
 */
FieldDataAllDBEntries getAllFieldDataIDs() throws DataAccessException, RemoteProxyException;



ExternalDataIdentifier analyzeAndSaveFieldFromFile(FieldDataSpec fieldDataSpec) throws DataAccessException;

void fieldDataFromSimulation(KeyValue sourceSim, int jobIndex, String newFieldDataName) throws DataAccessException;

/**
 * Insert the method's description here.
 * Creation date: (10/28/00 12:07:09 AM)
 */
public TestSuiteOPResults doTestSuiteOP(TestSuiteOP tsop) throws DataAccessException;


/**
 * Insert the method's description here.
 * Creation date: (11/14/00 2:50:07 PM)
 * @return cbit.sql.Versionable
 * @param vType cbit.sql.VersionableType
 * @param key cbit.sql.KeyValue
 */
ReferenceQueryResult findReferences(ReferenceQuerySpec sqs) throws DataAccessException;


/**
 * The saved document versions that use a geometry or a field data, as one flat list (what the "Models Using
 * Geometry" and field-data references dialogs show; docs/api-v2-database-families-design.md §4.1): over /api/v2 for
 * the desktop's remote connection, with no RPC fallback.
 */
ReferencingDocuments findReferencingDocuments(ReferenceQuerySpec rqs) throws DataAccessException;


/**
 * The access setting of a version, as the permissions dialog shows it when it opens. Over /api/v2 (the desktop's
 * remote connection) it is read from the server and carries the read's {@code ETag}; on a connection that does not
 * replace access it is the version's summary as this session holds it, without a tag.
 */
DocumentAccessSetting getAccess(VersionInfo versionInfo) throws DataAccessException;


/**
 * True if {@link #replaceAccess} changes a version's access in one change over /api/v2 (always, for the desktop's
 * remote connection); false means the users are changed one at a time through the connection's group methods.
 * Asked when the dialog is accepted, since a reconnect can change the connection while the dialog is open.
 */
boolean replacesAccessInOneChange() throws DataAccessException;


/**
 * Replaces the access setting of a version with the one the permissions dialog shows when it is accepted
 * (design §4.1, P4-22). Over /api/v2 it is one change, conditional on the tag of {@code read}, the setting the
 * dialog was built from. A v2 change is never sent without that condition: when {@code read} has no tag (it came
 * from this session's summary, or the answer lost its {@code ETag}), the access is read again first, and if it is no
 * longer what the dialog was built from, nothing is sent ({@code CHANGED_ELSEWHERE}). Without {@code documents.access}
 * the users to add and remove are changed one at a time over RPC, exactly as the dialog always did. Answers the
 * version's new summary, which replaces the cached one.
 *
 * @param read      the setting the dialog was built from ({@link #getAccess})
 * @param requested the setting the dialog shows when accepted
 * @throws cbit.vcell.server.AccessChangeRefusedException the server refused the change and changed nothing (changed
 *         elsewhere since the read, published, busy, or an invalid user list)
 * @throws cbit.vcell.server.ChangedButNotRefreshedException the change was made, but the summary could not be read
 *         again; the cached one is dropped
 */
VersionInfo replaceAccess(VersionInfo versionInfo, DocumentAccessSetting read, DocumentAccessSetting requested) throws DataAccessException;

	public void generatePDF(BioModel biomodel, java.io.FileOutputStream fos) throws Exception;


	public void generatePDF(BioModel biomodel, java.io.FileOutputStream fos, java.awt.print.PageFormat pageFormat) throws Exception;


	public void generatePDF(Geometry geom, java.io.FileOutputStream fos) throws Exception;


	public void generatePDF(Geometry geom, java.io.FileOutputStream fos, java.awt.print.PageFormat pageFormat) throws Exception;


	public void generatePDF(MathModel mathmodel, java.io.FileOutputStream fos) throws Exception;


	public void generatePDF(MathModel mathmodel, java.io.FileOutputStream fos, java.awt.print.PageFormat pageFormat) throws Exception;


//	public void generateReactionsImage(java.io.FileOutputStream fos,ReactionCartoonTool reactionCartoonToolIN) throws Exception;


	public void generateStructureImage(Model model, String resolution, java.io.FileOutputStream fos) throws Exception;


/**
 * Insert the method's description here.
 * Creation date: (10/28/00 12:07:09 AM)
 */
public BioModel getBioModel(KeyValue bioModelKey) throws DataAccessException;


/**
 * Insert the method's description here.
 * Creation date: (10/28/00 12:07:09 AM)
 */
public BioModel getBioModel(BioModelInfo bioModelInfo) throws DataAccessException;


/**
 * Insert the method's description here.
 * Creation date: (10/28/00 12:07:09 AM)
 */
public BioModelInfo getBioModelInfo(KeyValue bioModelKey) throws DataAccessException;


/**
 * Insert the method's description here.
 * Creation date: (10/28/00 12:07:09 AM)
 */
public BioModelInfo[] getBioModelInfos();


/**
 * Insert the method's description here.
 * Creation date: (1/29/01 10:10:54 AM)
 */
public DBSpecies getBoundSpecies(DBFormalSpecies dbfs) throws DataAccessException;


/**
 * Insert the method's description here.
 * Creation date: (1/29/01 10:10:54 AM)
 */
public DBFormalSpecies[] getDatabaseSpecies(String likeString, boolean isBound, FormalSpeciesType speciesType, int restrictSearch, int rowLimit, boolean bOnlyUser) throws DataAccessException;


/**
 * Insert the method's description here.
 * Creation date: (4/30/2003 10:25:07 PM)
 */
public ReactionDescription[] getDictionaryReactions(ReactionQuerySpec reactionQuerySpec) throws DataAccessException;

/**
 * Insert the method's description here.
 * Creation date: (10/28/00 12:07:09 AM)
 */
public Geometry getGeometry(KeyValue geometryKey) throws DataAccessException;


/**
 * Insert the method's description here.
 * Creation date: (10/28/00 12:07:09 AM)
 */
public Geometry getGeometry(GeometryInfo geometryInfo) throws DataAccessException;


/**
 * Insert the method's description here.
 * Creation date: (11/14/00 2:50:07 PM)
 * @return cbit.sql.Versionable
 * @param vType cbit.sql.VersionableType
 * @param key cbit.sql.KeyValue
 */
GeometryInfo getGeometryInfo(KeyValue key) throws DataAccessException;

/**
 * Insert the method's description here.
 * Creation date: (10/28/00 12:07:09 AM)
 */
public GeometryInfo[] getGeometryInfos();


/**
 * Insert the method's description here.
 * Creation date: (10/28/00 12:07:09 AM)
 */
public VCImage getImage(VCImageInfo vcImageInfo) throws DataAccessException;


/**
 * Insert the method's description here.
 * Creation date: (10/28/00 12:07:09 AM)
 */
public VCImageInfo[] getImageInfos() throws DataAccessException;


/**
 * Insert the method's description here.
 * Creation date: (10/28/00 12:07:09 AM)
 */
public MathModel getMathModel(KeyValue mathModelKey) throws DataAccessException;


/**
 * Insert the method's description here.
 * Creation date: (10/28/00 12:07:09 AM)
 */
public MathModel getMathModel(MathModelInfo mathModelInfo) throws DataAccessException;


/**
 * Insert the method's description here.
 * Creation date: (10/28/00 12:07:09 AM)
 */
public MathModelInfo getMathModelInfo(KeyValue mathModelKey) throws DataAccessException;


/**
 * Insert the method's description here.
 * Creation date: (10/28/00 12:07:09 AM)
 */
public MathModelInfo[] getMathModelInfos();


/**
 * Insert the method's description here.
 * Creation date: (6/10/2004 7:26:38 PM)
 * @param preferences cbit.util.Preference[]
 * @exception java.rmi.RemoteException The exception description.
 */
Preference[] getPreferences() throws DataAccessException;


/**
 * Insert the method's description here.
 * Creation date: (4/30/2003 10:25:07 PM)
 */
public Model getReactionStepAsModel(KeyValue reactionStepKey) throws DataAccessException;


/**
 * Insert the method's description here.
 * Creation date: (10/28/00 12:07:09 AM)
 */
public SimulationStatus getServerSimulationStatus(VCSimulationIdentifier vcSimulationIdentifier) throws DataAccessException;

/**
 * Replaces the cached server status of a simulation with one read from the server (the /api/v2 run-status
 * polling that stands in for status events until the desktop reads v2 events,
 * docs/api-v2-run-control-design.md §4.1). A null status means the simulation never ran.
 */
public void setServerSimulationStatus(VCSimulationIdentifier vcSimulationIdentifier, SimulationStatus simulationStatus);

/**
 * The keys of the simulations whose server status is cached now: what the desktop follows, and what it reads again
 * when the /api/v2 event cursor has expired (docs/api-v2-run-control-design.md §3.3, §4.1 point 4).
 */
public default java.util.Set<KeyValue> getCachedServerSimulationStatusKeys() {
	return java.util.Set.of();
}

/** Drops a simulation's cached server status, so the next read asks the server. */
public default void forgetServerSimulationStatus(KeyValue simulationKey) {
}


	public SessionManager getSessionManager();


/**
 * Insert the method's description here.
 * Creation date: (10/28/00 12:07:09 AM)
 */
public TestSuiteNew getTestSuite(java.math.BigDecimal getThisTS) throws DataAccessException;


/**
 * Insert the method's description here.
 * Creation date: (10/28/00 12:07:09 AM)
 */
public TestSuiteInfoNew[] getTestSuiteInfos() throws DataAccessException;


/**
 * Insert the method's description here.
 * Creation date: (10/28/00 12:07:09 AM)
 */
public User getUser();


/**
 * Whether a VCell user is signed in to the session ({@link cbit.vcell.server.SessionManager#isSignedIn()}): what
 * every feature that needs a login is gated on, never a user name.
 */
public boolean isSignedIn();


/**
 * Insert the method's description here.
 * Creation date: (4/30/2003 10:25:07 PM)
 */
public ReactionDescription[] getUserReactionDescriptions(ReactionQuerySpec reactionQuerySpec) throws DataAccessException;


/**
 * Insert the method's description here.
 * Creation date: (4/30/2003 10:25:07 PM)
 */
public ReactionStepInfo[] getUserReactionStepInfos(KeyValue reactionStepKeys[]) throws DataAccessException;


	/**
 * Insert the method's description here.
 * Creation date: (10/28/00 12:07:09 AM)
 *
 * String vcImageXML is optional
 */
public boolean isChanged(VCImage vcImage, String vcImageXML) throws DataAccessException;


/**
 * Insert the method's description here.
 * Creation date: (10/28/00 12:07:09 AM)
 *
 * String bioModelXML is optional
 */
public boolean isChanged(BioModel bioModel, String bioModelXML) throws DataAccessException;


/**
 * Insert the method's description here.
 * Creation date: (5/21/2004 6:56:30 AM)
 * @return boolean
 * @param vcDocument cbit.vcell.document.VCDocument
 */
boolean isChanged(VCDocument vcDocument) throws DataAccessException;


/**
 * Insert the method's description here.
 * Creation date: (10/28/00 12:07:09 AM)
 *
 * String geometryXML is optional
 */
public boolean isChanged(Geometry geometry, String geometryXML) throws DataAccessException;


/**
 * Insert the method's description here.
 * Creation date: (10/28/00 12:07:09 AM)
 *
 * String mathModelXML is optional
 */
public boolean isChanged(MathModel bioModel, String mathModelXML) throws DataAccessException;


/**
 * 
 * @param newListener cbit.vcell.clientdb.DatabaseListener
 */
public void removeDatabaseListener(DatabaseListener newListener);


/**
 * Insert the method's description here.
 * Creation date: (11/28/00 5:43:16 PM)
 * @param bioModelInfo cbit.vcell.biomodel.BioModelInfo
 * @exception org.vcell.util.DataAccessException The exception description.
 */
VCImageInfo removeUserFromGroup(VCImageInfo imageInfo,String user) throws DataAccessException, DependencyException;


/**
 * Insert the method's description here.
 * Creation date: (11/28/00 5:43:16 PM)
 * @param bioModelInfo cbit.vcell.biomodel.BioModelInfo
 * @exception org.vcell.util.DataAccessException The exception description.
 */
BioModelInfo removeUserFromGroup(BioModelInfo bioModelInfo,String user) throws DataAccessException, DependencyException;


/**
 * Insert the method's description here.
 * Creation date: (11/28/00 5:43:16 PM)
 * @param bioModelInfo cbit.vcell.biomodel.BioModelInfo
 * @exception org.vcell.util.DataAccessException The exception description.
 */
GeometryInfo removeUserFromGroup(GeometryInfo geometryInfo,String user) throws DataAccessException, DependencyException;


/**
 * Insert the method's description here.
 * Creation date: (11/28/00 5:43:16 PM)
 * @param bioModelInfo cbit.vcell.biomodel.BioModelInfo
 * @exception org.vcell.util.DataAccessException The exception description.
 */
MathModelInfo removeUserFromGroup(MathModelInfo mathModelInfo,String user) throws DataAccessException, DependencyException;


/**
 * Insert the method's description here.
 * Creation date: (6/10/2004 7:26:38 PM)
 * @param preferences cbit.util.Preference[]
 * @exception java.rmi.RemoteException The exception description.
 */
void replacePreferences(Preference[] preferences) throws DataAccessException;


/**
 * Insert the method's description here.
 * Creation date: (10/28/00 12:07:09 AM)
 */
public VCImage save(VCImage vcImage) throws DataAccessException;


/**
 * Insert the method's description here.
 * Creation date: (10/28/00 12:07:09 AM)
 */
public BioModel save(BioModel bioModel, String independentSims[]) throws DataAccessException;


/**
 * Insert the method's description here.
 * Creation date: (10/28/00 12:07:09 AM)
 */
public Geometry save(Geometry geometry) throws DataAccessException;


/**
 * Insert the method's description here.
 * Creation date: (10/28/00 12:07:09 AM)
 */
public MathModel save(MathModel bioModel, String independentSims[]) throws DataAccessException;


/**
 * Insert the method's description here.
 * Creation date: (10/28/00 12:07:09 AM)
 */
public VCImage saveAsNew(VCImage vcImage, String newName) throws DataAccessException;


/**
 * Insert the method's description here.
 * Creation date: (10/28/00 12:07:09 AM)
 */
public BioModel saveAsNew(BioModel bioModel, String newName, String independentSims[]) throws DataAccessException;


/**
 * Insert the method's description here.
 * Creation date: (10/28/00 12:07:09 AM)
 */
public Geometry saveAsNew(Geometry geometry, String newName) throws DataAccessException;


/**
 * Insert the method's description here.
 * Creation date: (10/28/00 12:07:09 AM)
 */
public MathModel saveAsNew(MathModel mathModel, String newName, String independentSims[]) throws DataAccessException;


/**
 * Insert the method's description here.
 * Creation date: (11/28/00 5:43:16 PM)
 * @param bioModelInfo cbit.vcell.biomodel.BioModelInfo
 * @exception org.vcell.util.DataAccessException The exception description.
 */
VCImageInfo setGroupPrivate(VCImageInfo imageInfo) throws DataAccessException;


/**
 * Insert the method's description here.
 * Creation date: (11/28/00 5:43:16 PM)
 * @param bioModelInfo cbit.vcell.biomodel.BioModelInfo
 * @exception org.vcell.util.DataAccessException The exception description.
 */
BioModelInfo setGroupPrivate(BioModelInfo bioModelInfo) throws DataAccessException;


/**
 * Insert the method's description here.
 * Creation date: (11/28/00 5:43:16 PM)
 * @param bioModelInfo cbit.vcell.biomodel.BioModelInfo
 * @exception org.vcell.util.DataAccessException The exception description.
 */
GeometryInfo setGroupPrivate(GeometryInfo geometryInfo) throws DataAccessException;


/**
 * Insert the method's description here.
 * Creation date: (11/28/00 5:43:16 PM)
 * @param bioModelInfo cbit.vcell.biomodel.BioModelInfo
 * @exception org.vcell.util.DataAccessException The exception description.
 */
MathModelInfo setGroupPrivate(MathModelInfo mathModelInfo) throws DataAccessException;


/**
 * Insert the method's description here.
 * Creation date: (11/28/00 5:43:16 PM)
 * @param bioModelInfo cbit.vcell.biomodel.BioModelInfo
 * @exception org.vcell.util.DataAccessException The exception description.
 */
VCImageInfo setGroupPublic(VCImageInfo imageInfo) throws DataAccessException;

	/**
	 * Directly save field data to the server. Pre-processing should already be done.
	 * @param fieldData
	 * @return
	 */
	public ExternalDataIdentifier saveFieldData(FieldData fieldData) throws DataAccessException;

	public void deleteFieldData(KeyValue fieldDataKey) throws DataAccessException;

	public FieldDataShape getFieldDataShape(KeyValue fieldDataKey) throws DataAccessException;


public void substituteFieldFuncNames(VCDocument vcDocument,VersionableTypeVersion originalOwner) throws DataAccessException,MathException,ExpressionException;


/**
 * Insert the method's description here.
 * Creation date: (11/28/00 5:43:16 PM)
 * @param bioModelInfo cbit.vcell.biomodel.BioModelInfo
 * @exception org.vcell.util.DataAccessException The exception description.
 */
BioModelInfo setGroupPublic(BioModelInfo bioModelInfo) throws DataAccessException;


/**
 * Insert the method's description here.
 * Creation date: (11/28/00 5:43:16 PM)
 * @param bioModelInfo cbit.vcell.biomodel.BioModelInfo
 * @exception org.vcell.util.DataAccessException The exception description.
 */
GeometryInfo setGroupPublic(GeometryInfo geometryInfo) throws DataAccessException;


/**
 * Insert the method's description here.
 * Creation date: (11/28/00 5:43:16 PM)
 * @param bioModelInfo cbit.vcell.biomodel.BioModelInfo
 * @exception org.vcell.util.DataAccessException The exception description.
 */
MathModelInfo setGroupPublic(MathModelInfo mathModelInfo) throws DataAccessException;


/**
 * Insert the method's description here.
 * Creation date: (10/14/2005 1:40:15 AM)
 * @param jobEvent cbit.rmi.event.SimulationJobStatusEvent
 * @exception org.vcell.util.DataAccessException The exception description.
 */
void updateServerSimulationStatusFromJobEvent(SimulationJobStatusEvent jobEvent) throws DataAccessException;

void preloadSimulationStatus(VCSimulationIdentifier[] simIDs);
}
