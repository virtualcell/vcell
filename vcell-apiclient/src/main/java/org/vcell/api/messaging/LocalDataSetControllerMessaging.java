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

import cbit.plot.PlotData;
import cbit.rmi.event.ExportEvent;
import cbit.vcell.export.server.ExportSpecs;
import cbit.vcell.export.server.ExportEnums;
import cbit.vcell.export.server.N5Specs;
import cbit.vcell.field.io.FieldData;
import cbit.vcell.field.io.FieldDataSpec;
import cbit.vcell.message.server.bootstrap.client.RemoteProxyException;
import cbit.vcell.client.server.SignInRequiredException;
import cbit.vcell.server.DataSetController;
import cbit.vcell.simdata.*;
import cbit.vcell.solvers.CartesianMesh;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.api.client.ExceptionHandler;
import org.vcell.api.client.VCellApiClient;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.model.FieldDataSavedResults;
import org.vcell.restclient.model.FieldDataShape;
import org.vcell.restclient.utils.DtoModelTransforms;
import org.vcell.solver.nfsim.NFSimMolecularConfigurations;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.*;
import org.vcell.vis.io.VtuFileContainer;
import org.vcell.vis.io.VtuVarInfo;

/**
 * The desktop's {@code DataSetController}: simulation results and field data over {@code /api/v1} and {@code /api/v2}
 * only, with no RPC (plan D-26). What has no v1 or v2 endpoint is refused ({@link #notAvailable}).
 */
public class LocalDataSetControllerMessaging implements DataSetController {
    private static Logger lg = LogManager.getLogger(LocalDataSetControllerMessaging.class);
	private final VCellApiClient vCellApiClient;
	/**
	 * The results reads over /api/v2/data (docs/api-v2-field-values-mesh-design.md §6.1 and its sequels): metadata,
	 * meshes, field values, particles, the 3D viewer's data, non-spatial results, time series and line scans.
	 */
	private final SimulationDataV2Facade dataV2;
	/** D17 over /api/v2/data/exports (v1 for N5). */
	private final ExportsV2Facade exportsV2;

