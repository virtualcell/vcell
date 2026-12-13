/*
 * Copyright (C) 1999-2011 University of Connecticut Health Center
 *
 * Licensed under the MIT License (the "License").
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at:
 *
 *  http://www.opensource.org/licenses/mit-license.php
 */

package cbit.vcell.simdata;

import cbit.image.VCImage;
import cbit.image.VCImageUncompressed;
import cbit.vcell.field.FieldFunctionArguments;
import cbit.vcell.geometry.RegionImage;
import cbit.vcell.math.*;
import cbit.vcell.math.Variable.Domain;
import cbit.vcell.messaging.server.SimulationTask;
import cbit.vcell.mongodb.VCMongoMessage;
import cbit.vcell.parser.Expression;
import cbit.vcell.parser.ExpressionException;
import cbit.vcell.parser.SymbolTableEntry;
import cbit.vcell.simdata.DataOperation.DataProcessingOutputDataValuesOP;
import cbit.vcell.simdata.DataOperation.DataProcessingOutputDataValuesOP.DataIndexHelper;
import cbit.vcell.simdata.DataOperation.DataProcessingOutputDataValuesOP.TimePointHelper;
import cbit.vcell.simdata.DataOperation.DataProcessingOutputInfoOP;
import cbit.vcell.simdata.DataOperationResults.DataProcessingOutputDataValues;
import cbit.vcell.simdata.DataOperationResults.DataProcessingOutputInfo;
import cbit.vcell.solver.*;
import cbit.vcell.solver.ode.ODESimData;
import cbit.vcell.solvers.CartesianMesh;
import cbit.vcell.solvers.CartesianMeshChombo;
import cbit.vcell.solvers.CartesianMeshChombo.FeaturePhaseVol;
import cbit.vcell.solvers.CartesianMeshMovingBoundary;
import cbit.vcell.solvers.FunctionFileGenerator;
import cbit.vcell.xml.XmlHelper;
import cbit.vcell.xml.XmlParseException;
import org.apache.commons.compress.archivers.zip.ZipFile;
import org.apache.commons.io.FilenameUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.util.*;
import org.vcell.util.document.*;
import org.vcell.vis.io.ChomboFiles;
import org.vcell.vis.io.ComsolSimFiles;
import org.vcell.vis.io.MovingBoundarySimFiles;
import org.vcell.vis.io.VCellSimFiles;

import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.zip.ZipEntry;


public class SimulationData extends VCData {
	public enum SolverDataType
	{
		MBSData,
		COMSOL
	}

	/**
	 * Finds a simulation's files: on primary storage, or else on secondary (archive) storage.
	 */
	public static class SimDataFileLocator{
		private File userDirectory;
		private VCDataIdentifier ahvcDataId;
		private KeyValue simulationKey;
		private int jobIndex = 0;
		boolean bNonSpatial = false;
		private SolverDataType solverDataType = null;

		public SimDataFileLocator(VCDataIdentifier argVCDataID, File primaryUserDir, File secondaryUserDir) throws FileNotFoundException{
			if(primaryUserDir == null || !primaryUserDir.exists() || !primaryUserDir.isDirectory()){
				throw new FileNotFoundException("PrimaryUserDir required and it must exist and be a directory");
			}
			// secondaryUserDir is not checked here: it is on slower archive storage and is only
			// consulted below when the log file is not on primary (see DataSetControllerImpl.getSecondaryUserDir).
			String logFileName = null;
			String logFileNameOldStyle = null;
			if(argVCDataID instanceof VCSimulationDataIdentifier){
				simulationKey = ((VCSimulationDataIdentifier)argVCDataID).getSimulationKey();
				jobIndex = ((VCSimulationDataIdentifier)argVCDataID).getJobIndex();
				logFileName = createCanonicalSimLogFileName(simulationKey, jobIndex, false);
				logFileNameOldStyle = createCanonicalSimLogFileName(simulationKey, 0, true);
			}else if(argVCDataID instanceof VCSimulationDataIdentifierOldStyle){
				simulationKey = ((VCSimulationDataIdentifierOldStyle)argVCDataID).getSimulationKey();
				logFileName = createCanonicalSimLogFileName(simulationKey, 0, false);
				logFileNameOldStyle = createCanonicalSimLogFileName(simulationKey, 0, true);
			}else if(argVCDataID instanceof ExternalDataIdentifier){
				simulationKey = ((ExternalDataIdentifier)argVCDataID).getKey();
				logFileName = createCanonicalSimLogFileName(simulationKey, 0, false);
				logFileNameOldStyle = createCanonicalSimLogFileName(((ExternalDataIdentifier)argVCDataID).getKey(), 0, true);
			}else{
				throw new IllegalArgumentException("SimDataFileLocator unexpected VCDataIdentifier type "+argVCDataID.getClass().getName());
			}
			boolean bNotFound = false;
			if(new File(primaryUserDir,logFileName).exists()){
				this.userDirectory = primaryUserDir;
				this.ahvcDataId = argVCDataID;
			}else if(new File(primaryUserDir,logFileNameOldStyle).exists()){
				this.userDirectory = primaryUserDir;
				this.ahvcDataId = convertVCDataIDToOldStyle(argVCDataID);
			}else if(secondaryUserDir != null && new File(secondaryUserDir,logFileName).exists()){
				this.userDirectory = secondaryUserDir;
				this.ahvcDataId = argVCDataID;
			}else if(secondaryUserDir != null && new File(secondaryUserDir,logFileNameOldStyle).exists()){
				this.userDirectory = secondaryUserDir;
				this.ahvcDataId = convertVCDataIDToOldStyle(argVCDataID);
			}else{
				bNotFound = true;
			}
			if(bNotFound){
				throw new FileNotFoundException(
					"simulation data for [" + argVCDataID + "] newStyle="+logFileName+" oldStyle="+logFileNameOldStyle+" not exist in primary " + primaryUserDir + " dir or secondary " + secondaryUserDir+" dir.");
			}else{
				FileInputStream fis = null;
				try{
					File logfile = getLogFile();
					fis = new FileInputStream(logfile);
					String log3Bytes = new String(new char[] {(char)fis.read(),(char)fis.read(),(char)fis.read()});
					if(log3Bytes.equals("IDA") || log3Bytes.equals("ODE") || log3Bytes.equals("NFS")){
						bNonSpatial = true;
					}
					else if (SolverDataType.MBSData.name().startsWith(log3Bytes))
					{
						solverDataType = SolverDataType.MBSData;
					}
					else if (SolverDataType.COMSOL.name().startsWith(log3Bytes))
					{
						solverDataType = SolverDataType.COMSOL;
					}
				}catch(Exception e){
					lg.error(e.getMessage(), e);
				}finally{
					if(fis != null){try{fis.close();}catch(Exception e){lg.error(e.getMessage(), e);}}
				}
			}

		}
		public boolean isNonSpatial(){
			return bNonSpatial;
		}
		private static VCDataIdentifier convertVCDataIDToOldStyle(VCDataIdentifier argVCDataID){
			if(argVCDataID instanceof VCSimulationDataIdentifier){
				return VCSimulationDataIdentifierOldStyle.createVCSimulationDataIdentifierOldStyle((VCSimulationDataIdentifier)argVCDataID);
			}else if(argVCDataID instanceof VCSimulationDataIdentifierOldStyle){
				return argVCDataID;
			}else{
				throw new IllegalArgumentException("Convert unexpected VCDataIdentifier type "+argVCDataID.getClass().getName());
			}
		}

		public VCDataIdentifier getVCDataiDataIdentifier(){
			return ahvcDataId;
		}
		private int getJobIndex(){
			return jobIndex;
		}
		private KeyValue getsimulationKey(){
			return simulationKey;
		}
		public File getFunctionsFile(boolean bFirst){
			return getFile(SimulationData.createCanonicalFunctionsFileName(getsimulationKey(),(bFirst?0:getJobIndex()), isOldStyle()));
		}
		public File getLogFile(){
			return getFile(SimulationData.createCanonicalSimLogFileName(getsimulationKey(),getJobIndex(), isOldStyle()));
		}
		public File getSmoldynOutputFile(int timeIndex){
			return getFile(SimulationData.createCanonicalSmoldynOutputFileName(((VCSimulationDataIdentifier)getVCDataiDataIdentifier()).getSimulationKey(), ((VCSimulationDataIdentifier)getVCDataiDataIdentifier()).getJobIndex(), timeIndex));
		}
		public File getMeshMetricsFile(){
			return getFile(SimulationData.createCanonicalMeshMetricsFileName(getsimulationKey(),getJobIndex(), isOldStyle()));
		}
		public File getMovingBoundaryOutputFile(){
			return getFile(SimulationData.createCanonicalMovingBoundaryOutputFileName(getsimulationKey(),getJobIndex(), isOldStyle()));
		}
		public File getComsolOutputFile(){
			return getFile(SimulationData.createCanonicalComsolOutputFileName(getsimulationKey(),getJobIndex(), isOldStyle()));
		}
		public File getSubdomainFile(){
			return getFile(SimulationData.createCanonicalSubdomainFileName(getsimulationKey(),getJobIndex(), isOldStyle()));
		}
		// TODO: here
		public File getNFSimOutputFile() {
			String simOutputFile = createCanonicalNFSimOutputFileName(getsimulationKey(), getJobIndex());
			return getFile(simOutputFile);
		}
		public File getMeshFile(boolean bHDF5){
			String meshFileName = SimulationData.createCanonicalMeshFileName(getsimulationKey(),getJobIndex(), isOldStyle())+(bHDF5?".hdf5":"");
			if (solverDataType == SolverDataType.MBSData)
			{
				meshFileName = createSimIDWithJobIndex(getsimulationKey(), getJobIndex(), isOldStyle()) + ".h5";
			}else if (solverDataType == SolverDataType.COMSOL){
				meshFileName = createSimIDWithJobIndex(getsimulationKey(), getJobIndex(), isOldStyle()) + ".comsoldat";
			}
			if(isNonSpatial()){
				return getLocalFilePath(meshFileName);
			}
			return getFile(meshFileName);
		}
		public File getZipFile(boolean bHDF5,Integer zipIndex){
			String zipFileName = SimulationData.createCanonicalSimZipFileName(getsimulationKey(),zipIndex,getJobIndex(), isOldStyle(),bHDF5);
			if(isNonSpatial() || (zipIndex == null && !isOldStyle()) || (zipIndex != null && isOldStyle())){
				return getLocalFilePath(zipFileName);
			}
			return getFile(zipFileName);
		}
		public File getPostProcessFile(){
			return getFile(SimulationData.createCanonicalPostProcessFileName(getVCDataiDataIdentifier()));
		}
		public File getFieldDataFile(SimResampleInfoProvider simResampleInfoProvider,FieldFunctionArguments fieldFunctionArguments) throws ExpressionException {
			return getFile(SimulationData.createCanonicalResampleFileName(simResampleInfoProvider,fieldFunctionArguments));
		}
		public File getFile(String fileName){
			return getLocalFilePath(fileName);
		}
		public File getLocalFilePath(String fileName){
			return new File(userDirectory,fileName);
		}
		private boolean isOldStyle(){
			return getVCDataiDataIdentifier() instanceof VCSimulationDataIdentifierOldStyle;
		}
		public File getSimTaskXMLFile() {
			return getFile(SimulationData.createCanonicalSimTaskXMLFilePathName(getsimulationKey(),getJobIndex(), isOldStyle()));
		}
	}

	private final static long SizeInBytes = 2000;  // a guess

	SimDataFileLocator fileLocator;
	private VCDataIdentifier vcDataId = null;

	private int chomboFileIterationIndices[] = null;
	private double dataTimes[] = null;
	private String dataFilenames[] = null;
	private String zipFilenames[] = null;
	/**
	 * index times to indexes in {@link #dataFilenames} array
	 */
	private Map<Double,Integer> pdeDataMap = null;
	/**
	 * Smoldyn particle file names
	 */
	private String particleFilenames[] = null;

	private Vector<AnnotatedFunction> annotatedFunctionList = new Vector<AnnotatedFunction>();
	private Vector<DataSetIdentifier> dataSetIdentifierList = new Vector<DataSetIdentifier>();

	private long logFileLastModified = 0;
	private long logFileLength = 0;
	// we check first job functions file for user defined functions in the parameter scan,
	// then append user defined functions
	// this is the file that will be changed when users add functions
	private long meshFileLastModified = 0;

	private CartesianMesh mesh = null;

	private boolean particleDataExists = false;
	private boolean isODEData = false;
	boolean isRulesData = false;

	private boolean bZipFormat2 = false;
	private boolean bZipFormat1 = false;
	private int odeKeepMost = 0;
	private String odeIdentifier = null;


