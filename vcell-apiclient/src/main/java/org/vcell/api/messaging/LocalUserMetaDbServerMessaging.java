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

import cbit.image.GifParsingException;
import cbit.image.VCImageInfo;
import cbit.vcell.field.FieldDataAllDBEntries;
import cbit.vcell.geometry.GeometryInfo;
import cbit.vcell.message.server.bootstrap.client.RemoteProxyException;
import cbit.vcell.message.server.bootstrap.client.RpcDbServerProxy;
import cbit.vcell.message.server.bootstrap.client.RpcSender;
import cbit.vcell.model.*;
import cbit.vcell.server.DocumentAccessSetting;
import cbit.vcell.server.ReferencingDocuments;
import cbit.vcell.server.SimulationStatusPersistent;
import cbit.vcell.server.UserMetaDbServer;
import cbit.vcell.server.UserRegistrationOP;
import cbit.vcell.server.UserRegistrationResults;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.api.client.ExceptionHandler;
import org.vcell.api.client.VCellApiClient;
import org.vcell.api.mapping.problem.ProblemMapper;
import org.vcell.api.mapping.users.PreferenceMapper;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.CustomObjectMapper;
import org.vcell.restclient.api.VcImageResourceApi;
import org.vcell.restclient.model.*;
import org.vcell.restclient.utils.DtoModelTransforms;
import org.vcell.util.BigString;
import org.vcell.util.DataAccessException;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.document.*;
import org.vcell.util.document.ExternalDataIdentifier;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.SpecialUser;
import org.vcell.util.document.User;

import java.io.IOException;
import java.rmi.RemoteException;
import java.util.*;


/**
 * This type was created in VisualAge.
 */
public class LocalUserMetaDbServerMessaging implements UserMetaDbServer {
	private RpcDbServerProxy dbServerProxy = null;
	private final VCellApiClient vCellApiClient;
	private final UserLoginInfo userLoginInfo;
	private static Logger lg = LogManager.getLogger(LocalUserMetaDbServerMessaging.class);
	/**
	 * Sharing, curation, references and document geometries over /api/v2, with no RPC fallback
	 * (docs/api-v2-database-families-design.md §4.1, build step 7; decision of 2026-12-02).
	 */
	private final DocumentFamiliesV2Facade documentsV2;
	/**
	 * The species and reaction dictionary over /api/v2 with its switch on, RPC with it off
	 * (DictionaryV2Facade.SWITCH_PROPERTY; docs/api-v2-database-families-design.md §2.9).
	 */
	private final DictionaryV2Facade dictionaryV2;
	/** A guest's preferences: local, never sent (#2387 AA-10). */
	private final LocalPreferencesStore localPreferences;
	/** Milliseconds before the one v2 retry of a preference read that failed on the way or with a server error. */
	private final long preferencesRetryDelayMillis;

	/** The pause before a preference read is asked again once (a transient failure while logging in or reconnecting). */
	public static final long PREFERENCES_RETRY_DELAY_MILLIS = 2000;

	/** The identity switch (IdentityV2.PROPERTY): B1 from users/me's roles, not RPC. */
	private java.util.function.BooleanSupplier identityV2 = IdentityV2::fromProperty;
	private IdentityV2.MyAccountSource myAccount;

	/** Tests: the identity switch and users/me (tests must not set a JVM-wide property). */
	void setIdentityV2ForTests(java.util.function.BooleanSupplier identityV2, IdentityV2.MyAccountSource myAccount) {
		this.identityV2 = identityV2;
		this.myAccount = myAccount;
	}

/**
 * This method was created in VisualAge.
 */
public LocalUserMetaDbServerMessaging(UserLoginInfo userLoginInfo, RpcSender rpcSender, VCellApiClient vCellApiClient) {
	this(userLoginInfo, rpcSender, vCellApiClient, LocalPreferencesStore.inVCellHome(), PREFERENCES_RETRY_DELAY_MILLIS);
}

/** Tests: with this store of a guest's preferences and this pause before a preference read is retried. */
LocalUserMetaDbServerMessaging(UserLoginInfo userLoginInfo, RpcSender rpcSender, VCellApiClient vCellApiClient,
		LocalPreferencesStore localPreferences, long preferencesRetryDelayMillis) {
	this.dbServerProxy = new RpcDbServerProxy(userLoginInfo, rpcSender);
	this.vCellApiClient = vCellApiClient;
	this.userLoginInfo = userLoginInfo;
	this.documentsV2 = new DocumentFamiliesV2Facade(new LegacyDocumentCalls(), DocumentsClient.of(vCellApiClient));
	this.dictionaryV2 = new DictionaryV2Facade(new LegacyDictionaryCalls(), DictionaryClient.of(vCellApiClient));
	this.localPreferences = localPreferences;
	this.preferencesRetryDelayMillis = preferencesRetryDelayMillis;
	this.myAccount = vCellApiClient == null ? null : IdentityV2.MyAccountSource.of(vCellApiClient);
}

/**
 * RPC B1, or with the identity switch on, the caller's own roles from {@code GET /api/v2/users/me} as a map holding
 * only the caller (IdentityV2; docs/api-v2-identity-events-design.md §6): both callers only test the caller. Not signed
 * in: an empty map, with no request.
 */
public TreeMap<SpecialUser.SPECIAL_CLAIM,TreeMap<User,String>> getSpecialUsers() throws DataAccessException{
	if (identityV2.getAsBoolean()) {
		if (userLoginInfo.getUser() == null) {
			return new TreeMap<>();   // not signed in: no roles, and users/me would be 401
		}
		try {
			return IdentityV2.specialUsers(myAccount.read());
		} catch (Exception e) {
			lg.error("reading the caller's roles from /api/v2/users/me failed: " + e.getMessage(), e);
			throw new DataAccessException("Could not read your VCell roles: " + e.getMessage(), e);
		}
	}
	try {
	return dbServerProxy.getSpecialUsers();
	} catch (DataAccessException e) {
		lg.error(e.getMessage(),e);
		throw e;
	} catch (Throwable e) {
		lg.error(e.getMessage(),e);
		throw new DataAccessException(e.getMessage(),e);
	}
}

public org.vcell.util.document.VCDocumentInfo curate(CurateSpec curateSpec) throws DataAccessException, ObjectNotFoundException {
	// Archive over /api/v2; Publish is never sent (design §4.1)
	return documentsV2.curate(curateSpec);
}

/**
 * Insert the method's description here.
 * Creation date: (10/22/2003 10:23:06 AM)
 * @throws RemoteException 
 */
public void deleteBioModel(org.vcell.util.document.KeyValue key) throws DataAccessException {
	if (lg.isTraceEnabled()) lg.trace("LocalUserMetaDbServerMessaging.deleteBioModel(Key="+key+")");
    try {
        vCellApiClient.getBioModelApi().deleteBioModel(key.toString());
    } catch (ApiException e) {
		ExceptionHandler.onlyDataAccessOrPermissionException(e);
	}
}

public FieldDataAllDBEntries getAllFieldDataIDs() throws DataAccessException {
    List<FieldDataReference> fieldDataReferences = null;
    try {
        fieldDataReferences = vCellApiClient.getFieldDataApi().getAllIDs();
    } catch (ApiException e) {
        ExceptionHandler.onlyDataAccessOrPermissionException(e);
    }
    return DtoModelTransforms.fieldDataReferencesToDBResults(fieldDataReferences);
}


public void fieldDataFromSimulation(KeyValue sourceSim, int jobIndex, String newFieldDataName) {
    try {
        vCellApiClient.getFieldDataApi().createFromSimulation(sourceSim.toString(), jobIndex, newFieldDataName);
    } catch (ApiException e) {
        throw new RuntimeException(e);
    }
}