	/** D18 doDataOperation (post-processing results) over /api/v2; docs/api-v2-exports-postprocessing-design.md §6. */
	private final PostProcessingV2Facade postProcessingV2;

/**
 * The data set controller of a connection, over its client.
 */
public LocalDataSetControllerMessaging (VCellApiClient vCellApiClient) {
	this.vCellApiClient = vCellApiClient;
	this.dataV2 = new SimulationDataV2Facade(SimulationDataClient.of(vCellApiClient));
	this.postProcessingV2 = new PostProcessingV2Facade(SimulationDataClient.of(vCellApiClient));
	this.exportsV2 = new ExportsV2Facade(SimulationDataClient.of(vCellApiClient), dataV2::exportFunctions);
}

/** The session's exports over v2: its AsynchMessageManager follows them, and the download goes through it. */
public ExportsV2Facade exportsV2() {
	return exportsV2;
}

/**
 * Where the facades deliver a background job's events (the session's AsynchMessageManager): the time-series facade's
 * progress, and a post-processing time series' completion.
 */
public void setDataJobEvents(java.util.function.Consumer<cbit.rmi.event.DataJobEvent> sink) {
	dataV2.setDataJobEvents(sink);
	postProcessingV2.setDataJobEvents(sink);
}

/**
 * What the desktop is told for a {@code DataSetController} method with no v1 or v2 endpoint. No desktop code calls one;
 * each went to RPC before D-26.
 */
static DataAccessException notAvailable(String method) {
	return new DataAccessException(method + " is not available from the VCell server in this version of VCell.");
}


public void deleteFieldData(KeyValue externalDataIdentifierKey) {
	try{
		vCellApiClient.getFieldDataApi().delete(externalDataIdentifierKey.toString());
	} catch (ApiException e){
		lg.error(e);
		throw new RuntimeException(e);
	}
}

public ExternalDataIdentifier saveFieldData(FieldData fieldData) throws DataAccessException {
    FieldDataSavedResults results = null;
    try {
        results = vCellApiClient.getFieldDataApi().save(
                DtoModelTransforms.fieldDataToDTO(fieldData)
        );
    } catch (ApiException e) {
		ExceptionHandler.onlyDataAccessOrPermissionException(e);
    }
    return new ExternalDataIdentifier(new KeyValue(results.getFieldDataKey()), new User(vCellApiClient.getCachedVCellUserName(), null), results.getFieldDataName());
}

public cbit.vcell.field.io.FieldDataShape getFieldDataShape(KeyValue externalDataIdentifierKey) throws DataAccessException {
    FieldDataShape shape = null;
    try {
        shape = vCellApiClient.getFieldDataApi().getShapeFromID(externalDataIdentifierKey.toString());
    } catch (ApiException e) {
        ExceptionHandler.onlyDataAccessOrPermissionException(e);
    }
    return DtoModelTransforms.DTOToFieldDataShape(shape);
}

public ExternalDataIdentifier analyzeAndCreateFieldData(FieldDataSpec fieldDataSpec) throws DataAccessException {
    FieldDataSavedResults savedResults = null;
    try {
        savedResults = vCellApiClient.getFieldDataApi().advancedCreate(fieldDataSpec.file, fieldDataSpec.fileName,
                DtoModelTransforms.extentToDTO(fieldDataSpec.extent), DtoModelTransforms.iSizeToDTO(fieldDataSpec.iSize), fieldDataSpec.channelNames, fieldDataSpec.times, fieldDataSpec.annotation,
                DtoModelTransforms.originToDTO(fieldDataSpec.origin));
    } catch (ApiException e) {
        ExceptionHandler.onlyDataAccessOrPermissionException(e);
    }
    return new ExternalDataIdentifier(new KeyValue(savedResults.getFieldDataKey()), fieldDataSpec.owner, savedResults.getFieldDataName());
}


/**
 * This method was created by a SmartGuide.
 * @return java.lang.String[]
 * @throws RemoteProxyException
 */
public DataIdentifier[] getDataIdentifiers(OutputContext outputContext,VCDataIdentifier vcdID) throws DataAccessException, RemoteProxyException {
	if (lg.isTraceEnabled()) lg.trace("LocalDataSetControllerMessaging.getDataIdentifiers(vcdID=" + vcdID + ")");
	try {
		return dataV2.getDataIdentifiers(outputContext,vcdID);
	} catch (DataAccessException e){
		lg.error(e.getMessage(),e);
		throw e;
	} catch (SignInRequiredException e){
		throw e; // not signed in: refused before any request, with what signing in allows
	} catch (Throwable e){
		lg.error(e.getMessage(),e);
		throw new RuntimeException(e.getMessage());
	}
}

/**
 * This method was created by a SmartGuide.
 * @return double[]
 * @throws RemoteProxyException 
 */
public double[] getDataSetTimes(VCDataIdentifier vcdID) throws DataAccessException, RemoteProxyException {
	if (lg.isTraceEnabled()) lg.trace("LocalDataSetControllerMessaging.getDataSetTimes(vcdID=" + vcdID + ")");
	try {
		return dataV2.getDataSetTimes(vcdID);
	} catch (DataAccessException e){
		lg.error(e.getMessage(),e);
		throw e;
	} catch (SignInRequiredException e){
		throw e; // not signed in: refused before any request, with what signing in allows
	} catch (Throwable e){
		lg.error(e.getMessage(),e);
		throw new RuntimeException(e.getMessage());
	}
}


/**
 * Insert the method's description here.
 * Creation date: (2/26/2004 1:05:01 PM)
 * @exception org.vcell.util.DataAccessException The exception description.
 * @exception RemoteProxyException The exception description.
 */

public cbit.vcell.solver.AnnotatedFunction[] getFunctions(OutputContext outputContext,org.vcell.util.document.VCDataIdentifier vcdataID) throws org.vcell.util.DataAccessException, RemoteProxyException {
	if (lg.isTraceEnabled()) lg.trace("LocalDataSetControllerMessaging.getFunctions(vcdataID=" + vcdataID + ")");
	try {
		return dataV2.getFunctions(outputContext,vcdataID);
	} catch (DataAccessException e){
		lg.error(e.getMessage(),e);
		throw e;
	} catch (SignInRequiredException e){
		throw e; // not signed in: refused before any request, with what signing in allows
	} catch (Throwable e){
		lg.error(e.getMessage(),e);
		throw new RuntimeException(e.getMessage());
	}
}


/**
 * This method was created by a SmartGuide.
 * @return cbit.plot.PlotData
 * @param varName java.lang.String
 * @param spatialSelection cbit.vcell.simdata.gui.SpatialSelection
 * @throws RemoteProxyException 
 */
public PlotData getLineScan(OutputContext outputContext,VCDataIdentifier vcdID, String varName, double time, SpatialSelection spatialSelection) throws DataAccessException, RemoteProxyException {
	if (lg.isTraceEnabled()) lg.trace("LocalDataSetControllerMessaging.getLineScan(vcdID=" + vcdID + ", " + varName + ", " + time + ", at " + spatialSelection+")");
	try {
		return dataV2.getLineScan(outputContext,vcdID, varName, time, spatialSelection);
	} catch (DataAccessException e){
		lg.error(e.getMessage(),e);
		throw e;
	} catch (SignInRequiredException e){
		throw e; // not signed in: refused before any request, with what signing in allows
	} catch (org.vcell.util.UserCancelException e){
		throw e; // cancelled by the user (between or during v2 requests): a cancel, not an error
	} catch (Throwable e){
		lg.error(e.getMessage(),e);
		throw new RuntimeException(e.getMessage());
	}
}


/**
 * This method was created by a SmartGuide.
 * @return int[]
 * @throws RemoteProxyException 
 */
public CartesianMesh getMesh(VCDataIdentifier vcdID) throws DataAccessException, RemoteProxyException {
	if (lg.isTraceEnabled()) lg.trace("LocalDataSetControllerMessaging.getMesh(vcdID=" + vcdID + ")");
	try {
		return dataV2.getMesh(vcdID);
	} catch (DataAccessException e){
		lg.error(e.getMessage(),e);
		throw e;
	} catch (SignInRequiredException e){
		throw e; // not signed in: refused before any request, with what signing in allows
	} catch (Throwable e){
		lg.error(e.getMessage(),e);
		throw new RuntimeException(e.getMessage());
	}
}


/**
 * Insert the method's description here.
 * Creation date: (1/14/00 11:20:51 AM)
 * @return cbit.vcell.export.data.ODESimData
 * @exception org.vcell.util.DataAccessException The exception description.
 * @exception RemoteProxyException The exception description.
 */
public cbit.vcell.solver.ode.ODESimData getODEData(VCDataIdentifier vcdID) throws DataAccessException, RemoteProxyException {
	if (lg.isTraceEnabled()) lg.trace("LocalDataSetControllerMessaging.getODEData(vcdID=" + vcdID + ")");
	try {
		return dataV2.getODEData(vcdID);
	} catch (DataAccessException e){
		lg.error(e.getMessage(),e);
		throw e;
	} catch (SignInRequiredException e){
		throw e; // not signed in: refused before any request, with what signing in allows
	} catch (Throwable e){
		lg.error(e.getMessage(),e);
		throw new RuntimeException(e.getMessage());
	}
}