	private static Logger lg = LogManager.getLogger(SimulationData.class);



public SimulationData(VCDataIdentifier argVCDataID, File primaryUserDir, File secondaryUserDir) throws IOException, DataAccessException {
	VCMongoMessage.sendTrace("SimulationData.SimulationData() <<ENTER>>");
	fileLocator = new SimDataFileLocator(argVCDataID, primaryUserDir, secondaryUserDir);
	this.vcDataId = fileLocator.getVCDataiDataIdentifier();
	VCMongoMessage.sendTrace("SimulationData.SimulationData() getting var and function identifiers");
	getVarAndFunctionDataIdentifiers(null);
	VCMongoMessage.sendTrace("SimulationData.SimulationData() <<EXIT>>");
}

private void checkSelfReference(AnnotatedFunction function) throws ExpressionException{
	String[] existingUserDefFunctionSymbols = function.getExpression().getSymbols();
	for (int j = 0; existingUserDefFunctionSymbols != null && j< existingUserDefFunctionSymbols.length; j++) {
		if (existingUserDefFunctionSymbols[j].equals(function.getName())){
			throw new ExpressionException("Error adding function '"+function.getName() + "', cannot refer to self");
		}
	}
}


private synchronized void addFunctionToList(AnnotatedFunction function) throws ExpressionException {
	// throw exception if already in list (with same name and different expression)
	for (int i=0;i<annotatedFunctionList.size();i++){
		if (annotatedFunctionList.elementAt(i).getName().equals(function.getName())){
			throw new RuntimeException("Error adding function '"+function.getName() + "', already defined");
		}
	}
	for (int i = 0; i < dataSetIdentifierList.size(); i++) {
		if (dataSetIdentifierList.elementAt(i).getName().equals(function.getName())){
			throw new RuntimeException("Error adding function '"+function.getName() + "', identifier exists with same name");
		}

	}

	checkSelfReference(function);
	if (!function.isPostProcessFunction()){
		function.getExpression().bindExpression(this);
	}
	addFunctionToListInternal(function);

}

private void addFunctionToListInternal(AnnotatedFunction function){

	DataSetIdentifier dsi = new DataSetIdentifier(function.getName(),function.getFunctionType(), function.getDomain(), true);
	// add the new function to dataSetIndentifierList so that other functions can bind this function
	dataSetIdentifierList.addElement(dsi);
	//Add new func
	annotatedFunctionList.addElement((AnnotatedFunction)function);
}


// synchronized: reads the function and identifier lists that getFunctions rebuilds. The result is bound to private
// copies of the identifiers (PrivateDataSetIdentifiers), so evaluating it never numbers the shared ones.
public synchronized AnnotatedFunction simplifyFunction(AnnotatedFunction function) throws ExpressionException {
	// attempt to bind function and substitute
	AnnotatedFunction simpleFunction = null;
	try {
		simpleFunction = function.deepClone();
		Expression exp = simpleFunction.getExpression();
		exp = SolverUtilities.substituteSizeAndNormalFunctions(exp, function.getFunctionType().getVariableDomain());
		exp.bindExpression(this);
		String[] symbols = exp.getSymbols();
		if (symbols != null) {
			for (int i = 0; i < symbols.length; i ++){
				Expression oldExp = new Expression(symbols[i]);
				Expression newExp = null;
				SymbolTableEntry ste = getEntry(symbols[i]);
				if (ste != null) {
					if (!(ste instanceof DataSetIdentifier)) {
						continue;
					}

					DataSetIdentifier dsi = (DataSetIdentifier)ste;
					if (!dsi.isFunction()) {
						continue;
					}
					for (int j = 0; j < annotatedFunctionList.size(); j ++){
						AnnotatedFunction mathFunction = (AnnotatedFunction)annotatedFunctionList.elementAt(j);
						if (mathFunction.getName().equals(symbols[i])) {
							newExp = mathFunction.getExpression();
							break;
						}
					}
				}
				if (ste == null || newExp == null) {
					throw new RuntimeException("dependencies for function '" + function + "' not found");
				}
				exp.substituteInPlace(oldExp, newExp);
			}
		}
		exp = exp.flatten();
		exp.bindExpression(FunctionEvaluationTestModes.sharedIdentifierBindings ? this : new PrivateDataSetIdentifiers(this));
		simpleFunction.setExpression(exp);
	} catch (Exception ex) {
		throw new ExpressionException(ex.getMessage());
	}
	return simpleFunction;
}


public synchronized long getDataBlockTimeStamp(int dataType, double timepoint) throws DataAccessException {
	switch (dataType) {
		case PDE_DATA:
			try{
			return getPDEDataFile(timepoint).lastModified();
			}catch(DataAccessException e){
				//PostProcess times don't always match exactly
				if(getDataProcessingOutputSourceFileHDF5().exists()){
					return getDataProcessingOutputSourceFileHDF5().lastModified();
				}else{
					throw e;
				}
			}
		case ODE_DATA:
			return getODEDataFile().lastModified();
		case PARTICLE_DATA:
			File particleFile = getParticleDataFile(timepoint);
			if (particleFile!=null){
				return particleFile.lastModified();
			}else{
				throw new DataAccessException("particle data doesn't exist for time = "+timepoint);
			}
		default:
			throw new DataAccessException("Bad datatype requested");
	}
}


private DataSetIdentifier getDataSetIdentifier(String identifier) {
	String varName = Variable.getNameFromCombinedIdentifier(identifier);
	for (int i = 0; i < dataSetIdentifierList.size();i ++){
		DataSetIdentifier dsi = (DataSetIdentifier)dataSetIdentifierList.elementAt(i);
		if (dsi.getName().equals(varName)){
			return dsi;
		}
	}
	return null;
}

public synchronized double[] getDataTimesPostProcess(OutputContext outputContext) throws DataAccessException {
	refreshDataProcessingOutputInfo(outputContext);
	return dataProcessingOutputInfo.getVariableTimePoints();
}



public synchronized double[] getDataTimes() throws DataAccessException {

	if (getIsODEData()){ // this will refresh log file; enough for PDE's (refresh method rebuilds time array)
		// for ODE's we need to rebuild
		try {
			ODESimData odeSimData = null;
			if (odeIdentifier.equals(ODE_DATA_IDENTIFIER)) {
				odeSimData = ODESimData.readODEDataFile(getODEDataFile());
			} else if(odeIdentifier.equals(IDA_DATA_IDENTIFIER))
			{
				odeSimData = ODESimData.readIDADataFile(vcDataId, getODEDataFile(), odeKeepMost, getJobFunctionsFile());
			}
			else if (odeIdentifier.equals(NETCDF_DATA_IDENTIFIER))
			{
				odeSimData = ODESimData.readNCDataFile(vcDataId, getODEDataFile(), getJobFunctionsFile());
			}
			else
			{
				throw new DataAccessException("Unexpected data format:"+odeIdentifier);
			}
			if (odeSimData == null) {
				return null;
			}
			int timeIndex = odeSimData.findColumn("t");
			if (timeIndex < 0){
				timeIndex = 0; // ok, time probably doesn't exist like for a histogram dataset ... just use first index.
				LG.warn("cannot find time ('t') column in ODESimData, assuming first column holds the independent variable (maybe not time)");
			}
			dataTimes = odeSimData.extractColumn(timeIndex);
		}catch (ExpressionException | FileNotFoundException e){
			throw new DataAccessException("error getting dataset times: "+e.getMessage(), e);
		}
	}
	return dataTimes;
}



// synchronized: reads, and for _INSIDE/_OUTSIDE names extends, the identifier list getFunctions rebuilds
public synchronized SymbolTableEntry getEntry(String identifier) {
	SymbolTableEntry entry = null;

	entry = ReservedMathSymbolEntries.getEntry(identifier,false);
	if (entry != null){
		return entry;
	}

	entry = getDataSetIdentifier(identifier);
	if (entry != null){
		return entry;
	}

	// not added to the dataset's identifier list: it would then be listed as a variable of the results (D1, and
	// /api/v2 info) for every later caller (field-values step 7's review)
	return besideMembrane(identifier);
}


/**
 * {@link #getDataSetIdentifier}, and for {@code X_INSIDE} or {@code X_OUTSIDE} of a listed {@code X} an identifier of
 * that name with {@code X}'s type and domain, made for this caller and not added to the list (as {@link #getEntry}
 * makes it): callers name a volume variable's values beside a membrane so (the Chombo time series of a membrane
 * function, {@code DataSetControllerImpl.findFunctionIndexes}), and the list no longer keeps such names (field-values
 * step 7's review: they were listed as variables of the results for every later caller).
 */
private DataSetIdentifier getDataSetIdentifierOrBesideMembrane(String identifier) {
	DataSetIdentifier dsi = getDataSetIdentifier(identifier);
	return dsi != null ? dsi : besideMembrane(identifier);
}

/** For {@code X_INSIDE} or {@code X_OUTSIDE} of a listed {@code X}, an identifier of that name, not listed; else null. */
private DataSetIdentifier besideMembrane(String identifier) {
	if (identifier.endsWith(OutsideVariable.OUTSIDE_VARIABLE_SUFFIX) || identifier.endsWith(InsideVariable.INSIDE_VARIABLE_SUFFIX)){
		DataSetIdentifier dsi = getDataSetIdentifier(identifier.substring(0, identifier.lastIndexOf("_")));
		if (dsi != null) {
			return new DataSetIdentifier(identifier, dsi.getVariableType(), dsi.getDomain(), dsi.isFunction());
		}
	}
	return null;
}


// synchronized: both rebuild the shared function lists (docs/api-v2-field-values-mesh-design.md step 4: concurrent
// v2 reads of one dataset lost functions without it)
public synchronized AnnotatedFunction getFunction(OutputContext outputContext,String identifier) {
	try {
		getFunctionDataIdentifiers(outputContext);
	} catch (Exception ex) {
		lg.error(ex.getMessage(), ex);
	}

	// Get the function from each annotatedFunction in annotatedFunctionList, check if name is same as 'identifier' argument
	for (int i=0;i<annotatedFunctionList.size();i++){
		AnnotatedFunction function = (AnnotatedFunction)annotatedFunctionList.elementAt(i);
		if (function.getName().equals(identifier)){
			return function;
		}
	}
	return null;

}


private void getFunctionDataIdentifiers(OutputContext outputContext) throws DataAccessException, FileNotFoundException, IOException {
	//
	// add function names to VarName list that is returned
	//
	if (dataSetIdentifierList.size() != 0 && !getIsODEData()){

		// remove functions from dataIdentifiers since we are reading functions again
		Iterator<DataSetIdentifier> iter = dataSetIdentifierList.iterator();
		while (iter.hasNext()) {
			DataSetIdentifier dsi = iter.next();
			if (dsi.isFunction()) {
				iter.remove();
			}
		}

		readFunctions(outputContext);
	}
}



public synchronized AnnotatedFunction[] getFunctions(OutputContext outputContext) {
	try {
		getFunctionDataIdentifiers(outputContext);
	} catch (Exception ex) {
		lg.error(ex.getMessage(), ex);
	}

	AnnotatedFunction functions[] = new AnnotatedFunction[annotatedFunctionList.size()];
	// Get the functions in annotatedFunctionsList
	for (int i = 0; i < annotatedFunctionList.size(); i++){
		//AnnotatedFunction annotatedFunc = (AnnotatedFunction)annotatedFunctionList.elementAt(i);
		//functions[i] = new Function(annotatedFunc.getName(), annotatedFunc.getExpression());
		functions[i] = (AnnotatedFunction)annotatedFunctionList.elementAt(i);
	}

	return functions;
}


private synchronized File getFirstJobFunctionsFile() throws FileNotFoundException {
	if (!(vcDataId instanceof VCSimulationDataIdentifier)) {
		return getJobFunctionsFile();
	}
	// always use the functions file from the first simulation in the scan
	File functionsFile = fileLocator.getFunctionsFile(true);
	if (functionsFile.exists()){
		return functionsFile;
	}else{
		throw new FileNotFoundException("functions file "+functionsFile.getPath()+" not found");
	}
}

@Override
public synchronized File getJobFunctionsFile() throws FileNotFoundException {
	File functionsFile = null;
	functionsFile = fileLocator.getFunctionsFile(false);
	if (functionsFile.exists()){
		return functionsFile;
	}else{
		throw new FileNotFoundException("functions file "+functionsFile.getPath()+" not found");
	}
}