	@Override
	public Hashtable<String, ExternalDataIdentifier> copyModelsFieldData(String modelKey, VersionableType modelType) {
		try {
			SourceModel copyFieldData = new SourceModel().modelID(modelKey.toString());

			ModelType modelType1 = VersionableType.MathModelMetaData == modelType ? ModelType.MATHMODEL : ModelType.BIOMODEL;
			copyFieldData.modelType(modelType1);
			Map<String, org.vcell.restclient.model.ExternalDataIdentifier> result = vCellApiClient.getFieldDataApi().copyModelsFieldData(copyFieldData);
			Hashtable<String, ExternalDataIdentifier> toBeReturned = new Hashtable<>();
			for (String key : result.keySet()){
				toBeReturned.put(key, DtoModelTransforms.dtoToExternalDataIdentifier(result.get(key)));
			}
			return toBeReturned;
		} catch (Exception e) {
			throw new RuntimeException(e);
		}
	}

	/**
 * Insert the method's description here.
 * Creation date: (10/22/2003 10:23:06 AM)
 * @throws RemoteException 
 */
public void deleteGeometry(org.vcell.util.document.KeyValue key) throws DataAccessException {

	try {
		if (lg.isTraceEnabled()) lg.trace("LocalUserMetaDbServerMessaging.deleteGeometry(Key="+key+")");
		vCellApiClient.getGeometryApi().deleteGeometry(key.toString());
	} catch (ApiException e) {
		ExceptionHandler.onlyDataAccessOrPermissionException(e);
		throw new RuntimeException("Expected error handler to throw an error.", e);
	}
}


/**
 * Insert the method's description here.
 * Creation date: (10/22/2003 10:23:06 AM)
 * @throws RemoteException 
 */
public void deleteMathModel(org.vcell.util.document.KeyValue key) throws DataAccessException {

	try {
		if (lg.isTraceEnabled()) lg.trace("LocalUserMetaDbServerMessaging.deleteMathModel(Key="+key+")");
		vCellApiClient.getMathModelApi().deleteMathModel(key.toString());
	} catch (ApiException e) {
		ExceptionHandler.onlyDataAccessOrPermissionException(e);
		throw new RuntimeException("Expected error handler to throw an error.", e);
	}
}



/**
 * Insert the method's description here.
 * Creation date: (10/22/2003 10:23:06 AM)
 * @throws RemoteException 
 */
public void deleteVCImage(org.vcell.util.document.KeyValue key) throws DataAccessException {

	VcImageResourceApi vcImageResourceApi = vCellApiClient.getVcImageApi();
	try {
		vcImageResourceApi.deleteImageVCML(key.toString());
	} catch (ApiException e) {
		ExceptionHandler.onlyDataAccessOrPermissionException(e);
		throw new RuntimeException("Exception handler did not throw an error.", e);
	}
}


public cbit.vcell.numericstest.TestSuiteOPResults doTestSuiteOP(cbit.vcell.numericstest.TestSuiteOP tsop) throws DataAccessException {
	// ModelGeometryOP over /api/v2; other test-suite operations go to RPC, but the desktop no longer sends any (its testing framework was removed)
	return documentsV2.doTestSuiteOP(tsop);
}

private cbit.vcell.numericstest.TestSuiteOPResults rpcDoTestSuiteOP(cbit.vcell.numericstest.TestSuiteOP tsop) throws DataAccessException {

	try {
		if (lg.isTraceEnabled()) lg.trace("LocalUserMetaDbServerMessaging.doTestSuiteOP("+tsop+")");
		return dbServerProxy.doTestSuiteOP(tsop);
	} catch (DataAccessException e) {
		lg.error(e.getMessage(),e);
		throw e;
	} catch (Throwable e) {
		lg.error(e.getMessage(),e);
		throw new DataAccessException(e.getMessage());
	}
}


public org.vcell.util.document.ReferenceQueryResult findReferences(org.vcell.util.document.ReferenceQuerySpec rqs) throws DataAccessException, ObjectNotFoundException {

	try {
		if (lg.isTraceEnabled()) lg.trace("LocalUserMetaDbServerMessaging.findReferences(rqs="+rqs+")");
		return dbServerProxy.findReferences(rqs);
	} catch (DataAccessException e) {
		lg.error(e.getMessage(),e);
		throw e;
	} catch (Throwable e) {
		lg.error(e.getMessage(),e);
		throw new DataAccessException(e.getMessage());
	}
}



public org.vcell.util.document.BioModelInfo getBioModelInfo(org.vcell.util.document.KeyValue bioModelKey) throws DataAccessException, ObjectNotFoundException {

	try {
		BioModelSummary context = vCellApiClient.getBioModelApi().getBioModelSummary(bioModelKey.toString());
		return DtoModelTransforms.bioModelContextToBioModelInfo(context);
	} catch (ApiException e) {
		ExceptionHandler.onlyDataAccessOrPermissionException(e);
		throw new RuntimeException("Exception handler did not throw an exception.");
	}
}


public org.vcell.util.document.BioModelInfo[] getBioModelInfos(boolean bAll) throws DataAccessException {

	try {
		if (lg.isTraceEnabled()) lg.trace("LocalUserMetaDbServerMessaging.getBioModelInfos(bAll="+bAll+")");
		List<BioModelSummary> contexts = vCellApiClient.getBioModelApi().getBioModelSummaries(bAll);
		BioModelInfo[] infos = new BioModelInfo[contexts.size()];
		for(int i = 0; i < contexts.size(); i++){
			infos[i] = DtoModelTransforms.bioModelContextToBioModelInfo(contexts.get(i));
		}
		return infos;
	} catch (ApiException e) {
		ExceptionHandler.onlyDataAccessOrPermissionException(e);
		throw new RuntimeException("Exception handler did not throw an exception.");
	}
}


/**
 * getVersionInfo method comment.
 * @throws RemoteException 
 */
public BigString getBioModelXML(KeyValue bioModelKey) throws DataAccessException {
	try {
		if (lg.isTraceEnabled()) lg.trace("LocalUserMetaDbServerMessaging.getBioModelXML(key="+bioModelKey+")");
        return new BigString(vCellApiClient.getBioModelApi().getBioModelVCML(bioModelKey.toString()));
	} catch (ApiException e) {
		ExceptionHandler.onlyDataAccessOrPermissionException(e);
		throw new RuntimeException("Exception handler did not throw an error.", e);
	}
}


/**
 * Insert the method's description here.
 * Creation date: (2/26/2003 3:26:10 PM)
 * @throws RemoteException 
 */
public DBSpecies getBoundSpecies(DBFormalSpecies dbfs) throws DataAccessException{

	try {
		if (lg.isTraceEnabled()) lg.trace("LocalUserMetaDbServerMessaging.getBoundSpecies");
		return dbServerProxy.getBoundSpecies(dbfs);
	} catch (DataAccessException e) {
		lg.error(e.getMessage(),e);
		throw e;
	} catch (Throwable e) {
		lg.error(e.getMessage(),e);
		throw new DataAccessException(e.getMessage());
	}
}


/**
 * Insert the method's description here.
 * Creation date: (2/20/2003 2:11:12 PM)
 * @throws RemoteException 
 */
public DBFormalSpecies[] getDatabaseSpecies(String likeString,boolean isBound,FormalSpeciesType speciesType,int restrictSearch,int rowLimit,boolean bOnlyUser) throws DataAccessException{

	try {
		if (lg.isTraceEnabled()) lg.trace("LocalUserMetaDbServerMessaging.getDatabaseSpecies");
		return dictionaryV2.getDatabaseSpecies(likeString,isBound,speciesType,restrictSearch,rowLimit,bOnlyUser);
	} catch (DataAccessException e) {
		lg.error(e.getMessage(),e);
		throw e;
	} catch (Throwable e) {
		lg.error(e.getMessage(),e);
		throw new DataAccessException(e.getMessage());
	}
}


/**
 * getDictionaryReactions method comment.
 * @throws RemoteException 
 */
public cbit.vcell.model.ReactionDescription[] getDictionaryReactions(ReactionQuerySpec reactionQuerySpec) throws DataAccessException {

	try {
		if (lg.isTraceEnabled()) lg.trace("LocalUserMetaDbServerMessaging.getDictionaryReactions");
		return dbServerProxy.getDictionaryReactions(reactionQuerySpec);
	} catch (DataAccessException e) {
		lg.error(e.getMessage(),e);
		throw e;
	} catch (Throwable e) {
		lg.error(e.getMessage(),e);
		throw new DataAccessException(e.getMessage());
	}
}

public cbit.vcell.geometry.GeometryInfo getGeometryInfo(org.vcell.util.document.KeyValue geoKey) throws DataAccessException, ObjectNotFoundException {

	try {
		if (lg.isTraceEnabled()) lg.trace("LocalUserMetaDbServerMessaging.getGeometryInfo(key="+geoKey+")");
		return DtoModelTransforms.geometrySummaryToGeometryInfo(vCellApiClient.getGeometryApi().getGeometrySummary(geoKey.toString()));
	} catch (ApiException e) {
		ExceptionHandler.onlyDataAccessOrPermissionException(e);
		throw new RuntimeException("Expected error handler to throw an error.", e);
	}
}


public cbit.vcell.geometry.GeometryInfo[] getGeometryInfos(boolean bAll) throws DataAccessException {

	try {
		if (lg.isTraceEnabled()) lg.trace("LocalUserMetaDbServerMessaging.getGeometryInfos(bAll="+bAll+")");
		List<GeometrySummary> summaries = vCellApiClient.getGeometryApi().getGeometrySummaries(bAll);
		GeometryInfo[] infos = new GeometryInfo[summaries.size()];
		for(int i = 0; i < summaries.size(); i++){
			infos[i] = DtoModelTransforms.geometrySummaryToGeometryInfo(summaries.get(i));
		}
		return infos;
	}  catch (ApiException e) {
		ExceptionHandler.onlyDataAccessOrPermissionException(e);
		throw new RuntimeException("Expected error handler to throw an error.", e);
	}
}


/**
 * getVersionInfo method comment.
 * @throws RemoteException 
 */
public BigString getGeometryXML(KeyValue geometryKey) throws DataAccessException {

	try {
		if (lg.isTraceEnabled()) lg.trace("LocalUserMetaDbServerMessaging.getGeometryXML(key="+geometryKey+")");
		return new BigString(vCellApiClient.getGeometryApi().getGeometryVCML(geometryKey.toString()));
	}  catch (ApiException e) {
		ExceptionHandler.onlyDataAccessOrPermissionException(e);
		throw new RuntimeException("Expected error handler to throw an error.", e);
	}

}