	@Override
	public LangevinBatchResultSet getLangevinBatchResultSet(VCDataIdentifier vcdataID) throws DataAccessException, RemoteProxyException {
		if (lg.isTraceEnabled()) lg.trace("LocalDataSetControllerMessaging.getLangevinBatchResultSet(vcdID=" + vcdataID + ")");
		try {
			return dataV2.getLangevinBatchResultSet(vcdataID);
		} catch (DataAccessException e){
			lg.error(e.getMessage(),e);
			throw e;
		} catch (SignInRequiredException e){
			throw e; // not signed in: refused before any request, with what signing in allows
		} catch (Throwable e){
			lg.error(e.getMessage(),e);
			throw new RuntimeException(e.getMessage());
		}
	}

	@Override
	public cbit.vcell.simdata.SpringSaladTrajectory getLangevinTrajectory(VCDataIdentifier vcdataID) throws DataAccessException, RemoteProxyException {
		if (lg.isTraceEnabled()) lg.trace("LocalDataSetControllerMessaging.getLangevinTrajectory(vcdID=" + vcdataID + ")");
		try {
			return dataV2.getLangevinTrajectory(vcdataID);
		} catch (DataAccessException e){
			lg.error(e.getMessage(),e);
			throw e;
		} catch (SignInRequiredException e){
			throw e; // not signed in: refused before any request, with what signing in allows
		} catch (Throwable e){
			lg.error(e.getMessage(),e);
			throw new RuntimeException(e.getMessage());
		}
	}