	public synchronized boolean getIsODEData() throws DataAccessException {
		refreshLogFile();
		return isODEData;
	}
	public synchronized boolean getIsIDAData() throws DataAccessException {
		refreshLogFile();
		return odeIdentifier.equals(IDA_DATA_IDENTIFIER);
	}
	public String getDataIdentifierSafe() {
		return new String(odeIdentifier);
	}

private long getLastModified(File pdeFile, File zipFile) throws IOException {
	if (zipFile == null) {
		return pdeFile.lastModified();
	}

	ZipFile	zipZipFile = DataSet.openZipFile(zipFile);
	ZipEntry logEntry = zipZipFile.getEntry(pdeFile.getName());
	long lastModified = logEntry.getTime();
	try {
		zipZipFile.close();
	} catch (IOException ex) {
	}

	return lastModified;
}

public File getLogFilePrivate() throws FileNotFoundException {
	File logFile = getLogFile();
	VCMongoMessage.sendTrace("SimulationData.getLogFile() <<ENTER>> calling logFile.exists()");
	if (logFile.exists()){
		VCMongoMessage.sendTrace("SimulationData.getLogFile() <<EXIT>> file found");
		return logFile;
	}else{
		VCMongoMessage.sendTrace("SimulationData.getLogFile() <<EXIT>> file not found");
		throw new FileNotFoundException("log file "+logFile.getPath()+" not found");
	}
}

private synchronized File getMembraneMeshMetricsFile() throws FileNotFoundException {
	File meshMetricsFile = fileLocator.getMeshMetricsFile();
	VCMongoMessage.sendTrace("SimulationData.getMembraneMeshMetricsFile() <<ENTER>> calling meshMetricsFile.exists()");
	if (meshMetricsFile.exists()){
		VCMongoMessage.sendTrace("SimulationData.getMembraneMeshMetricsFile() <<ENTER>> file found");
		return meshMetricsFile;
	}
	VCMongoMessage.sendTrace("SimulationData.getMembraneMeshMetricsFile() <<ENTER>> file not found");
	return null;
}

private synchronized File getSubdomainFilePrivate() throws FileNotFoundException {
	File subdomainFile = getSubdomainFile();
	VCMongoMessage.sendTrace("SimulationData.getSubdomainFile() <<ENTER>> calling subdomain.exists()");
	if (subdomainFile.exists()){
		VCMongoMessage.sendTrace("SimulationData.getSubdomainFile() <<ENTER>> file found");
		return subdomainFile;
	}
	VCMongoMessage.sendTrace("SimulationData.getSubdomainFile() <<ENTER>> file not found");
	return null;
}

public synchronized CartesianMesh getPostProcessingMesh(String varName,OutputContext outputContext) throws DataAccessException{
	refreshDataProcessingOutputInfo(outputContext);
	return createPostProcessingMesh(varName, outputContext);
}
private CartesianMesh createPostProcessingMesh(String varName,OutputContext outputContext) throws DataAccessException{
	try{
		refreshDataProcessingOutputInfo(outputContext);
		//create mesh here because we know the variablename
		ISize varISize = dataProcessingOutputInfo.getVariableISize(varName);
		Extent varExtent = dataProcessingOutputInfo.getVariableExtent(varName);
		Origin varOrigin = dataProcessingOutputInfo.getVariableOrigin(varName);
		VCImage vcImage = new VCImageUncompressed(null,
			new byte[varISize.getXYZ()],
			varExtent,
			varISize.getX(),
			varISize.getY(),
			varISize.getZ());
		RegionImage regionImage = new RegionImage(vcImage,
			1+(varISize.getY()>0?1:0)+(varISize.getZ()>0?1:0),
			varExtent,
			varOrigin,
			RegionImage.NO_SMOOTHING);
		return CartesianMesh.createSimpleCartesianMesh(
			dataProcessingOutputInfo.getVariableOrigin(varName),
			varExtent,
			varISize, regionImage);
	}catch(DataAccessException dae){
		throw dae;
	}catch(Exception e){
		throw new DataAccessException(e.getMessage(),(e.getCause()==null?e:e.getCause()));
	}
}


public synchronized CartesianMesh getMesh() throws DataAccessException, MathException {
	refreshMeshFile();
	return mesh;
}


private synchronized File getMeshFile() throws FileNotFoundException {
	VCMongoMessage.sendTrace("SimulationData.getMeshFile() <<BEGIN>>");
	return findMeshFile(fileLocator);
}


public synchronized ODEDataBlock getODEDataBlock() throws DataAccessException, IOException {
	File file = getODEDataFile();
	long lastModified = file.lastModified();
	ODESimData odeSimData = readODESimData();
	if (odeSimData == null) {
		return null;
	}
	ODEDataInfo odeDataInfo = new ODEDataInfo(vcDataId.getOwner(), vcDataId.getID(), lastModified);
	byte[] hdf5FileBytes = null;
	// try to open non-spatial stochastic MultiTrialStats HDF5 file
	File hdf5File = new File(file.getParent(),file.getName()+"_hdf5");
	if(hdf5File.exists()) {
		hdf5FileBytes = Files.readAllBytes(hdf5File.toPath());
		odeSimData.setHdf5FileBytes(hdf5FileBytes);
	}
	return new ODEDataBlock(odeDataInfo, odeSimData);
}

/**
 * The non-spatial results' table as {@link #getODEDataBlock} reads it (the data file the log names, with the
 * functions of {@code .functions} as expressions of the data columns), without the multi-trial statistics file
 * ({@code hdf5FileBytes}); null when the reader returns none (an IDA file it cannot parse). Also refreshes the
 * dataset's times, as {@link #getODEDataBlock} does. The /api/v2 non-spatial table reads this directly, so it never
 * puts the table in the shared {@code Cachetable} (docs/api-v2-nonspatial-results-design.md §5.2, NS-4).
 */
public synchronized ODESimData readODESimData() throws DataAccessException, IOException {
	getODEDataFile();   // refreshes the log first: it names the data file and its format (odeIdentifier)
	ODESimData odeSimData = null;
	try {

		if (odeIdentifier.equals(ODE_DATA_IDENTIFIER)) {
			odeSimData = ODESimData.readODEDataFile(getODEDataFile());
		} else if(odeIdentifier.equals(IDA_DATA_IDENTIFIER))
		{
			odeSimData = ODESimData.readIDADataFile(vcDataId, getODEDataFile(), odeKeepMost, getJobFunctionsFile());
		}
		else if (odeIdentifier.equals(NETCDF_DATA_IDENTIFIER))
		{
			odeSimData = ODESimData.readNCDataFile(vcDataId, getODEDataFile(), getJobFunctionsFile());
		}
		else if (odeIdentifier.equals(NFSIM_DATA_IDENTIFIER))
		{
			odeSimData = ODESimData.readNFSIMDataFile(vcDataId, getODEDataFile(), getJobFunctionsFile());
		}
		else
		{
			throw new DataAccessException("Unexpected data format:"+odeIdentifier);
		}
		if (odeSimData == null) {
			return null;
		}
		int colIndex = odeSimData.findColumn(ReservedVariable.TIME.getName()); //look for 't' first
		//if not time serie data, it should be multiple trial data. get the trial no as fake time data. let it run since we will not need it when displaying histogram
		if(colIndex == -1)
			colIndex = odeSimData.findColumn(SimDataConstants.HISTOGRAM_INDEX_NAME);
		dataTimes = odeSimData.extractColumn(colIndex);
	} catch (ExpressionException e){
		throw new DataAccessException("error getting data times: "+e.getMessage(), e);
	} catch (FileNotFoundException e) {
		throw new DataAccessException("error getting dataset times: "+e.getMessage(), e);
	}
	VCAssert.assertFalse(odeSimData == null, "should have returned null already");
	return odeSimData;
}

	public synchronized File getLangevinFile(LangevinBatchResultSet.LangevinFileType type) throws DataAccessException {
		refreshLogFile();
		if (dataFilenames == null) {
			throw new DataAccessException("Langevin base data filename not read from logfile");
		}

		String baseFilename = dataFilenames[0];		// SimID_301441123_0_.ida

		// parse base filename, keep the part before the extension
		int dotIndex = baseFilename.lastIndexOf('.');
		if (dotIndex <= 0) {
			throw new DataAccessException("Invalid base filename: " + baseFilename);
		}
		String baseNameWithoutExt = baseFilename.substring(0, dotIndex);

		// add to it the Langevin file type suffix and extension
		String ourFilename = baseNameWithoutExt + type.suffix() + type.extension();

		File odeFile = fileLocator.getFile(ourFilename);
		if (!odeFile.exists()) {
			return null;
		}
		return odeFile;
	}

	/**
	 * Resolve the SpringSaLaD trajectory ("viewer") file. Tries the flat canonical name first
	 * (server runs: the solver's postprocess step canonicalizes it into the user dir, archival-safe),
	 * then falls back to the solver's {@code <base>_FOLDER/viewer_files/} subfolder (local runs, which
	 * invoke only the solver's 'simulate' step and never canonicalize). Returns null if neither exists.
	 */
	public synchronized File getLangevinViewerFile() throws DataAccessException {
		File flat = getLangevinFile(LangevinBatchResultSet.LangevinFileType.Viewer);
		if (flat != null && flat.exists()) {
			return flat;
		}
		refreshLogFile();
		if (dataFilenames == null) {
			return null;
		}
		String baseFilename = dataFilenames[0];
		int dotIndex = baseFilename.lastIndexOf('.');
		if (dotIndex <= 0) {
			return null;
		}
		String base = baseFilename.substring(0, dotIndex);
		File sub = fileLocator.getFile(
				base + "_FOLDER" + File.separator + "viewer_files" + File.separator + base + "_VIEW_Run0.txt");
		return (sub != null && sub.exists()) ? sub : null;
	}