	public MathModelInfo getMathModelInfo(KeyValue key) throws DataAccessException, ObjectNotFoundException {
		try {
			MathModelSummary summary = vCellApiClient.getMathModelApi().getSummary(key.toString());
			return DtoModelTransforms.mathModelContextToMathModel(summary);
		} catch (ApiException e) {
            ExceptionHandler.onlyDataAccessOrPermissionException(e);
			throw new RuntimeException("Exception handler did not throw an exception.");
        }
    }


	public org.vcell.util.document.MathModelInfo[] getMathModelInfos(boolean bAll) throws DataAccessException {
	try {
		if (lg.isTraceEnabled()) lg.trace("LocalUserMetaDbServerMessaging.getMathModelInfos(bAll="+bAll+")");
		List<MathModelSummary> summaries = vCellApiClient.getMathModelApi().getSummaries(bAll);
		MathModelInfo[] modelInfos = new MathModelInfo[summaries.size()];
		for (int i = 0; i < summaries.size(); i++) {
			modelInfos[i] = DtoModelTransforms.mathModelContextToMathModel(summaries.get(i));
		}
		return modelInfos;
	} catch (ApiException e) {
		ExceptionHandler.onlyDataAccessOrPermissionException(e);
		throw new RuntimeException("Exception handler did not throw an error.", e);
	}
}


/**
 * getVersionInfo method comment.
 * @throws RemoteException 
 */
public BigString getMathModelXML(KeyValue mathModelKey) throws DataAccessException, ObjectNotFoundException {
	try {
		if (lg.isTraceEnabled()) lg.trace("LocalUserMetaDbServerMessaging.getMathModelXML(mathModelKey="+mathModelKey+")");
		String xml = vCellApiClient.getMathModelApi().getVCML(mathModelKey.toString());
		return new BigString(xml);
	} catch (ApiException e) {
		ExceptionHandler.onlyDataAccessOrPermissionException(e);
		throw new RuntimeException("Exception handler did not throw an error.", e);
	}

}


/**
 * Insert the method's description here.
 * Creation date: (6/10/2004 7:51:49 PM)
 * @return cbit.util.Preference
 * @exception DataAccessException The exception description.
 * @exception java.rmi.RemoteException The exception description.
 */
public org.vcell.util.Preference[] getPreferences() throws DataAccessException {

	if (lg.isTraceEnabled()) lg.trace("LocalUserMetaDbServerMessaging.getPreferences()");
	if (notSignedIn()) {
		// not signed in: local preferences, no server call of any kind (#2387 AA-10)
		return localPreferences.read();
	}
	// /api/v2 only (decision of 2026-12-02): a failure is reported, never repeated over RPC. A read that failed on the
	// way or with a server error is asked again once, over v2, after a short pause (a reconnect meeting a server that
	// is still starting, say); the read is safe to repeat
	for (int attempt = 1; ; attempt++) {
		try {
			return PreferenceMapper.toDomain(vCellApiClient.getUsersAccountsApi().getMyPreferences());
		} catch (ApiException e) {
			if (attempt == 1 && isTransient(e)) {
				lg.info("preferences: GET /api/v2/users/me/preferences failed (" + (e.getCode() == 0 ? "no answer" : "HTTP " + e.getCode())
						+ "); asking again in " + preferencesRetryDelayMillis + " ms");
				pause(preferencesRetryDelayMillis);
				continue;
			}
			throw preferencesFailed("Reading your preferences", e);
		} catch (RuntimeException e) {
			// an answer this client cannot map, or a sign-in that could not be renewed
			throw preferencesFailed("Reading your preferences", e);
		}
	}
}

/** A failure a second attempt may not meet: no answer (or a timeout), or a server error. */
private static boolean isTransient(ApiException e) {
	return e.getCode() == 0 || e.getCode() >= 500 || e.getCause() instanceof IOException;
}

private static void pause(long millis) throws DataAccessException {
	try {
		Thread.sleep(millis);
	} catch (InterruptedException e) {
		Thread.currentThread().interrupt();
		throw new DataAccessException("Reading your preferences was interrupted", e);
	}
}


/**
 * getReactionStep method comment.
 * @throws RemoteException 
 */
public String getReactionStepAsModel(org.vcell.util.document.KeyValue rxID) throws DataAccessException {

	try {
		if (lg.isTraceEnabled()) lg.trace("LocalUserMetaDbServerMessaging.getReactionStepAsModel()");
		return dictionaryV2.getReactionStepAsModel(rxID);
	} catch (DataAccessException e) {
		lg.error(e.getMessage(),e);
		throw e;
	} catch (Throwable e) {
		lg.error(e.getMessage(),e);
		throw new DataAccessException(e.getMessage());
	}
}


/**
 * getReactionStepInfos method comment.
 * @throws RemoteException 
 */
public cbit.vcell.model.ReactionStepInfo[] getReactionStepInfos(org.vcell.util.document.KeyValue[] reactionStepKeys) throws DataAccessException {

	try {
		if (lg.isTraceEnabled()) lg.trace("LocalUserMetaDbServerMessaging.getReactionStepInfos()");
		return dictionaryV2.getReactionStepInfos(reactionStepKeys);
	} catch (DataAccessException e) {
		lg.error(e.getMessage(),e);
		throw e;
	} catch (Throwable e) {
		lg.error(e.getMessage(),e);
		throw new DataAccessException(e.getMessage());
	}
}



public SimulationStatusPersistent getSimulationStatus(org.vcell.util.document.KeyValue simulationKey) throws DataAccessException, ObjectNotFoundException {

	try {
		if (lg.isTraceEnabled()) lg.trace("LocalUserMetaDbServerMessaging.getSimulationStatus(key="+simulationKey+")");
		SimulationStatusPersistent simulationStatus = dbServerProxy.getSimulationStatus(simulationKey);
		return simulationStatus;
	} catch (DataAccessException e) {
		lg.error(e.getMessage(),e);
		throw e;
	} catch (Throwable e) {
		lg.error(e.getMessage(),e);
		throw new DataAccessException(e.getMessage());
	}

}


/**
 * getVersionInfo method comment.
 * @throws RemoteException 
 */
public BigString getSimulationXML(KeyValue simKey) throws DataAccessException, ObjectNotFoundException {

	try {
		if (lg.isTraceEnabled()) lg.trace("LocalUserMetaDbServerMessaging.getSimulationXML(simKey="+simKey+")");
		BigString xml = dbServerProxy.getSimulationXML(simKey);
		return xml;
	} catch (DataAccessException e) {
		lg.error(e.getMessage(),e);
		throw e;
	} catch (Throwable e) {
		lg.error(e.getMessage(),e);
		throw new DataAccessException(e.getMessage());
	}

}


public cbit.vcell.numericstest.TestSuiteNew getTestSuite(java.math.BigDecimal getThisTS) throws DataAccessException {

	try {
		if (lg.isTraceEnabled()) lg.trace("LocalUserMetaDbServerMessaging.getTestSuite("+getThisTS+")");
		return dbServerProxy.getTestSuite(getThisTS);
	} catch (DataAccessException e) {
		lg.error(e.getMessage(),e);
		throw e;
	} catch (Throwable e) {
		lg.error(e.getMessage(),e);
		throw new DataAccessException(e.getMessage());
	}
}


public cbit.vcell.numericstest.TestSuiteInfoNew[] getTestSuiteInfos() throws DataAccessException {

	try {
		if (lg.isTraceEnabled()) lg.trace("LocalUserMetaDbServerMessaging.getTestSuiteInfos()");
		return dbServerProxy.getTestSuiteInfos();
	} catch (DataAccessException e) {
		lg.error(e.getMessage(),e);
		throw e;
	} catch (Throwable e) {
		lg.error(e.getMessage(),e);
		throw new DataAccessException(e.getMessage());
	}
}


/**
 * Insert the method's description here.
 * Creation date: (10/22/2003 10:23:06 AM)
 * @return cbit.vcell.dictionary.ReactionDescription[]
 * @param reactionQuerySpec cbit.vcell.modeldb.ReactionQuerySpec
 * @throws RemoteException 
 */
public cbit.vcell.model.ReactionDescription[] getUserReactionDescriptions(ReactionQuerySpec reactionQuerySpec) throws DataAccessException {

	try {
		if (lg.isTraceEnabled()) lg.trace("LocalUserMetaDbServerMessaging.getUserReactionDescriptions()");
		return dictionaryV2.getUserReactionDescriptions(reactionQuerySpec);
	} catch (DataAccessException e) {
		lg.error(e.getMessage(),e);
		throw e;
	} catch (Throwable e) {
		lg.error(e.getMessage(),e);
		throw new DataAccessException(e.getMessage());
	}
}


public cbit.image.VCImageInfo getVCImageInfo(org.vcell.util.document.KeyValue imgKey) throws DataAccessException, ObjectNotFoundException {

	VcImageResourceApi vcImageResourceApi = vCellApiClient.getVcImageApi();
	try {
		VCImageSummary summary = vcImageResourceApi.getImageSummary(imgKey.toString());
		return DtoModelTransforms.imageSummaryToVCImageInfo(summary);
	} catch (ApiException e) {
		ExceptionHandler.onlyDataAccessOrPermissionException(e);
		throw new RuntimeException("Exception handler did not throw an error.", e);
	}
}


public cbit.image.VCImageInfo[] getVCImageInfos(boolean bAll) throws DataAccessException {

	VcImageResourceApi vcImageResourceApi = vCellApiClient.getVcImageApi();
	try {
		List<VCImageSummary> summaries = vcImageResourceApi.getImageSummaries(bAll);
		return summaries.stream().map(DtoModelTransforms::imageSummaryToVCImageInfo).toArray(VCImageInfo[]::new);
	} catch (ApiException e) {
		ExceptionHandler.onlyDataAccessOrPermissionException(e);
		throw new RuntimeException("Exception handler did not throw an error.", e);
	}
}


/**
 * getVersionInfo method comment.
 * @throws RemoteException 
 */
public BigString getVCImageXML(KeyValue imageKey) throws DataAccessException, ObjectNotFoundException {
	VcImageResourceApi vcImageResourceApi = vCellApiClient.getVcImageApi();
	try {
		return new BigString(vcImageResourceApi.getImageVCML(imageKey.toString()));
	} catch (ApiException e) {
		ExceptionHandler.onlyDataAccessOrPermissionException(e);
		throw new RuntimeException("Exception handler did not throw an error.", e);
	}
}


/**
 * Insert the method's description here.
 * Creation date: (10/22/2003 10:23:06 AM)
 * @return cbit.vcell.modeldb.VCInfoContainer
 * @throws RemoteException 
 */
public VCInfoContainer getVCInfoContainer() throws DataAccessException {

	try {
		if (lg.isTraceEnabled()) lg.trace("LocalUserMetaDbServerMessaging.getVCInfoContainer()");
		VCInfoContainerSummary summary = vCellApiClient.getVcInfoContainerApi().getVCInfoContainer();
		BioModelInfo[] bioModelInfos = summary.getBioModelSummaries().stream()
				.map(DtoModelTransforms::bioModelContextToBioModelInfo).toArray(BioModelInfo[]::new);
		MathModelInfo[] mathModelInfos = summary.getMathModelSummaries().stream()
				.map(DtoModelTransforms::mathModelContextToMathModel).toArray(MathModelInfo[]::new);
		GeometryInfo[] geometryInfos = summary.getGeometrySummaries().stream()
				.map(DtoModelTransforms::geometrySummaryToGeometryInfo).toArray(GeometryInfo[]::new);
		VCImageInfo[] vcImageInfos = summary.getVcImageSummaries().stream()
				.map(DtoModelTransforms::imageSummaryToVCImageInfo).toArray(VCImageInfo[]::new);
		return new VCInfoContainer(userLoginInfo.getUser(), vcImageInfos, geometryInfos, mathModelInfos, bioModelInfos);
	} catch (ApiException e) {
		ExceptionHandler.onlyDataAccessOrPermissionException(e);
		throw new RuntimeException("Exception handler did not throw an exception.");
	}
}


/**
 * This method was created in VisualAge.
 * @return void
 * @param key KeyValue
 * @exception DataAccessException The exception description.
 * @exception java.rmi.RemoteException The exception description.
 */
public org.vcell.util.document.VersionInfo groupAddUser(org.vcell.util.document.VersionableType vType, org.vcell.util.document.KeyValue key,String addUserToGroup, boolean isHidden) throws DataAccessException, ObjectNotFoundException {
	// over /api/v2: read, change, replace with If-Match (design §4.1)
	return documentsV2.groupAddUser(vType, key, addUserToGroup, isHidden);
}


/**
 * This method was created in VisualAge.
 * @return void
 * @param key KeyValue
 * @exception DataAccessException The exception description.
 * @exception java.rmi.RemoteException The exception description.
 */
public org.vcell.util.document.VersionInfo groupRemoveUser(org.vcell.util.document.VersionableType vType, org.vcell.util.document.KeyValue key,String userRemoveFromGroup,boolean isHiddenFromOwner) throws DataAccessException, ObjectNotFoundException {
	// over /api/v2: read, change, replace with If-Match (design §4.1)
	return documentsV2.groupRemoveUser(vType, key, userRemoveFromGroup, isHiddenFromOwner);
}


/**
 * This method was created in VisualAge.
 * @return void
 * @param key KeyValue
 * @exception DataAccessException The exception description.
 * @exception java.rmi.RemoteException The exception description.
 */
public org.vcell.util.document.VersionInfo groupSetPrivate(org.vcell.util.document.VersionableType vType, org.vcell.util.document.KeyValue key) throws DataAccessException, ObjectNotFoundException {
	// over /api/v2: read, change, replace with If-Match (design §4.1)
	return documentsV2.groupSetPrivate(vType, key);
}


/**
 * This method was created in VisualAge.
 * @return void
 * @param key KeyValue
 * @exception DataAccessException The exception description.
 * @exception java.rmi.RemoteException The exception description.
 */
public org.vcell.util.document.VersionInfo groupSetPublic(org.vcell.util.document.VersionableType vType, org.vcell.util.document.KeyValue key) throws DataAccessException, ObjectNotFoundException {
	// over /api/v2: read, change, replace with If-Match (design §4.1)
	return documentsV2.groupSetPublic(vType, key);
}


/**
 * Insert the method's description here.
 * Creation date: (6/10/2004 7:51:49 PM)
 * @param preferences cbit.util.Preference[]
 * @exception java.rmi.RemoteException The exception description.
 */
public void replacePreferences(org.vcell.util.Preference[] preferences) throws DataAccessException {

	if (lg.isTraceEnabled()) lg.trace("LocalUserMetaDbServerMessaging.replacePreferences()");
	if (notSignedIn()) {
		// not signed in: kept on this computer, never sent (#2387 AA-10)
		try {
			localPreferences.write(preferences);
			return;
		} catch (IOException e) {
			throw new DataAccessException("Saving your preferences on this computer failed: " + e.getMessage(), e);
		}
	}
	// /api/v2 only (decision of 2026-12-02): a failure is reported, never repeated over RPC (a write is not retried)
	try {
		vCellApiClient.getUsersAccountsApi().replaceMyPreferences(PreferenceMapper.toDto(preferences));
	} catch (ApiException e) {
		throw preferencesFailed("Saving your preferences", e);
	} catch (RuntimeException e) {
		throw preferencesFailed("Saving your preferences", e);
	}
}


/**
 * getVersionInfo method comment.
 * @throws RemoteException 
 */
public BigString saveBioModel(BigString bioModelXML, String independentSims[]) throws DataAccessException {
	if (lg.isTraceEnabled()) lg.trace("LocalUserMetaDbServerMessaging.saveBioModel()");
    String savedBioModelXML = null;
    try {
        savedBioModelXML = vCellApiClient.getBioModelApi().saveBioModel(
				bioModelXML.toString(),
				null,
				independentSims == null ? null : Arrays.asList(independentSims)
        );
    } catch (ApiException e) {
        ExceptionHandler.onlyDataAccessOrPermissionException(e);
    }
    return new BigString(savedBioModelXML);
}


/**
 * getVersionInfo method comment.
 * @throws RemoteException 
 */
public BigString saveBioModelAs(BigString bioModelXML, String newName, String independentSims[]) throws DataAccessException {

	if (lg.isTraceEnabled()) lg.trace("LocalUserMetaDbServerMessaging.saveBioModel(newName="+newName+")");
    String savedBioModelXML = null;
    try {
        savedBioModelXML = vCellApiClient.getBioModelApi().saveBioModel(
						bioModelXML.toString(),
						newName,
						independentSims == null ? null : Arrays.asList(independentSims)
		);
    } catch (ApiException e) {
        ExceptionHandler.onlyDataAccessOrPermissionException(e);
    }
    return new BigString(savedBioModelXML);

}


/**
 * getVersionInfo method comment.
 * @throws RemoteException 
 */
public BigString saveGeometry(BigString geometryXML) throws DataAccessException {

	try {
		if (lg.isTraceEnabled()) lg.trace("LocalUserMetaDbServerMessaging.saveGeometry()");
		return new BigString(vCellApiClient.getGeometryApi().saveGeometry(geometryXML.toString(), null));
	} catch (ApiException e) {
		ExceptionHandler.onlyDataAccessOrPermissionException(e);
		throw new RuntimeException("Expected error handler to throw an error.", e);
	}

}


/**
 * getVersionInfo method comment.
 * @throws RemoteException 
 */
public BigString saveGeometryAs(BigString geometryXML, String newName) throws DataAccessException {

	try {
		if (lg.isTraceEnabled()) lg.trace("LocalUserMetaDbServerMessaging.saveGeometryAs(newName="+newName+")");
		return new BigString(vCellApiClient.getGeometryApi().saveGeometry(geometryXML.toString(), newName));
	}  catch (ApiException e) {
		ExceptionHandler.onlyDataAccessOrPermissionException(e);
		throw new RuntimeException("Expected error handler to throw an error.", e);
	}

}


/**
 * getVersionInfo method comment.
 * @throws RemoteException 
 */
public BigString saveMathModel(BigString mathModelXML, String independentSims[]) throws DataAccessException {

	try {
		if (lg.isTraceEnabled()) lg.trace("LocalUserMetaDbServerMessaging.saveMathModel()");
		List<String> sims = independentSims == null ? null : Arrays.asList(independentSims);
		String savedMathModelXML = vCellApiClient.getMathModelApi().saveMathModel(mathModelXML.toString(),null, sims);
		return new BigString(savedMathModelXML);
	} catch (ApiException e) {
		ExceptionHandler.onlyDataAccessOrPermissionException(e);
		throw new RuntimeException("Exception handler did not throw an error.", e);
	}

}


/**
 * getVersionInfo method comment.
 * @throws RemoteException 
 */
public BigString saveMathModelAs(BigString mathModelXML, String newName, String independentSims[]) throws DataAccessException {

	try {
		if (lg.isTraceEnabled()) lg.trace("LocalUserMetaDbServerMessaging.saveMathModel(newName="+newName+")");
		List<String> sims = independentSims == null ? null : Arrays.asList(independentSims);
		String savedMathModelXML = vCellApiClient.getMathModelApi().saveMathModel(mathModelXML.toString(),newName,
				sims);
		return new BigString(savedMathModelXML);
	} catch (ApiException e) {
		ExceptionHandler.onlyDataAccessOrPermissionException(e);
		throw new RuntimeException("Exception handler did not throw an error.", e);
	}

}



/**
 * getVersionInfo method comment.
 * @throws RemoteException 
 */
public BigString saveVCImage(BigString vcImageXML) throws DataAccessException {

	VcImageResourceApi vcImageResourceApi = vCellApiClient.getVcImageApi();
	try {
		return new BigString(vcImageResourceApi.saveImageVCML(vcImageXML.toString(), null));
	} catch (ApiException e) {
		ExceptionHandler.onlyDataAccessOrPermissionException(e);
		throw new RuntimeException("Exception handler did not throw an error.", e);
	}

}


/**
 * getVersionInfo method comment.
 * @throws RemoteException 
 */
public BigString saveVCImageAs(BigString vcImageXML, String newName) throws DataAccessException {
	VcImageResourceApi vcImageResourceApi = vCellApiClient.getVcImageApi();
	try {
		if (lg.isTraceEnabled()) lg.trace("LocalUserMetaDbServerMessaging.saveVCImage(newName=" + newName + ")");
        return new BigString(vcImageResourceApi.saveImageVCML(vcImageXML.toString(), newName));
	} catch (ApiException e) {
		ExceptionHandler.onlyDataAccessOrPermissionException(e);
		throw new RuntimeException("Exception handler did not throw an error.", e);
	}
}

/**
 * True for a session that is not signed in: connected with no user (docs/api-v2-anonymous-access-design.md §4.1).
 * Its preferences are local ({@link LocalPreferencesStore}), never read from or sent to a server, over v2 or RPC
 * (#2387 AA-10, accepted by the lead architect 2026-12-02). This route is chosen by the session before any call,
 * never after a v2 failure.
 */
private boolean notSignedIn() {
	return userLoginInfo == null || userLoginInfo.getUser() == null;
}

/**
 * A failed /api/v2 preferences call, as the desktop reports it: a {@link DataAccessException} (what the login's
 * preference read and the preference save already handle) with the problem's text, a refused sign-in (401) included,
 * or the HTTP status, or what went wrong on the way when there was no answer. Never answered over RPC instead.
 */
private static DataAccessException preferencesFailed(String what, RuntimeException e) {
	return new DataAccessException(what + " failed: " + e.getClass().getSimpleName()
			+ (e.getMessage() == null ? "" : ": " + e.getMessage()), e);
}

private static DataAccessException preferencesFailed(String what, ApiException e) {
	org.vcell.api.dto.problem.Problem problem = problemOf(e);
	if (problem != null && problem.type() != null) {
		return new DataAccessException(ProblemMapper.toDomainException(problem).getMessage(), e);
	}
	return new DataAccessException(what + " failed: " + (e.getCode() == 0
			? "no answer from the server (" + (e.getCause() == null ? e : e.getCause()).getClass().getSimpleName() + ")"
			: "HTTP " + e.getCode()), e);
}

@Override
public boolean replacesDocumentAccess() {
	return documentsV2.replacesDocumentAccess();
}

@Override
public DocumentAccessSetting getDocumentAccess(VersionableType vType, KeyValue key) throws DataAccessException {
	return documentsV2.getDocumentAccess(vType, key);
}

@Override
public VersionInfo replaceDocumentAccess(VersionableType vType, KeyValue key, DocumentAccessSetting setting) throws DataAccessException {
	return documentsV2.replaceDocumentAccess(vType, key, setting);
}

@Override
public ReferencingDocuments listReferencingDocuments(ReferenceQuerySpec rqs) throws DataAccessException {
	return documentsV2.listReferencingDocuments(rqs);
}

/** The dictionary's RPC calls: the off position of its switch. */
private class LegacyDictionaryCalls implements DictionaryV2Facade.Legacy {
	@Override
	public cbit.vcell.model.DBFormalSpecies[] getDatabaseSpecies(String likeString, boolean isBound, cbit.vcell.model.FormalSpeciesType speciesType,
			int restrictSearch, int rowLimit, boolean bOnlyUser) throws DataAccessException {
		return dbServerProxy.getDatabaseSpecies(likeString, isBound, speciesType, restrictSearch, rowLimit, bOnlyUser);
	}