	@Override
	public byte[] getFenicsBundleFile(VCDataIdentifier vcdataID, String relativePath) throws DataAccessException, RemoteProxyException {
		if (lg.isTraceEnabled()) lg.trace("LocalDataSetControllerMessaging.getFenicsBundleFile(vcdID=" + vcdataID + ", path=" + relativePath + ")");
		try {
			return dataV2.getFenicsBundleFile(vcdataID, relativePath);
		} catch (DataAccessException e){
			lg.error(e.getMessage(),e);
			throw e;
		} catch (Throwable e){
			lg.error(e.getMessage(),e);
			throw new RuntimeException(e.getMessage());
		}
	}

	@Override
	public org.vcell.solver.fenics.FenicsLocatedSamples getFenicsBundleLocatedSamples(VCDataIdentifier vcdataID, String meshPath, String coordsPath, String[] arrayPaths, double[] points, boolean snap, int[] rows) throws DataAccessException, RemoteProxyException {
		if (lg.isTraceEnabled()) lg.trace("LocalDataSetControllerMessaging.getFenicsBundleLocatedSamples(vcdID=" + vcdataID + ", " + arrayPaths.length + " arrays, " + points.length / 3 + " points, " + rows.length + " rows)");
		try {
			return dataV2.getFenicsBundleLocatedSamples(vcdataID, meshPath, coordsPath, arrayPaths, points, snap, rows);
		} catch (DataAccessException e){
			// not logged as an error: an older data server answers "No such method", and the caller falls back
			throw e;
		} catch (Throwable e){
			throw new RuntimeException(e.getMessage(), e);
		}
	}

	@Override
	public org.vcell.solver.fenics.FenicsSamples getFenicsBundleSamples(VCDataIdentifier vcdataID, String[] arrayPaths, int[] indices, int[] rows) throws DataAccessException, RemoteProxyException {
		if (lg.isTraceEnabled()) lg.trace("LocalDataSetControllerMessaging.getFenicsBundleSamples(vcdID=" + vcdataID + ", " + arrayPaths.length + " arrays, " + indices.length + " indices, " + rows.length + " rows)");
		try {
			return dataV2.getFenicsBundleSamples(vcdataID, arrayPaths, indices, rows);
		} catch (DataAccessException e){
			// not logged as an error: an older data server answers "No such method", and the caller falls back
			throw e;
		} catch (Throwable e){
			throw new RuntimeException(e.getMessage(), e);
		}
	}

	@Override
	public byte[][] getFenicsBundleFiles(VCDataIdentifier vcdataID, String[] relativePaths) throws DataAccessException, RemoteProxyException {
		if (lg.isTraceEnabled()) lg.trace("LocalDataSetControllerMessaging.getFenicsBundleFiles(vcdID=" + vcdataID + ", " + relativePaths.length + " paths)");
		try {
			return dataV2.getFenicsBundleFiles(vcdataID, relativePaths);
		} catch (DataAccessException e){
			// not logged as an error: an older data server answers "No such method", and the caller falls back
			throw e;
		} catch (Throwable e){
			throw new RuntimeException(e.getMessage(), e);
		}
	}