	/**
	 * Resolve the SpringSaLaD {@code SiteIDs.csv}, which names every site of the run. Same two-step
	 * lookup as {@link #getLangevinViewerFile}: the flat canonical name first (server runs, where
	 * the solver's postprocess step copies it up out of the run folder, so it survives that folder
	 * being pruned when the run is archived), then the solver's own
	 * {@code <base>_FOLDER/data/Run0/} subfolder (local runs, which invoke only 'simulate' and
	 * never canonicalize).
	 * <p>
	 * Returns null when neither exists — runs from before the solver canonicalized this file whose
	 * folder has since been pruned. Callers must treat the names as optional.
	 */
	public synchronized File getLangevinSiteIdsFile() throws DataAccessException {
		File flat = getLangevinFile(LangevinBatchResultSet.LangevinFileType.SiteIds);
		if (flat != null && flat.exists()) {
			return flat;
		}
		refreshLogFile();
		if (dataFilenames == null) {
			return null;
		}
		String baseFilename = dataFilenames[0];
		int dotIndex = baseFilename.lastIndexOf('.');
		if (dotIndex <= 0) {
			return null;
		}
		String base = baseFilename.substring(0, dotIndex);
		File sub = fileLocator.getFile(base + "_FOLDER" + File.separator + "data"
				+ File.separator + "Run0" + File.separator + "SiteIDs.csv");
		return (sub != null && sub.exists()) ? sub : null;
	}


private synchronized File getODEDataFile() throws DataAccessException {
	refreshLogFile();
	if (dataFilenames == null) {
		throw new DataAccessException("ODE data filename not read from logfile");
	}
	File odeFile = fileLocator.getFile(dataFilenames[0]);
	if (odeFile.exists()) {
		return odeFile;
	}
	throw new DataAccessException("no results are available yet, please wait and try again...");
}


public synchronized ParticleDataBlock getParticleDataBlock(double time) throws DataAccessException, IOException {
	refreshLogFile();
	File particleFile = getParticleDataFile(time);
	if (particleFile==null){
		throw new DataAccessException("particle data doesn't exist for time = "+time);
	}
	File zipFile = null;
	try {
		zipFile = getPDEDataZipFile(time);
	} catch (DataAccessException ex) {
		zipFile = null;
	}

	ParticleDataBlock particleDataBlock = new ParticleDataBlock(vcDataId.getOwner(), vcDataId.getID(), time, particleFile, zipFile);
		return particleDataBlock;
	}

public synchronized boolean getParticleDataExists() throws DataAccessException {
	refreshLogFile();
	return particleDataExists;
}

private synchronized File getParticleDataFile(double time) throws DataAccessException {
	Integer index = pdeDataMap.get(time);
	if (index != null) {
		String pfName = particleFilenames[index];
		File particleFile = fileLocator.getLocalFilePath(pfName);
		if (particleFile.exists()){
			return particleFile;
		}
	}
	return null;
	/*
	File simFile = getPDEDataFile(time);
	File particleFile = fileLocator.getLocalFilePath(simFile.getName() + PARTICLE_DATA_EXTENSION);
	if (particleFile.exists()){
		return particleFile;
	}else{
		return null;
	}
	*/
}


private synchronized void indexPDEdataTimes( ) throws DataAccessException {
	VCAssert.assertFalse(isODEData, "PDE only");
	final int dataLength = dataFilenames.length;
	if (dataTimes.length != dataLength){
		throw new DataAccessException("dataTime array and dataFilename Array are corrupted");
	}
	pdeDataMap = new HashMap<Double, Integer>(dataTimes.length);
	for (int i=0;i<dataTimes.length;i++){
		pdeDataMap.put(dataTimes[i], i);
	}
	KeyValue kv = fileLocator.getsimulationKey();
	int jobIndex = fileLocator.getJobIndex();
	String firstParticleFile = createCanonicalSmoldynOutputFileName(kv, jobIndex, 1);
	File f = fileLocator.getFile(firstParticleFile);
	if (f != null) {
		particleFilenames = new String[dataLength];
		for (int i = 0; i < dataLength; i++) {
			final int smoldynIndex = i + 1; //smoldyn one-indexed
			particleFilenames[i] = createCanonicalSmoldynOutputFileName(kv, jobIndex, smoldynIndex);
		}
}
}

/**
 * The files that hold the data of one saved time, found without opening them: the data file the .log names for the
 * time (it may not exist on its own when it is stored in a zip) and the zip holding it, or null when there is none.
 * For a version of that time's data (docs/api-v2-field-values-mesh-design.md section 5.2): their lengths and
 * modification times change when, and only when, the time's data can have changed.
 *
 * @throws DataAccessException the results have no data at exactly this time
 */
public synchronized File[] getPDEDataFilesOf(double time) throws DataAccessException {
	getDataTimes();   // refreshes the .log when it has changed
	File pdeFile = getPDEDataFile(time);
	File zipFile;
	try {
		zipFile = getPDEDataZipFile(time);
	} catch (DataAccessException e) {
		zipFile = null;
	}
	return new File[] { pdeFile, zipFile };
}

/**
 * The particle (Smoldyn output) file of one saved time, found as {@link #getParticleDataBlock} finds it, without
 * opening it; null when that time has none. For the /api/v2 particles endpoint, which reads it itself and versions it
 * by its length and modification time (docs/api-v2-field-values-mesh-design.md section 2.1 #9).
 */
public synchronized File getParticleDataFileOf(double time) throws DataAccessException {
	refreshLogFile();
	return getParticleDataFile(time);
}

private synchronized File getPDEDataFile(double time) throws DataAccessException {
	//
	// take a snapshot in time
	//
	Integer index = pdeDataMap.get(time);
	if (index != null) {
		String dataFileName = FilenameUtils.getName( dataFilenames[index]);
			return fileLocator.getLocalFilePath(dataFileName);
		}
	throw new DataAccessException("data at time="+time+" not found");
}


private synchronized DataSet getPDEDataSet(File pdeFile, double time) throws DataAccessException {
	DataSet dataSet = new DataSet();
	File zipFile = null;

	try  {
		zipFile = getPDEDataZipFile(time);
	} catch (DataAccessException ex) {
		zipFile = null;
	}

	try {
		dataSet.read(pdeFile, zipFile, fileLocator.solverDataType);
	} catch (IOException ex) {
		throw new DataAccessException("data at time="+time+" read error",ex);
	}

	return dataSet;
}

private synchronized File getPDEDataZipFile(double time) throws DataAccessException {
	//
	// take a snapshot in time
	//
	if (bZipFormat1) {
		File zipFile = getZipFile(false, null);
		if (zipFile.exists()) {
			return zipFile;
		} else {
			return null;
		}
	}

	if (!bZipFormat2) {
		return null;
	}

	double times[] = getDataTimes();

	if (times == null){
		return null;
	}
	if (zipFilenames == null || times.length != zipFilenames.length){
		return null;
	}
	Integer index = pdeDataMap.get(time);
	if (index != null) {
		String zipFileName = FilenameUtils.getName(zipFilenames[index]);
			File zipFile = fileLocator.getFile(zipFileName);//new File(userDirectory,zipFileName);
			if (zipFile.exists()) {
				return zipFile;
			} else {
				return null;
			}
		}
	return null;
}

public synchronized VCDataIdentifier getResultsInfoObject() {
	return vcDataId;
}


private double extractClosestPostProcessTime(double vcellTimePoint){
	double closestPostProcessTimePoint = dataProcessingOutputInfo.getVariableTimePoints()[0];
	for (int i = 0; i < dataProcessingOutputInfo.getVariableTimePoints().length; i++) {
		double postProcessTimePoint = dataProcessingOutputInfo.getVariableTimePoints()[i];
		if (postProcessTimePoint == vcellTimePoint){
			return vcellTimePoint;
		}else if(Math.abs(vcellTimePoint-postProcessTimePoint) < Math.abs(vcellTimePoint-closestPostProcessTimePoint)){
			closestPostProcessTimePoint = postProcessTimePoint;
		}
	}
	return closestPostProcessTimePoint;
}

public synchronized SimDataBlock getSimDataBlock(OutputContext outputContext, String varName, double time) throws DataAccessException, IOException {
	refreshLogFile();
	try {
		getFunctionDataIdentifiers(outputContext);
	} catch (Exception ex) {
		lg.error(ex.getMessage(), ex);
	}
	try{
		if(isPostProcessing(outputContext, varName)){
			PDEDataInfo pdeDataInfo = new PDEDataInfo(vcDataId.getOwner(),vcDataId.getID(),varName,time,lastDataProcessingOutputInfoTime);
			DataProcessingOutputDataValuesOP dataProcessingOutputDataValuesOP =
				new DataProcessingOutputDataValuesOP(vcDataId, varName, TimePointHelper.createSingleTimeTimePointHelper(extractClosestPostProcessTime(time)), DataIndexHelper.createAllDataIndexesDataIndexHelper(), outputContext, null);
			Hdf5DataProcessingReaderPure hdf5DataProcessingReaderPure = new Hdf5DataProcessingReaderPure();
			DataProcessingOutputDataValues dataProcessingOutputDataValues =
                    hdf5DataProcessingReaderPure.getDataProcessingOutput(dataProcessingOutputDataValuesOP, getDataProcessingOutputSourceFileHDF5());
			return new SimDataBlock(pdeDataInfo,dataProcessingOutputDataValues.getDataValues()[0]/*1 time only*/,VariableType.POSTPROCESSING);
		}
	}catch(Exception e){
		//ignore
		lg.warn(e);
	}

	File pdeFile = getPDEDataFile(time);
	if (pdeFile==null){
		return null;
	}
	DataSet dataSet = getPDEDataSet(pdeFile, time);

	File zipFile = null;

	try  {
		zipFile = getPDEDataZipFile(time);
	} catch (DataAccessException ex) {
		zipFile = null;
	}

	long lastModified = getLastModified(pdeFile, zipFile);
	DataSetIdentifier dsi = getDataSetIdentifierOrBesideMembrane(varName);
	if (dsi == null) {
		throw new DataAccessException("data not found for variable " + varName);
	}
	final String varNameInDataSet = dsi.getQualifiedName();
	double data[] = dataSet.getData(varNameInDataSet, zipFile, time, fileLocator.solverDataType);
	int varTypeInt = dataSet.getVariableTypeInteger(varNameInDataSet);
	VariableType variableType = null;
	try {
		variableType = VariableType.getVariableTypeFromInteger(varTypeInt);
	}catch (IllegalArgumentException e){
		lg.error("invalid varTypeInt = "+varTypeInt+" for variable "+varName+" at time "+time, e);
		try {
			variableType = SimulationData.getVariableTypeFromLength(getMesh(),data.length);
		} catch (MathException ex) {
			throw new DataAccessException(ex.getMessage(), ex);
		}
	}
	PDEDataInfo pdeDataInfo = new PDEDataInfo(vcDataId.getOwner(),vcDataId.getID(),varName,time,lastModified);
	if (data!=null){
		return new SimDataBlock(pdeDataInfo,data,variableType);
	}else{
		return null;
	}
}

synchronized double[][][] getSimDataTimeSeries0(
		OutputContext outputContext,
		String varNames[],
		int[][] indexes,
		boolean[] wantsThisTime,
		DataSetControllerImpl.SpatialStatsInfo spatialStatsInfo,
		DataSetControllerImpl.ProgressListener progressListener) throws DataAccessException,IOException{


	refreshLogFile();
	try {
		getFunctionDataIdentifiers(outputContext);
	} catch (Exception ex) {
		lg.error(ex.getMessage(), ex);
	}

	int resultsCounter = 0;
	for(int i=0;i<wantsThisTime.length;i+= 1){
		if(wantsThisTime[i]){
			resultsCounter+= 1;
		}
	}
	final int NUM_STATS = 4;//min,max,mean,wmean
	//Create results buffer
	double[][][] results = new double[resultsCounter][][];//[timePoints][varNames][dataIndexes]

	for(int i=0;i<results.length;i+= 1){
		results[i] = new double[varNames.length][];
		for(int j=0;j<results[i].length;j+= 1){
			if(spatialStatsInfo != null){
				results[i][j] = new double[NUM_STATS];//min,max.mean,wmean
			}else{
				results[i][j] = new double[indexes[j].length];
			}
		}
	}
	try{
		if(varNames.length > 0 && isPostProcessing(outputContext, varNames[0])){
			double[] specificTimePoints = new double[results.length];
			int counter = 0;
			for (int i = 0; i < dataProcessingOutputInfo.getVariableTimePoints().length; i++) {
				if(wantsThisTime[i]){
					specificTimePoints[counter] = dataProcessingOutputInfo.getVariableTimePoints()[i];
					counter++;
				}
			}
//			PDEDataInfo pdeDataInfo = new PDEDataInfo(vcDataId.getOwner(),vcDataId.getID(),varName,time,lastDataProcessingOutputInfoTime);
			for (int i = 0; i < varNames.length; i++) {
				DataProcessingOutputDataValuesOP dataProcessingOutputDataValuesOP =
					new DataProcessingOutputDataValuesOP(vcDataId, varNames[i],
						TimePointHelper.createSpecificTimePointHelper(specificTimePoints), DataIndexHelper.createSpecificDataIndexHelper(indexes[i]), outputContext, null);
				Hdf5DataProcessingReaderPure hdf5DataProcessingReaderPure = new Hdf5DataProcessingReaderPure();
				DataProcessingOutputDataValues dataProcessingOutputDataValues =
                        hdf5DataProcessingReaderPure.getDataProcessingOutput(dataProcessingOutputDataValuesOP, getDataProcessingOutputSourceFileHDF5());
				for (int j = 0; j < specificTimePoints.length; j++) {
					results[j][i] = dataProcessingOutputDataValues.getDataValues()[j];
				}
			}
			return results;
		}
	}catch(Exception e){
		//ignore
		lg.warn(e);
	}

	String varNamesInDataSet[] = new String[varNames.length];
	for (int i = 0; i < varNamesInDataSet.length; i++) {
		varNamesInDataSet[i] = getDataSetIdentifierOrBesideMembrane(varNames[i]).getQualifiedName();
	}
	// Setup parameters for SimDataReader
	double[] tempDataTimes = dataTimes.clone();

	String[] tempZipFileNames = null;
	if (bZipFormat2) {
		tempZipFileNames = new String[tempDataTimes.length];
	}
	String[] tempSimDataFileNames = new String[tempDataTimes.length];
	for(int i=0;i<tempDataTimes.length;i+= 1){
		if (bZipFormat2 || bZipFormat1) {
			if(bZipFormat2){
				tempZipFileNames[i] = getPDEDataZipFile(tempDataTimes[i]).getAbsolutePath();
			}
			tempSimDataFileNames[i] = dataFilenames[i];
		} else {
			tempSimDataFileNames[i] = fileLocator.getFile(dataFilenames[i]).getName();//userDirectory.getAbsolutePath()+"\\"+dataFilenames[i];//getPDEDataFile(dataTimes[i]).getAbsolutePath();
		}

	}
	SimDataReader sdr = null;



	double[][] singleTimePointResultsBuffer = new double[varNamesInDataSet.length][];
	for(int i=0;i<singleTimePointResultsBuffer.length;i+= 1){
		singleTimePointResultsBuffer[i] = new double[indexes[i].length];
	}

	//In case sim files have been updated since "wantsThisTime" was calculated
	if(wantsThisTime.length < tempDataTimes.length){
		double[] tempTempDataTimes = new double[wantsThisTime.length];
		System.arraycopy(tempDataTimes, 0, tempTempDataTimes, 0, wantsThisTime.length);
		tempDataTimes = tempTempDataTimes;
		String[] tempTempZipFileNames = new String[wantsThisTime.length];
		System.arraycopy(tempZipFileNames, 0, tempTempZipFileNames, 0, wantsThisTime.length);
		tempZipFileNames = tempTempZipFileNames;
		String[] tempTempSimDataFileNames = new String[wantsThisTime.length];
		System.arraycopy(tempSimDataFileNames, 0, tempTempSimDataFileNames, 0, wantsThisTime.length);
		tempSimDataFileNames = tempTempSimDataFileNames;
	}
	try{
		sdr =
			new SimDataReader(
				wantsThisTime,
				tempDataTimes,
				tempZipFileNames,
				tempSimDataFileNames,
				varNamesInDataSet,
				indexes,
				isChombo()
			);
		int counter = 0;
		int progressCounter = 0;
		while(sdr.hasMoreData()){
			sdr.getNextDataAtCurrentTime(singleTimePointResultsBuffer);
			// Copy data to timeSeries format
			if(wantsThisTime[counter]){
				for(int i=0;i<varNamesInDataSet.length;i+= 1){
					if(spatialStatsInfo != null){
						results[progressCounter][i] = calcSpaceStats(singleTimePointResultsBuffer[i],i,spatialStatsInfo);
					}else{
						for(int j=0;j<indexes[i].length;j+= 1){
							results[progressCounter][i][j] = singleTimePointResultsBuffer[i][j];
						}
					}
				}
				progressCounter+= 1;
				if(progressListener != null){
					progressListener.updateProgress(100.0 * (double)progressCounter / (double)resultsCounter);
				}
			}
			counter+= 1;
		}
		return results;
	}catch(DataAccessException e){
		throw e;
	}catch(IOException e){
		throw e;
	}catch(Throwable e){
		throw new DataAccessException(e.getMessage(),e);
	}finally{
		if(sdr != null){
			sdr.close();
		}
	}
}


public synchronized long getSizeInBytes() {
	return SizeInBytes;
}

public synchronized DataIdentifier[] getVarAndFunctionDataIdentifiers(OutputContext outputContext) throws IOException, DataAccessException {
	// Is this zip format?
	ZipFormat zipFormat = decideZipFormat(fileLocator);
	bZipFormat1 = (zipFormat == ZipFormat.FORMAT1);
	bZipFormat2 = (zipFormat == ZipFormat.FORMAT2);

	refreshLogFile();
	boolean bIsComsol = false;
	try {
		bIsComsol = isComsol();
	}catch (FileNotFoundException e){
	}
	if (!bIsComsol){
		try {
			refreshMeshFile();
		}catch (MathException e){
			throw new DataAccessException(e.getMessage(), e);
		}
	}

	if (!isRulesData && !getIsODEData() && !bIsComsol && dataFilenames != null) {
		// read variables only when I have never read the file since variables don't change
		if (dataSetIdentifierList.size() == 0) {
			File file = getPDEDataFile(0.0);
			DataSet dataSet = getPDEDataSet(file, 0.0);

			String[] varNames = dataSet.getDataNames();
			int varTypeInts[] = dataSet.getVariableTypeIntegers();

			if (varNames == null){
				return null;
			}

			dataSetIdentifierList.clear();
			for (int i = 0; i < varNames.length; i++){
				VariableType varType = null;
				try {
					varType = VariableType.getVariableTypeFromInteger(varTypeInts[i]);
				}catch (IllegalArgumentException e){
					if (LG.isWarnEnabled()) {
						LG.warn("Exception typing " + varNames[i] + " has unsupported type " + varTypeInts[i] + ": " + e.getMessage());
					}
					varType = SimulationData.getVariableTypeFromLength(mesh,dataSet.getDataLength(varNames[i]));
				}
				Domain domain = Variable.getDomainFromCombinedIdentifier(varNames[i]);
				String varName = Variable.getNameFromCombinedIdentifier(varNames[i]);
				dataSetIdentifierList.addElement(new DataSetIdentifier(varName,varType,domain));
			}
			refreshDataProcessingOutputInfo(outputContext);
			if(dataProcessingOutputInfo != null){
				for (int i = 0; i < dataProcessingOutputInfo.getVariableNames().length; i++) {
					if(dataProcessingOutputInfo.getPostProcessDataType(dataProcessingOutputInfo.getVariableNames()[i]).equals(DataProcessingOutputInfo.PostProcessDataType.image)){
						dataSetIdentifierList.addElement(new DataSetIdentifier(dataProcessingOutputInfo.getVariableNames()[i],VariableType.POSTPROCESSING,null));
					}
				}
			}
		}

		// always read functions file since functions might change
		getFunctionDataIdentifiers(outputContext);
	}

	if ((isRulesData || getIsODEData()) && dataSetIdentifierList.size() == 0){
		ODEDataBlock odeDataBlock = getODEDataBlock();
		if (odeDataBlock == null) {
			throw new DataAccessException("Results are not availabe yet. Please try again later.");
		}
		ODESimData odeSimData = odeDataBlock.getODESimData();
		int colCount = odeSimData.getColumnDescriptionsCount();
		// assume index=0 is time "t"
		int DATA_OFFSET = 1;
		dataSetIdentifierList.clear();
		for (int i=0;i<(colCount-DATA_OFFSET);i++){
			String varName = odeSimData.getColumnDescriptions(i+DATA_OFFSET).getDisplayName();
			Domain domain = null; //TODO domain
			dataSetIdentifierList.addElement(new DataSetIdentifier(varName,VariableType.NONSPATIAL,domain));
		}
	}

	if (bIsComsol && dataSetIdentifierList.size() == 0){
		ComsolSimFiles comsolSimFiles = getComsolSimFiles();
		if (comsolSimFiles.simTaskXMLFile!=null){
			try {
				String xmlString = FileUtils.readFileToString(comsolSimFiles.simTaskXMLFile);
				SimulationTask simTask = XmlHelper.XMLToSimTask(xmlString);
				Enumeration<Variable> variablesEnum = simTask.getSimulation().getMathDescription().getVariables();
				while (variablesEnum.hasMoreElements()){
					Variable var = variablesEnum.nextElement();
					if (var instanceof VolVariable){
						dataSetIdentifierList.addElement(new DataSetIdentifier(var.getName(), VariableType.VOLUME, var.getDomain()));
					}else if (var instanceof MemVariable){
						dataSetIdentifierList.addElement(new DataSetIdentifier(var.getName(), VariableType.MEMBRANE, var.getDomain()));
					}else if (var instanceof Function){
						VariableType varType = VariableType.UNKNOWN;
						if (var.getDomain()!=null && var.getDomain().getName()!=null){
							SubDomain subDomain = simTask.getSimulation().getMathDescription().getSubDomain(var.getDomain().getName());
							if (subDomain instanceof CompartmentSubDomain){
								varType = VariableType.VOLUME;
							}else if (subDomain instanceof MembraneSubDomain){
								varType = VariableType.MEMBRANE;
							}else if (subDomain instanceof FilamentSubDomain){
								throw new RuntimeException("filament subdomains not supported");
							}else if (subDomain instanceof PointSubDomain){
								varType = VariableType.POINT_VARIABLE;
							}
						}
						dataSetIdentifierList.addElement(new DataSetIdentifier(var.getName(), varType, var.getDomain()));
					}else if (var instanceof Constant){
						lg.trace("ignoring Constant "+var.getName());
					}else if (var instanceof InsideVariable){
						lg.trace("ignoring InsideVariable "+var.getName());
					}else if (var instanceof OutsideVariable){
						lg.trace("ignoring OutsideVariable "+var.getName());
					}else{
						throw new RuntimeException("unexpected variable "+var.getName()+" of type "+var.getClass().getName());
					}
				}
			} catch (XmlParseException | ExpressionException e) {
				throw new RuntimeException("failed to read sim task file, msg: "+e.getMessage(),e);
			}
		}
	}

	DataIdentifier[] dis = new DataIdentifier[dataSetIdentifierList.size()];
	for (int i = 0; i < dataSetIdentifierList.size(); i ++){
		DataSetIdentifier dsi = (DataSetIdentifier)dataSetIdentifierList.elementAt(i);
		String displayName = dsi.getName();
		if (dsi.isFunction()) {
			AnnotatedFunction f = null;
			for (int j=0;j<annotatedFunctionList.size();j++){
				AnnotatedFunction function = (AnnotatedFunction)annotatedFunctionList.elementAt(j);
				if (function.getName().equals(dsi.getName())){
					f = function;
					break;
				}
			}
			if (f != null) {
				displayName = f.getDisplayName();
			}
		}
		dis[i] = new DataIdentifier(dsi.getName(), dsi.getVariableType(), dsi.getDomain(), dsi.isFunction(), displayName);
	}
	return dis;
}


synchronized int[] getVolumeSize() throws IOException, DataAccessException {

	/*
	DataSet dataSet = new DataSet();
	File file = getPDEDataFile(0.0);
	if (file==null){
		return null;
	}
	dataSet.read(file);
	*/

	File file = getPDEDataFile(0.0);
	DataSet dataSet = getPDEDataSet(file, 0.0);

	int size[] = new int[3];

	size[0] = dataSet.getSizeX();
	size[1] = dataSet.getSizeY();
	size[2] = dataSet.getSizeZ();

	return size;
}


private void readFunctions(OutputContext outputContext) throws FileNotFoundException, IOException {

	File firstJobFunctionsFile = getFirstJobFunctionsFile();
	File jobFunctionsFile = getJobFunctionsFile();
	// only dataset functions
	Vector<AnnotatedFunction> annotatedFuncsVector = FunctionFileGenerator.readFunctionsFile(jobFunctionsFile, vcDataId.getID());
	/* not required as long as we are skipping any legacy user-defined functions from the functions file */
	if (!firstJobFunctionsFile.equals(jobFunctionsFile)) {
		Vector <AnnotatedFunction> f1 = FunctionFileGenerator.readFunctionsFile(firstJobFunctionsFile, vcDataId.getID());
		for (AnnotatedFunction f : f1) {
			if (f.isOldUserDefined()) {
				annotatedFuncsVector.add(f);
			}
		}
	}
	// add user-defined functions from output context, if any
	if (outputContext != null) {
		for (int i = 0; i < outputContext.getOutputFunctions().length; i++) {
			annotatedFuncsVector.add(outputContext.getOutputFunctions()[i]);
		}
	}
	//
	// Convert this annotatedfunctionsVector into the field annotatedFunctionsList.
	//

	annotatedFunctionList.clear();
	for (int i = 0; i < annotatedFuncsVector.size(); i++){
		AnnotatedFunction annotatedFunction = (AnnotatedFunction)annotatedFuncsVector.elementAt(i);
		try {
			addFunctionToList(annotatedFunction);
		} catch (ExpressionException e) {
			throw new RuntimeException("Could not add function "+annotatedFunction.getName()+" to annotatedFunctionList", e);
		}
	}
}


private synchronized void readLog(File logFile) throws FileNotFoundException, DataAccessException, IOException {
	VCMongoMessage.sendTrace("SimulationData.readLog() <<ENTER>>");
	if (logFile.exists()){
		VCMongoMessage.sendTrace("SimulationData.readLog() logFile exists");
		long length = logFile.length();
		long lastModified = logFile.lastModified();
		if (lastModified == logFileLastModified && logFileLength == length){
//lg.error("<<<SYSOUT ALERT>>>SimResults.readLog("+info.getSimID()+") lastModified and fileLength unchanged (no re-read), logFile.lastModified() = "+(new java.util.Date(lastModified)).toString());
			VCMongoMessage.sendTrace("SimulationData.readLog() hasn't been modified ... <<EXIT>>");
			return;
		}else{
//String status = "";
//status += (lastModified == logFileLastModified)?"":" lastModified=("+(new java.util.Date(lastModified)).toString()+")";
//status += (logFileLength == length)?"":" fileLength=("+length+")";
//lg.error("<<<SYSOUT ALERT>>>SimResults.readLog("+info.getSimID()+") "+status+" changed (forced a re-read)");
			dataFilenames = null;
			zipFilenames = null;
			dataTimes = null;
			chomboFileIterationIndices = null;
			logFileLastModified = lastModified;
			logFileLength = length;
		}
	}else{
		dataFilenames = null;
		zipFilenames = null;
		dataTimes = null;
		chomboFileIterationIndices = null;
		VCMongoMessage.sendTrace("SimulationData.readLog() log file not found <<EXIT-Exception>>");
		throw new FileNotFoundException("log file "+logFile.getPath()+" not found");
	}

	//
	// read log file and check whether ODE or PDE data
	//
	String logfileContent = readLogFileContent(logFile);
	VCMongoMessage.sendTrace("SimulationData.readLog() log file read into string buffer");
	if (logfileContent.length() != logFileLength){
		lg.error("read "+logfileContent.length()+" of "+logFileLength+" bytes of log file");
	}
	LogFileKind kind = LogFileKind.of(logfileContent);
	// the flags are set before parsing, as they were when parsing was inline here
	if (kind == LogFileKind.ODE){
		isODEData = true;
		isRulesData = false;
	}else if (kind == LogFileKind.NFSIM){
		isODEData = false;
		isRulesData = true;
	}else if (kind == LogFileKind.PDE){
		isODEData = false;
	}
	LogFileContents contents;
	try {
		contents = parseLogFileContent(logfileContent, logFile, bZipFormat2);
	} catch (DataAccessException | RuntimeException e) {
		// A log that does not parse (a corrupt log, or a line still being written) leaves the data arrays null,
		// and forgets the cached length and mtime, so the next call parses again and throws again rather than
		// returning early with nothing (or, before parsing moved out of this method, with half-filled arrays).
		logFileLastModified = 0;
		logFileLength = 0;
		throw e;
	}
	if (kind == LogFileKind.ODE)
	{
		isODEData = true;
		isRulesData = false;
		odeIdentifier = contents.odeIdentifier;
		dataFilenames = contents.dataFilenames;
		if (contents.odeKeepMost != null) {
			odeKeepMost = contents.odeKeepMost;
		}
	} else 	if (kind == LogFileKind.NFSIM) {
		isODEData = false;
		isRulesData = true;
		odeIdentifier = contents.odeIdentifier;
		dataFilenames = contents.dataFilenames;
	}
	else if (kind == LogFileKind.MBS || kind == LogFileKind.COMSOL)
	{
		dataTimes = contents.dataTimes;
		dataFilenames = contents.dataFilenames;
		indexPDEdataTimes();
	}
	else {
		// PDE
		dataTimes = contents.dataTimes;
		chomboFileIterationIndices = contents.chomboFileIterationIndices;
		dataFilenames = contents.dataFilenames;
		zipFilenames = contents.zipFilenames;
		indexPDEdataTimes( );
		VCMongoMessage.sendTrace("SimulationData.readLog() parsing zip files and times from log <<END>>");
		// now check if .particle files also exist
		try {
			particleDataExists = false;
			VCMongoMessage.sendTrace("SimulationData.readLog() getting particle data file <<BEGIN>>");
			File firstFile = getParticleDataFile(dataTimes[0]);
			VCMongoMessage.sendTrace("SimulationData.readLog() getting particle data file <<END>>");
			particleDataExists = ( firstFile != null );
		} catch (Exception exc) {
			lg.warn("checking particle data", exc);
		}
	}
	VCMongoMessage.sendTrace("SimulationData.readLog() <<EXIT>>");
}

/** The kind of a {@code .log} file, decided by its first characters, as {@link #readLog} does. */
public enum LogFileKind {
	ODE, NFSIM, MBS, COMSOL, PDE;