	@Override
	public cbit.vcell.model.ReactionDescription[] getUserReactionDescriptions(ReactionQuerySpec spec) throws DataAccessException {
		return dbServerProxy.getUserReactionDescriptions(spec);
	}

	@Override
	public cbit.vcell.model.ReactionStepInfo[] getReactionStepInfos(KeyValue[] reactionStepKeys) throws DataAccessException {
		return dbServerProxy.getReactionStepInfos(reactionStepKeys);
	}

	@Override
	public String getReactionStepAsModel(KeyValue reactionStepKey) throws DataAccessException {
		return dbServerProxy.getReactionStepAsModel(reactionStepKey);
	}
}

/** The test-suite operations without a v2 endpoint (RPC), and the v1 summary reads the facade answers with after a v2 write. */
private class LegacyDocumentCalls implements DocumentFamiliesV2Facade.Legacy {
	@Override
	public cbit.vcell.numericstest.TestSuiteOPResults doTestSuiteOP(cbit.vcell.numericstest.TestSuiteOP op) throws DataAccessException {
		return rpcDoTestSuiteOP(op);
	}

	@Override
	public VersionInfo readSummary(VersionableType type, KeyValue key) throws DataAccessException {
		if (VersionableType.BioModelMetaData.equals(type)) {
			return getBioModelInfo(key);
		} else if (VersionableType.MathModelMetaData.equals(type)) {
			return getMathModelInfo(key);
		} else if (VersionableType.Geometry.equals(type)) {
			return getGeometryInfo(key);
		} else if (VersionableType.VCImage.equals(type)) {
			return getVCImageInfo(key);
		}
		throw new IllegalArgumentException("no summary for " + type);
	}
}

/** The RFC 9457 problem in an /api/v2 error response, or null if the body is not one. */
private static org.vcell.api.dto.problem.Problem problemOf(ApiException e) {
	try {
		return e.getResponseBody() == null ? null
				: new CustomObjectMapper().readValue(e.getResponseBody(), org.vcell.api.dto.problem.Problem.class);
	} catch (IOException | RuntimeException parseFailure) {
		return null;
	}
}
}