	/**
 * This method was created by a SmartGuide.
 * @return double[]
 * @param time double
 * @throws RemoteProxyException 
 */
public ParticleDataBlock getParticleDataBlock(VCDataIdentifier vcdID, double time) throws DataAccessException, RemoteProxyException {
	if (lg.isTraceEnabled()) lg.trace("LocalDataSetControllerMessaging.getParticleDataBlock(vcdID=" + vcdID + ",time=" + time + ")");
	try {
		return dataV2.getParticleDataBlock(vcdID,time);
	} catch (DataAccessException e){
		lg.error(e.getMessage(),e);
		throw e;
	} catch (SignInRequiredException e){
		throw e; // not signed in: refused before any request, with what signing in allows
	} catch (Throwable e){
		lg.error(e.getMessage(),e);
		throw new RuntimeException(e.getMessage());
	}
}


/**
 * This method was created by a SmartGuide.
 * @return boolean
 * @throws RemoteProxyException 
 */
public boolean getParticleDataExists(VCDataIdentifier vcdID) throws DataAccessException, RemoteProxyException {
	if (lg.isTraceEnabled()) lg.trace("LocalDataSetControllerMessaging.getParticleDataExists(vcdID=" + vcdID + ")");
	try {
		return dataV2.getParticleDataExists(vcdID);
	} catch (DataAccessException e){
		lg.error(e.getMessage(),e);
		throw e;
	} catch (SignInRequiredException e){
		throw e; // not signed in: refused before any request, with what signing in allows
	} catch (Throwable e){
		lg.error(e.getMessage(),e);
		throw new RuntimeException(e.getMessage());
	}
}


/**
 * This method was created by a SmartGuide.
 * @return double[]
 * @param varName java.lang.String
 * @param time double
 * @throws RemoteProxyException 
 */
public SimDataBlock getSimDataBlock(OutputContext outputContext,VCDataIdentifier vcdID, String varName, double time) throws DataAccessException, RemoteProxyException {
	if (lg.isTraceEnabled()) lg.trace("LocalDataSetControllerMessaging.getSimDataBlock(vcdID=" + vcdID + ", varName=" + varName + ", time=" + time + ")");
	try {
		return dataV2.getSimDataBlock(outputContext,vcdID,varName,time);
	} catch (DataAccessException e){
		lg.error(e.getMessage(),e);
		throw e;
	} catch (SignInRequiredException e){
		throw e; // not signed in: refused before any request, with what signing in allows
	} catch (Throwable e){
		lg.error(e.getMessage(),e);
		throw new RuntimeException(e.getMessage());
	}
}


/**
 * This method was created by a SmartGuide.
 * @return double[]
 * @throws RemoteProxyException
 */
public org.vcell.util.document.TimeSeriesJobResults getTimeSeriesValues(OutputContext outputContext,VCDataIdentifier vcdID,org.vcell.util.document.TimeSeriesJobSpec timeSeriesJobSpec) throws DataAccessException, RemoteProxyException {
	if (lg.isTraceEnabled()) lg.trace("LocalDataSetControllerMessaging.getTimeSeriesValues(vcdID=" + vcdID + ", " + timeSeriesJobSpec + ")");
	try {
		return dataV2.getTimeSeriesValues(outputContext,vcdID,timeSeriesJobSpec);
	} catch (DataAccessException e){
		lg.error(e.getMessage(),e);
		throw e;
	} catch (SignInRequiredException e){
		throw e; // not signed in: refused before any request, with what signing in allows
	} catch (org.vcell.util.UserCancelException e){
		throw e; // cancelled by the user (between or during v2 requests): a cancel, not an error
	} catch (Throwable e){
		lg.error(e.getMessage(),e);
		throw new RuntimeException(e.getMessage());
	}
}


/**
 * This method was created in VisualAge.
 * @exception org.vcell.util.DataAccessException The exception description.
 * @throws RemoteProxyException 
 */
public ExportEvent makeRemoteFile(OutputContext outputContext,ExportSpecs exportSpecs) throws DataAccessException, RemoteProxyException {
	if (lg.isTraceEnabled()) lg.trace("LocalDataSetControllerMessaging.makeRemoteFile(vcdID=" + exportSpecs.getVCDataIdentifier() + ")");
	if (exportsV2.handles(exportSpecs)) {
		return exportsV2.makeRemoteFile(outputContext, exportSpecs);
	}
	if (exportSpecs.getFormatSpecificSpecs() instanceof N5Specs){
		// N5 export is handled by the N5ExportService
		try {
			long jobID = vCellApiClient.getExportApi().exportN5(DtoModelTransforms.n5ExportRequestFromExportSpecs(exportSpecs));
            return new ExportEvent(this, jobID, null, exportSpecs.getVCDataIdentifier(), ExportEnums.ExportProgressType.EXPORT_START, exportSpecs.getFormat().name(), "", 0.0);
		}  catch (ApiException e) {
			ExceptionHandler.onlyDataAccessOrPermissionException(e);
			throw new RuntimeException("Error should not reach here: " + e.getMessage(), e);
		}
	} else {
		// no v2 or v1 path: data that is not a simulation's results (no desktop code exports one remotely)
		throw new DataAccessException("This export is not available: VCell exports the results of a simulation only ("
				+ (exportSpecs.getVCDataIdentifier() == null ? "no data" : exportSpecs.getVCDataIdentifier().getClass().getSimpleName())
				+ ", " + exportSpecs.getFormat() + ").");
	}
}



public DataOperationResults doDataOperation(DataOperation dataOperation) throws DataAccessException, RemoteProxyException {
	if (lg.isTraceEnabled()) lg.trace("LocalDataSetControllerMessaging.doDataOperation(...)");
	try {
		return postProcessingV2.doDataOperation(dataOperation);
	} catch (DataAccessException e){
		lg.error(e.getMessage(),e);
		throw e;
	} catch (SignInRequiredException e){
		throw e; // not signed in: refused before any request, with what signing in allows
	} catch (Throwable e){
		lg.error(e.getMessage(),e);
		throw new RuntimeException(e.getMessage());
	}
}


@Override
public DataSetMetadata getDataSetMetadata(VCDataIdentifier vcdataID) throws DataAccessException, RemoteProxyException {
	throw notAvailable("getDataSetMetadata");   // D19/D20: no v2 endpoint and no desktop caller
}



@Override
public DataSetTimeSeries getDataSetTimeSeries(VCDataIdentifier vcdataID, String[] variableNames) throws DataAccessException, RemoteProxyException {
	throw notAvailable("getDataSetTimeSeries");   // D19/D20: no v2 endpoint and no desktop caller
}

@Override
public VtuFileContainer getEmptyVtuMeshFiles(VCDataIdentifier vcdataID, int timeIndex)	throws DataAccessException, RemoteProxyException {
	if (lg.isTraceEnabled()) lg.trace("LocalDataSetControllerMessaging.getEmptyVtuMeshFiles(vcdataID=" + vcdataID + ")");
	try {
		return dataV2.getEmptyVtuMeshFiles(vcdataID, timeIndex);
	} catch (DataAccessException e){
		lg.error(e.getMessage(),e);
		throw e;
	} catch (SignInRequiredException e){
		throw e; // not signed in: refused before any request, with what signing in allows
	} catch (Throwable e){
		lg.error(e.getMessage(),e);
		throw new RuntimeException(e.getMessage());
	}
}


@Override
public double[] getVtuMeshData(OutputContext outputContext, VCDataIdentifier vcdataID, VtuVarInfo var, double time)	throws DataAccessException, RemoteProxyException {
	if (lg.isTraceEnabled()) lg.trace("LocalDataSetControllerMessaging.getVtuMeshData(vcdataID=" + vcdataID + ", var=" + var.name + ", time=" + time + ")");
	try {
		return dataV2.getVtuMeshData(outputContext, vcdataID, var, time);
	} catch (DataAccessException e){
		lg.error(e.getMessage(),e);
		throw e;
	} catch (SignInRequiredException e){
		throw e; // not signed in: refused before any request, with what signing in allows
	} catch (Throwable e){
		lg.error(e.getMessage(),e);
		throw new RuntimeException(e.getMessage());
	}
}



@Override
public VtuVarInfo[] getVtuVarInfos(OutputContext outputContext, VCDataIdentifier vcdataID) throws DataAccessException, RemoteProxyException {
	if (lg.isTraceEnabled()) lg.trace("LocalDataSetControllerMessaging.getVtuMeshFiles(vcdataID=" + vcdataID + ")");
	try {
		return dataV2.getVtuVarInfos(outputContext, vcdataID);
	} catch (DataAccessException e){
		lg.error(e.getMessage(),e);
		throw e;
	} catch (SignInRequiredException e){
		throw e; // not signed in: refused before any request, with what signing in allows
	} catch (Throwable e){
		lg.error(e.getMessage(),e);
		throw new RuntimeException(e.getMessage());
	}
}



@Override
public double[] getVtuTimes(VCDataIdentifier vcdataID) throws RemoteProxyException, DataAccessException {
	if (lg.isTraceEnabled()) lg.trace("LocalDataSetControllerMessaging.getVtuTimes(vcdataID=" + vcdataID + ")");
	try {
		return dataV2.getVtuTimes(vcdataID);
	} catch (DataAccessException e){
		lg.error(e.getMessage(),e);
		throw e;
	} catch (SignInRequiredException e){
		throw e; // not signed in: refused before any request, with what signing in allows
	} catch (Throwable e){
		lg.error(e.getMessage(),e);
		throw new RuntimeException(e.getMessage());
	}
}

@Override
public NFSimMolecularConfigurations getNFSimMolecularConfigurations(VCDataIdentifier vcdataID) throws RemoteProxyException, DataAccessException {
	if (lg.isTraceEnabled()) lg.trace("LocalDataSetControllerMessaging.getNFSimMolecularConfigurations(vcdataID=" + vcdataID + ")");
	try {
		return dataV2.getNFSimMolecularConfigurations(vcdataID);
	} catch (DataAccessException e){
		lg.error(e.getMessage(),e);
		throw e;
	} catch (SignInRequiredException e){
		throw e; // not signed in: refused before any request, with what signing in allows
	} catch (Throwable e){
		lg.error(e.getMessage(),e);
		throw new RuntimeException(e.getMessage());
	}
}

}