	static LogFileKind of(String logfileContent){
		if ((logfileContent.startsWith(IDA_DATA_IDENTIFIER)) || (logfileContent.startsWith(ODE_DATA_IDENTIFIER)) || (logfileContent.startsWith(NETCDF_DATA_IDENTIFIER))){
			return ODE;
		}else if (logfileContent.startsWith(NFSIM_DATA_IDENTIFIER)){
			return NFSIM;
		}else if (logfileContent.startsWith(SolverDataType.MBSData.name())){
			return MBS;
		}else if (logfileContent.startsWith(SolverDataType.COMSOL.name())){
			return COMSOL;
		}else{
			return PDE;
		}
	}
}

/**
 * What a {@code .log} file says, as parsed by {@link #parseLogFileContent}. Fields the log does not set are null.
 * Every file name is reduced to its last path component, as the reader resolves it.
 */
public static final class LogFileContents {
	public final LogFileKind kind;
	public final String odeIdentifier;
	public final Integer odeKeepMost;
	public final String[] dataFilenames;
	public final String[] zipFilenames;
	public final double[] dataTimes;
	public final int[] chomboFileIterationIndices;

	private LogFileContents(LogFileKind kind, String odeIdentifier, Integer odeKeepMost, String[] dataFilenames,
							String[] zipFilenames, double[] dataTimes, int[] chomboFileIterationIndices){
		this.kind = kind;
		this.odeIdentifier = odeIdentifier;
		this.odeKeepMost = odeKeepMost;
		this.dataFilenames = dataFilenames;
		this.zipFilenames = zipFilenames;
		this.dataTimes = dataTimes;
		this.chomboFileIterationIndices = chomboFileIterationIndices;
	}
}

/** Reads a whole {@code .log} file as text, as {@link #readLog} does. */
public static String readLogFileContent(File logFile) throws IOException {
	StringBuffer stringBuffer = new StringBuffer();
	try ( FileInputStream is = new FileInputStream(logFile);
		InputStreamReader reader = new InputStreamReader(is);
		BufferedReader br = new BufferedReader(reader)) {
		char charArray[] = new char[10000];
		while (true) {
			int numRead = br.read(charArray, 0, charArray.length);
			if (numRead > 0) {
				stringBuffer.append(charArray,0,numRead);
			} else if (numRead == -1) {
				break;
			}
		}
	}
	return stringBuffer.toString();
}

/**
 * The one parser of {@code .log} files. {@link #readLog} and the admin result-set reclaim tool both use it, so the
 * names a dataset's log lists are the names its reader will open.
 *
 * @param logFile the log's location; only the COMSOL branch uses it, to name the {@code .comsoldat} file
 * @param bZipFormat2 true when the dataset uses indexed zips (4 tokens per line), see {@link #decideZipFormat}
 */
public static LogFileContents parseLogFileContent(String logfileContent, File logFile, boolean bZipFormat2) throws DataAccessException {
	LogFileKind kind = LogFileKind.of(logfileContent);
	if (kind == LogFileKind.ODE)
	{
		String newLineDelimiters = "\n\r";
		StringTokenizer lineTokenizer = new StringTokenizer(logfileContent,newLineDelimiters);
		//memorize format
		String odeIdentifier = lineTokenizer.nextToken(); // br.readLine();

		@SuppressWarnings("unused")
		String odeDataFormat = lineTokenizer.nextToken(); // br.readLine();
		String[] dataFilenames = new String[] { lineTokenizer.nextToken() }; // {br.readLine()};
		Integer odeKeepMost = null;
		if (lineTokenizer.hasMoreTokens()) {
			String keepMostLine = lineTokenizer.nextToken();
			StringTokenizer st = new StringTokenizer(keepMostLine);
			String token = st.nextToken();
			if (token.equals(KEEP_MOST)) {
				odeKeepMost = Integer.parseInt(st.nextToken());
			}
		}
		return new LogFileContents(kind, odeIdentifier, odeKeepMost, dataFilenames, null, null, null);
	} else 	if (kind == LogFileKind.NFSIM) {
		StringTokenizer st = new StringTokenizer(logfileContent);
		//memorize format
		st.nextToken();
		@SuppressWarnings("unused")
		String s2 = st.nextToken();
		String filename = st.nextToken();
		lg.trace("filename: " + filename);
		String xxx = (new File(filename)).getName();
		return new LogFileContents(kind, NFSIM_DATA_IDENTIFIER, null, new String[] { xxx }, null, null, null);
	}
	else if (kind == LogFileKind.MBS)
	{
		StringTokenizer st = new StringTokenizer(logfileContent);
		double[] dataTimes = null;
		String[] dataFilenames = null;
		if (st.hasMoreTokens())
		{
			st.nextToken(); // skip the first line

			int numTimes = st.countTokens() / 3;
			dataTimes = new double[numTimes];
			dataFilenames = new String[numTimes];
			int index = 0;
			while (st.hasMoreTokens())
			{
				String iteration = st.nextToken();
				String filename = st.nextToken();
				String time = st.nextToken();
				dataFilenames[index] = (new File(filename)).getName();
				dataTimes[index] = Double.parseDouble(time);
				index++;
			}
		}
		return new LogFileContents(kind, null, null, dataFilenames, null, dataTimes, null);
	}
	else if (kind == LogFileKind.COMSOL)
	{
		StringTokenizer st = new StringTokenizer(logfileContent);
		double[] dataTimes = null;
		String[] dataFilenames = null;
		if (st.hasMoreTokens())
		{
			dataTimes = new double[] { 0.0 };
			dataFilenames = new String[] { logFile.getAbsolutePath().replaceAll(".log", ".comsoldat") };
		}
		return new LogFileContents(kind, null, null, dataFilenames, null, dataTimes, null);
	}
	else {
		StringTokenizer st = new StringTokenizer(logfileContent);
		// PDE, so parse into 'dataFilenames' and 'dataTimes' arrays
		int tokensPerFile;
		if (bZipFormat2) {
			tokensPerFile = 4;
		}
		else {
			tokensPerFile = 3;
		}
		final int numTokens = st.countTokens();
		if (numTokens%tokensPerFile != 0) {
			throw new DataAccessException("SimResults.readLog(), zipped = " + bZipFormat2 + ", should have multiple of " + tokensPerFile + " tokens, bad parse");
		}

		int numFiles = numTokens / tokensPerFile;
		String[] zipFilenames = null;
		if (bZipFormat2) {
			zipFilenames = new String[numFiles];
		}
		int[] chomboFileIterationIndices = new int[numFiles];
		double[] dataTimes = new double[numFiles];
		String[] dataFilenames = new String[numFiles];
		int index = 0;
		VCMongoMessage.sendTrace("SimulationData.readLog() parsing zip files and times from log <<BEGIN>>");
		while (st.hasMoreTokens()){
			String iteration = st.nextToken();
			String filename = st.nextToken();
			String time = null;
			if (bZipFormat2) {
				String zipname = st.nextToken();
				zipFilenames[index] = (new File(zipname)).getName();
			}
				time = st.nextToken();
			chomboFileIterationIndices[index] = Integer.parseInt(iteration);
			dataTimes[index] = Double.parseDouble(time);
			dataFilenames[index] = (new File(filename)).getName();
			index++;
		}
		return new LogFileContents(kind, null, null, dataFilenames, zipFilenames, dataTimes, chomboFileIterationIndices);
	}
}

/** How a dataset's per-time data is zipped, decided as the reader decides it in {@link #getVarAndFunctionDataIdentifiers}. */
public enum ZipFormat {
	/** one unindexed zip, {@code <base>.zip}; the log has 3 tokens per line */
	FORMAT1,
	/** indexed zips {@code <base>NN.zip}, named in the log; 4 tokens per line */
	FORMAT2,
	/** no zip found: loose data files; 3 tokens per line */
	NONE
}

/** The reader's mesh file: {@code .mesh}, else {@code .mesh.hdf5} (Chombo). */
static File findMeshFile(SimDataFileLocator fileLocator) throws FileNotFoundException {
	File meshFile = fileLocator.getMeshFile(false);
	if (meshFile.exists()){
		return meshFile;
	}else{
		meshFile = fileLocator.getMeshFile(true);
		if(meshFile.exists()){
			return meshFile;
		}
		throw new FileNotFoundException("mesh file "+meshFile.getPath()+" not found");
	}
}

static boolean isChombo(SimDataFileLocator fileLocator) throws FileNotFoundException {
	return !fileLocator.isNonSpatial() && findMeshFile(fileLocator).getName().endsWith(SimDataConstants.DATA_PROCESSING_OUTPUT_EXTENSION_HDF5);
}

/** The unindexed zip first, then zip 0, as {@link #getVarAndFunctionDataIdentifiers} probes them. */
public static ZipFormat decideZipFormat(SimDataFileLocator fileLocator) {
	boolean bIsChombo = false;
	try {
		bIsChombo = isChombo(fileLocator);
	}catch (FileNotFoundException e){
	}
	File zipFile1 = fileLocator.getZipFile(bIsChombo, null);
	File zipFile2 = fileLocator.getZipFile(bIsChombo, 0);
	if (zipFile1.exists()) {
		return ZipFormat.FORMAT1;
	} else if (zipFile2.exists()){
		return ZipFormat.FORMAT2;
	}
	return ZipFormat.NONE;
}

/**
 * The bare names of every file a dataset's {@code .log} makes its reader open: the listed data files and zips, and
 * for {@link ZipFormat#FORMAT1} the unindexed zip. Reads the log only; never the mesh or the data.
 * <p>
 * The style and directory are the locator's: build it with a {@link VCSimulationDataIdentifierOldStyle} to read an
 * old-style {@code SimID_<key>.log}, or with a {@link VCSimulationDataIdentifier} for {@code SimID_<key>_<job>_.log}.
 */
public static Set<String> readLogListedFileNames(SimDataFileLocator fileLocator) throws IOException, DataAccessException {
	ZipFormat zipFormat = decideZipFormat(fileLocator);
	File logFile = fileLocator.getLogFile();
	LogFileContents contents = parseLogFileContent(readLogFileContent(logFile), logFile, zipFormat == ZipFormat.FORMAT2);
	Set<String> names = new LinkedHashSet<>();
	if (contents.dataFilenames != null){
		for (String name : contents.dataFilenames){
			names.add(new File(name).getName());
		}
	}
	if (contents.zipFilenames != null){
		for (String name : contents.zipFilenames){
			names.add(new File(name).getName());
		}
	}
	if (zipFormat == ZipFormat.FORMAT1){
		boolean bIsChombo = false;
		try {
			bIsChombo = isChombo(fileLocator);
		}catch (FileNotFoundException e){
		}
		names.add(fileLocator.getZipFile(bIsChombo, null).getName());
	}
	return names;
}


private synchronized void readMesh(File meshFile,File membraneMeshMetricsFile) throws Exception {
	if (meshFile.exists()){
		long lastModified = meshFile.lastModified();
		if (lastModified == meshFileLastModified){
			return;
		}else{
			mesh = null;
			meshFileLastModified = lastModified;
		}
	}else{
		throw new FileNotFoundException("mesh file "+meshFile.getPath()+" not found");
	}

	//
	// read meshFile,MembraneMeshMetrics and parse into 'mesh' object
	//
	try {
		parseMesh(meshFile, membraneMeshMetricsFile);
	} catch (Exception | Error e) {
		// a failed parse must not stick: the next read at the same modification time parses again rather than
		// returning early with no mesh (a running solver's results file can be unreadable for a while)
		mesh = null;
		meshFileLastModified = 0;
		throw e;
	}
}

private void parseMesh(File meshFile,File membraneMeshMetricsFile) throws Exception {
	if(isChombo()){
//		ChomboSimpleSimDataReader_NotUsed simulationDataSpatialHdf5 = new ChomboSimpleSimDataReader_NotUsed(vcDataId,userDirectory,null);
//		simulationDataSpatialHdf5.readVarAndFunctionDataIdentifiers();
		mesh = CartesianMeshChombo.readMeshFile(meshFile);
		// test serialization
		//byte[] byteArray = BeanUtils.toSerialized(mesh);
		//mesh = (CartesianMeshChombo) BeanUtils.fromSerialized(byteArray);
	}
	else if (fileLocator.solverDataType == SolverDataType.MBSData)
	{
		mesh = CartesianMeshMovingBoundary.readMeshFile(meshFile);
	}
//	else if (fileLocator.solverDataType == SolverDataType.COMSOL)
//	{
//		mesh = new CartesianMeshCOMSOL();
//	}
	else
	{
		mesh = CartesianMesh.readFromFiles(meshFile, membraneMeshMetricsFile, getSubdomainFilePrivate());
	}
}

public static class CartesianMeshCOMSOL extends CartesianMesh {
	private static final long serialVersionUID = -5535468590362162795L;
	public CartesianMeshCOMSOL(){
		super();
	}
}

public boolean isChombo() throws FileNotFoundException{
	return isChombo(fileLocator);
}

@Override
public boolean isMovingBoundary() throws FileNotFoundException{
	return !fileLocator.isNonSpatial() && getMeshFile().getName().endsWith(SimDataConstants.MOVINGBOUNDARY_OUTPUT_EXTENSION);
}


@Override
public boolean isComsol() throws FileNotFoundException{
	return !fileLocator.isNonSpatial() && getMeshFile().getName().endsWith(SimDataConstants.COMSOL_OUTPUT_EXTENSION);
}

private synchronized void refreshLogFile() throws DataAccessException {
	VCMongoMessage.sendTrace("SimulationData.refreshLogFile() <<ENTER>>");
	//
	// (re)read the log file if necessary
	//
	try {
		readLog(getLogFilePrivate());
	} catch (FileNotFoundException e) {
	} catch (IOException | SecurityException e) {
		throw new DataAccessException(e.getMessage(),e);
	}catch (RuntimeException e){
		throw e;
	}
	VCMongoMessage.sendTrace("SimulationData.refreshLogFile() <<EXIT>>");
}

private synchronized void refreshMeshFile() throws DataAccessException, MathException {
	//
	// (re)read the log file if necessary
	//
	VCMongoMessage.sendTrace("SimulationData.refreshMeshFile() <<BEGIN>>");
	try {
		readMesh(getMeshFile(),getMembraneMeshMetricsFile());
		VCMongoMessage.sendTrace("SimulationData.refreshMeshFile() <<EXIT normally>>");
	} catch (FileNotFoundException e) {
		VCMongoMessage.sendTrace("SimulationData.refreshMeshFile() <<EXIT-file not found>>");
	} catch (Exception e) {
		VCMongoMessage.sendTrace("SimulationData.refreshMeshFile() <<EXIT-IOException>>");
		throw new DataAccessException(e.getMessage(), e);
	}
}

public static String createCanonicalSimFilePathName(KeyValue fieldDataKey,int timeIndex,int jobIndex,boolean isOldStyle){
	return
		createSimIDWithJobIndex(fieldDataKey,jobIndex,isOldStyle)+
		(timeIndex>=1000?timeIndex+"":"")+
		(timeIndex>=100 && timeIndex<1000?"0"+timeIndex:"")+
		(timeIndex>=10 && timeIndex<100?"00"+timeIndex:"")+
		(timeIndex<10?"000"+timeIndex:"")+SimDataConstants.PDE_DATA_EXTENSION;
}

public static String createCanonicalSimTaskXMLFilePathName(KeyValue fieldDataKey,int jobIndex,boolean isOldStyle){
	return createSimIDWithJobIndex(fieldDataKey,jobIndex,isOldStyle)+"_"+jobIndex+SimDataConstants.SIMTASKXML_EXTENSION;
}

public static String createCanonicalFieldFunctionSyntax(String externalDataIdentifierName,String varName,double beginTime,String extDataIdVariableTypeName){
	VariableType vt = VariableType.getVariableTypeFromVariableTypeName(extDataIdVariableTypeName);
	return FieldFunctionDefinition.FUNCTION_name + "('"+
		externalDataIdentifierName+"','"+varName+"',"+beginTime+",'"+vt.getTypeName()+"')";
}

public static String createCanonicalSimZipFileName(KeyValue fieldDataKey,Integer zipIndex,int jobIndex,boolean isOldStyle,boolean bHDF5){
	return
	createSimIDWithJobIndex(fieldDataKey,jobIndex,isOldStyle)+
	(zipIndex==null?"":(zipIndex<10?"0":"")+zipIndex)+(bHDF5?SimDataConstants.DATA_PROCESSING_OUTPUT_EXTENSION_HDF5:"")+SimDataConstants.ZIPFILE_EXTENSION;
}

public static String createCanonicalSimLogFileName(KeyValue fieldDataKey,int jobIndex,boolean isOldStyle){
	return
	createSimIDWithJobIndex(fieldDataKey,jobIndex,isOldStyle)+
	SimDataConstants.LOGFILE_EXTENSION;
}
public static String createCanonicalSmoldynOutputFileName(KeyValue fieldDataKey,int jobIndex,int timeIndex){
	if (timeIndex > 0) {
		String rval = createSimIDWithJobIndex(fieldDataKey,jobIndex,false) + String.format(Locale.ROOT, "_%03d",timeIndex)
			+ SimDataConstants.SMOLDYN_OUTPUT_FILE_EXTENSION;
		return rval;
	}
	throw new IllegalArgumentException("smoldyn output index must be > 0");

}

public static String createCanonicalPostProcessFileName(VCDataIdentifier vcdID){
	return vcdID.getID()+SimDataConstants.DATA_PROCESSING_OUTPUT_EXTENSION_HDF5;
}

public static String createCanonicalNFSimOutputFileName(KeyValue fieldDataKey,int jobIndex){
	return
	createSimIDWithJobIndex(fieldDataKey,jobIndex,false)+
	SimDataConstants.NFSIM_OUT_FILE_EXTENSION;
}
public static String createCanonicalMeshFileName(KeyValue fieldDataKey,int jobIndex,boolean isOldStyle){
	return
	createSimIDWithJobIndex(fieldDataKey,jobIndex,isOldStyle)+
	SimDataConstants.MESHFILE_EXTENSION;
}
public static String createCanonicalMeshMetricsFileName(KeyValue fieldDataKey,int jobIndex,boolean isOldStyle){
	return
	createSimIDWithJobIndex(fieldDataKey,jobIndex,isOldStyle)+
	SimDataConstants.MESHMETRICSFILE_EXTENSION;
}
public static String createCanonicalMovingBoundaryOutputFileName(KeyValue fieldDataKey,int jobIndex,boolean isOldStyle){
	return
	createSimIDWithJobIndex(fieldDataKey,jobIndex,isOldStyle)+
	SimDataConstants.MOVINGBOUNDARY_OUTPUT_EXTENSION;
}

public static String createCanonicalComsolOutputFileName(KeyValue fieldDataKey,int jobIndex,boolean isOldStyle){
	return
	createSimIDWithJobIndex(fieldDataKey,jobIndex,isOldStyle)+
	SimDataConstants.COMSOL_OUTPUT_EXTENSION;
}

public static String createCanonicalFunctionsFileName(KeyValue fieldDataKey,int jobIndex,boolean isOldStyle){
	return
		createSimIDWithJobIndex(fieldDataKey,jobIndex,isOldStyle)+
		SimDataConstants.FUNCTIONFILE_EXTENSION;
}

public static String createCanonicalSubdomainFileName(KeyValue fieldDataKey,int jobIndex,boolean isOldStyle){
	return
	createSimIDWithJobIndex(fieldDataKey,jobIndex,isOldStyle)+
	SimDataConstants.SUBDOMAINS_FILE_SUFFIX;
}

public static String createCanonicalResampleFileName(SimResampleInfoProvider simResampleInfoProvider,FieldFunctionArguments fieldFuncArgs) throws ExpressionException {
	return
		createSimIDWithJobIndex(
				simResampleInfoProvider.getSimulationKey(),
				simResampleInfoProvider.getJobIndex(),
				!simResampleInfoProvider.isParameterScanType())+
		SimulationData.getDefaultFieldDataFileNameForSimulation(fieldFuncArgs);
}

public static String createSimIDWithJobIndex(KeyValue fieldDataKey,int jobIndex,boolean isOldStyle){
	if(isOldStyle && jobIndex != 0){
		throw new IllegalArgumentException("Job index must be 0 for Old Style names");
	}
	String name = Simulation.createSimulationID(fieldDataKey);
	if(!isOldStyle){
		name = SimulationJob.createSimulationJobID(name, jobIndex);
	}
	return name;
}

public synchronized void getEntries(Map<String, SymbolTableEntry> entryMap) {
	ReservedMathSymbolEntries.getAll(entryMap, false);
	for (DataSetIdentifier dsi : dataSetIdentifierList) {
		entryMap.put(dsi.getName(), dsi);
	}
}

private DataProcessingOutputInfo dataProcessingOutputInfo;
private OutputContext lastOutputContext;
private long lastDataProcessingOutputInfoTime = 0;
private void refreshDataProcessingOutputInfo(OutputContext outputContext) throws DataAccessException{
	File dataProcessingOutputFile = getDataProcessingOutputSourceFileHDF5();
	if(dataProcessingOutputInfo == null && !dataProcessingOutputFile.exists()){
		return;
	}
	AnnotatedFunction[] lastFunctions = (lastOutputContext==null?null:lastOutputContext.getOutputFunctions());
	AnnotatedFunction[] currentFunctions = (outputContext==null?null:outputContext.getOutputFunctions());
	boolean bFunctionsEqual = Compare.isEqualOrNull(lastFunctions, currentFunctions);
	if(!bFunctionsEqual || dataProcessingOutputInfo == null || lastDataProcessingOutputInfoTime != dataProcessingOutputFile.lastModified()){
		lastDataProcessingOutputInfoTime = dataProcessingOutputFile.lastModified();
		lastOutputContext = outputContext;
		DataProcessingOutputInfoOP dataProcessingOutputInfoOP = new DataProcessingOutputInfoOP(vcDataId, false, outputContext);
		try{
			Hdf5DataProcessingReaderPure hdf5DataProcessingReaderPure = new Hdf5DataProcessingReaderPure();
			// the catalogue only: the identifiers, times and image sizes read from it need no statistic's values, and reading
			// them (one dataset per post-processing time) took minutes and most of the heap for a run of ~16k times
			dataProcessingOutputInfo = hdf5DataProcessingReaderPure.getDataProcessingOutput(dataProcessingOutputInfoOP, dataProcessingOutputFile, false);
		}catch(Exception e){
			throw new DataAccessException(e.getMessage(),(e.getCause()==null?e:e.getCause()));
		}
	}
}
public boolean isPostProcessing(OutputContext outputContext,String varName) throws Exception{
	refreshDataProcessingOutputInfo(outputContext);
	if(dataProcessingOutputInfo != null){
		for (int i = 0; i < dataProcessingOutputInfo.getVariableNames().length; i++) {
			if(dataProcessingOutputInfo.getVariableNames()[i].equals(varName) && dataProcessingOutputInfo.getPostProcessDataType(varName).equals(DataProcessingOutputInfo.PostProcessDataType.image)){
				return true;
			}
		}
	}
	if(outputContext != null){
		for (int i = 0; i < outputContext.getOutputFunctions().length; i++) {
			if(outputContext.getOutputFunctions()[i].getFunctionType().equals(VariableType.POSTPROCESSING) && outputContext.getOutputFunctions()[i].getName().equals(varName)){
				return true;
			}
		}
	}
	return false;
}

public File getDataProcessingOutputSourceFileHDF5(){
	return fileLocator.getPostProcessFile();
}
public File getFieldDataFile(SimResampleInfoProvider simResampleInfoProvider,FieldFunctionArguments fieldFunctionArguments) throws ExpressionException {
	return fileLocator.getFieldDataFile(simResampleInfoProvider,fieldFunctionArguments);
}
public File getMeshFile(boolean bHDF5){
	return fileLocator.getMeshFile(bHDF5);
}
public File getFunctionsFile(boolean bFirst){
	return fileLocator.getFunctionsFile(bFirst);
}
public File getZipFile(boolean bHDF5,Integer zipIndex){
	return fileLocator.getZipFile(bHDF5, zipIndex);
}
public File getSubdomainFile(){
	return fileLocator.getSubdomainFile();
}
public File getLogFile(){
	return fileLocator.getLogFile();
}
public File getSmoldynOutputFile(int timeIndex){
	return fileLocator.getSmoldynOutputFile(timeIndex);
}

private void findChomboFeatureVolFile(ChomboFiles chomboFiles, VCSimulationDataIdentifier vcDataID, String subDomain, int ivol, int timeIndex)
{
	String expectedFile = vcDataID.getID()+String.format(Locale.ROOT, "%06d", timeIndex)+".feature_"+subDomain+".vol" + ivol + ".hdf5";
	File file = fileLocator.getFile(expectedFile);
	if (file.exists()){
		chomboFiles.addDataFile(subDomain, ivol, timeIndex, file);
	}else{
		// I changed the file name
		expectedFile = vcDataID.getID()+String.format(Locale.ROOT, "%06d", timeIndex)+"_"+subDomain+"_vol" + ivol + ".hdf5";
	  file = fileLocator.getFile(expectedFile);
	  if (file.exists()){
			chomboFiles.addDataFile(subDomain, ivol, timeIndex, file);
	  }
	  else
	  {
	  	LG.warn("can't find expected chombo file : "+file.getAbsolutePath());
	  }
	}
}

/**
 * Whether these Chombo results were saved in Chombo's own HDF5 format, which {@link #getChomboFiles} (and so the VTU
 * export) reads: false for a Chombo run that saved its results only in VCell's format. Reads the run's
 * {@code .simtask.xml}, as {@link #getChomboFiles} does.
 *
 * @throws RuntimeException if the results are not a simulation's, or have no {@code .simtask.xml}, as
 *                          {@link #getChomboFiles} does
 */
public boolean hasChomboFormatOutput() throws IOException, XmlParseException, ExpressionException {
	if (!(getVcDataId() instanceof VCSimulationDataIdentifier)){
		throw new RuntimeException("SimulationData.getVcDataId() is not a VCSimulationDataIdentifier (type is "+getVcDataId().getClass().getName()+"), can't process chombo HDF5 files");
	}
	return savedChomboFormat(readChomboSimTask((VCSimulationDataIdentifier)getVcDataId()));
}

/** The Chombo run's {@code .simtask.xml}. */
private SimulationTask readChomboSimTask(VCSimulationDataIdentifier vcDataID) throws IOException, XmlParseException, ExpressionException {
	String simtaskFilePath = vcDataID.getID()+"_0.simtask.xml";
	File simtaskFile = fileLocator.getFile(simtaskFilePath);
	if (!simtaskFile.exists()){
		throw new RuntimeException("Chombo dataset mission .simtask.xml file, please rerun");
	}
	String xmlString = FileUtils.readFileToString(simtaskFile);
	return XmlHelper.XMLToSimTask(xmlString);
}

/** Whether the Chombo run saved Chombo's HDF5 files: it asked to save Chombo output, or it ran in parallel. */
private static boolean savedChomboFormat(SimulationTask simTask) {
	return simTask.getSimulation().getSolverTaskDescription().getChomboSolverSpec().isSaveChomboOutput()
			|| simTask.getSimulation().getSolverTaskDescription().isParallel();
}

@Override
public ChomboFiles getChomboFiles() throws IOException, XmlParseException, ExpressionException {
	if (chomboFileIterationIndices==null){
		throw new RuntimeException("SimulationData.chomboFileIterationIndices is null, can't process Chombo HDF5 files");
	}
	if (!(getVcDataId() instanceof VCSimulationDataIdentifier)){
		throw new RuntimeException("SimulationData.getVcDataId() is not a VCSimulationDataIdentifier (type is "+getVcDataId().getClass().getName()+"), can't process chombo HDF5 files");
	}
	VCSimulationDataIdentifier vcDataID = (VCSimulationDataIdentifier)getVcDataId();

	String expectedMeshfile = vcDataID.getID()+".mesh.hdf5";
	File meshFile = fileLocator.getFile(expectedMeshfile);

	ChomboFiles chomboFiles = new ChomboFiles(vcDataID.getSimulationKey(), vcDataID.getJobIndex(), meshFile);

	SimulationTask simTask = readChomboSimTask(vcDataID);
	if (!savedChomboFormat(simTask)){
		throw new RuntimeException("Export of Chombo simulations to VTK requires chombo data, select 'Chombo' data format in simulation solver options and rerun simulation.");
	}
	CartesianMeshChombo chomboMesh = (CartesianMeshChombo) mesh;
	FeaturePhaseVol[] featurePhaseVols = chomboMesh.getFeaturePhaseVols();
	for (int timeIndex : chomboFileIterationIndices)
	{
		if (featurePhaseVols == null)
		{
			// for old format which doesn't have featurephasevols, we need to try ivol up to 20 for each feature
			Enumeration<SubDomain> subdomainEnum = simTask.getSimulation().getMathDescription().getSubDomains();
			while (subdomainEnum.hasMoreElements()){
				SubDomain subDomain = subdomainEnum.nextElement();
				if (subDomain instanceof CompartmentSubDomain){
					for (int ivol = 0; ivol < 20; ++ ivol)
					{
						// can be many vol, let us try 20
						findChomboFeatureVolFile(chomboFiles, vcDataID, subDomain.getName(), ivol, timeIndex);
					}
				}
			}
		}
		else
		{
		  // for new format which has featurephasevols, we only need to try this many times.
			// note: some feature + ivol doesn't have a file if there are no variables defined in that feature
			for (FeaturePhaseVol pfv : featurePhaseVols)
			{
				findChomboFeatureVolFile(chomboFiles, vcDataID, pfv.feature, pfv.ivol, timeIndex);
			}
		}
	}
	return chomboFiles;
}

@Override
public VCellSimFiles getVCellSimFiles() throws FileNotFoundException, DataAccessException {
	File cartesianMeshFile = getMeshFile();
	File meshMetricsFile = getMembraneMeshMetricsFile();
	File subdomainFile = getSubdomainFile();
	File logFile = getLogFile();
	File postprocessingFile = getDataProcessingOutputSourceFileHDF5();
	if (!(vcDataId instanceof VCSimulationDataIdentifier)){
		throw new RuntimeException("cannot process vtk, vcDataId not "+VCSimulationDataIdentifier.class.getSimpleName());
	}
	VCSimulationDataIdentifier vcSimDataID = (VCSimulationDataIdentifier)vcDataId;
	VCellSimFiles vcellSimFiles = new VCellSimFiles(vcSimDataID.getSimulationKey(),vcSimDataID.getJobIndex(),cartesianMeshFile, meshMetricsFile, subdomainFile, logFile, postprocessingFile);
	refreshLogFile();
	double[] times = getDataTimes();
	for (int i=0;i<times.length;i++){
		File pdeDataFile = getPDEDataFile(times[i]);
		File zipFile = getPDEDataZipFile(times[i]);
		vcellSimFiles.addDataFileEntry(zipFile, pdeDataFile, times[i]);
	}

	return vcellSimFiles;
}

@Override
public MovingBoundarySimFiles getMovingBoundarySimFiles() throws FileNotFoundException, DataAccessException {
	File movingBoundaryOutputFile = fileLocator.getMovingBoundaryOutputFile(); //retrieveExistingFile(SimFileTypeStandard.MovingBoundaryOutputFile);
	VCSimulationDataIdentifier vcSimDataID = (VCSimulationDataIdentifier)vcDataId;
	MovingBoundarySimFiles movingBoundarySimFiles = new MovingBoundarySimFiles(vcSimDataID.getSimulationKey(),vcSimDataID.getJobIndex(),movingBoundaryOutputFile);
	return movingBoundarySimFiles;
}


@Override
public ComsolSimFiles getComsolSimFiles() throws FileNotFoundException, DataAccessException {
	File comsolOutputFile = fileLocator.getComsolOutputFile(); //retrieveExistingFile(SimFileTypeStandard.MovingBoundaryOutputFile);
	File simTaskXMLFile = fileLocator.getSimTaskXMLFile();
	File logFile = fileLocator.getLogFile();
	VCSimulationDataIdentifier vcSimDataID = (VCSimulationDataIdentifier)vcDataId;
	ComsolSimFiles comsolSimFiles = new ComsolSimFiles(vcSimDataID.getSimulationKey(),vcSimDataID.getJobIndex(),comsolOutputFile,simTaskXMLFile,logFile);
	return comsolSimFiles;
}


public VCDataIdentifier getVcDataId() {
	return vcDataId;
}

	public synchronized SimDataBlock getChomboExtrapolatedValues(String varName, double time) throws DataAccessException, IOException
	{
		refreshLogFile();

		File pdeFile = getPDEDataFile(time);
		if (pdeFile==null){
			return null;
		}
		DataSet dataSet = new DataSet();
		File zipFile = null;

		try  {
			zipFile = getPDEDataZipFile(time);
		} catch (DataAccessException ex) {
			zipFile = null;
		}

		try {
			dataSet.read(pdeFile, zipFile);
		} catch (IOException ex) {
			throw new DataAccessException("data at time="+time+" read error",ex);
		}

		long lastModified = getLastModified(pdeFile, zipFile);
		DataSetIdentifier dsi = getDataSetIdentifierOrBesideMembrane(varName);
		if (dsi == null) {
			throw new DataAccessException("data not found for variable " + varName);
		}
		final String varNameInDataSet = dsi.getQualifiedName();
		double data[] = ChomboSimDataReader.readChomboExtrapolatedValues(varNameInDataSet, pdeFile, zipFile);
		VariableType variableType = VariableType.MEMBRANE;
		PDEDataInfo pdeDataInfo = new PDEDataInfo(vcDataId.getOwner(),vcDataId.getID(),varName,time,lastModified);
		return data == null ? null : new SimDataBlock(pdeDataInfo,data,variableType);
	}

	public static final VariableType getVariableTypeFromLength(CartesianMesh mesh, int dataLength) {
		VariableType result = null;
		if (mesh.getDataLength(VariableType.VOLUME) == dataLength) {
			result = VariableType.VOLUME;
		} else if (mesh.getDataLength(VariableType.MEMBRANE) == dataLength) {
			result = VariableType.MEMBRANE;
		} else if (mesh.getDataLength(VariableType.CONTOUR) == dataLength) {
			result = VariableType.CONTOUR;
		} else if (mesh.getDataLength(VariableType.VOLUME_REGION) == dataLength) {
			result = VariableType.VOLUME_REGION;
		} else if (mesh.getDataLength(VariableType.MEMBRANE_REGION) == dataLength) {
			result = VariableType.MEMBRANE_REGION;
		} else if (mesh.getDataLength(VariableType.CONTOUR_REGION) == dataLength) {
			result = VariableType.CONTOUR_REGION;
		}
		return result;
	}


	public static String getDefaultFieldDataFileNameForSimulation(FieldFunctionArguments fieldFuncArgs) throws ExpressionException {
		return fieldFuncArgs.getUniqueID() + SimDataConstants.FIELDDATARESAMP_EXTENSION;
	}

}
