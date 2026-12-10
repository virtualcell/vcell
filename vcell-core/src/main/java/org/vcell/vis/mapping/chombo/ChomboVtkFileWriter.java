package org.vcell.vis.mapping.chombo;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;

import org.vcell.util.DataAccessException;
import org.vcell.util.FileUtils;
import org.vcell.util.ISize;
import org.vcell.vis.chombo.ChomboBox;
import org.vcell.vis.chombo.ChomboDataset;
import org.vcell.vis.chombo.ChomboDataset.ChomboCombinedVolumeMembraneDomain;
import org.vcell.vis.chombo.ChomboLevel;
import org.vcell.vis.chombo.ChomboMembraneVarData;
import org.vcell.vis.chombo.ChomboMesh;
import org.vcell.vis.chombo.ChomboMeshData;
import org.vcell.vis.io.ChomboFileReader;
import org.vcell.vis.io.ChomboFiles;
import org.vcell.vis.io.ChomboFiles.ChomboFileEntry;
import org.vcell.vis.io.VtuFileContainer;
import org.vcell.vis.io.VtuFunctionNotEvaluatedException;
import org.vcell.vis.io.VtuVarInfo;
import org.vcell.vis.io.VtuVarInfo.DataType;
import org.vcell.vis.vismesh.thrift.ChomboIndexData;
import org.vcell.vis.vismesh.thrift.ChomboSurfaceIndex;
import org.vcell.vis.vismesh.thrift.ChomboVolumeIndex;
import org.vcell.vis.vismesh.thrift.VisMesh;
import org.vcell.vis.vtk.VisMeshUtils;
import org.vcell.vis.vtk.VtkService;

import cbit.vcell.math.MathException;
import cbit.vcell.math.ReservedVariable;
import cbit.vcell.math.VariableType.VariableDomain;
import cbit.vcell.parser.ASTFuncNode.FunctionType;
import cbit.vcell.parser.DivideByZeroException;
import cbit.vcell.parser.Expression;
import cbit.vcell.parser.ExpressionBindingException;
import cbit.vcell.parser.ExpressionException;
import cbit.vcell.parser.FunctionInvocation;
import cbit.vcell.parser.SimpleSymbolTable;
import cbit.vcell.simdata.DataIdentifier;
import cbit.vcell.simdata.OutputContext;
import cbit.vcell.simdata.VCData;
import cbit.vcell.solver.AnnotatedFunction;

public class ChomboVtkFileWriter {
	
	public static final String MEMBRANE_DOMAIN_SUFFIX = "_Membrane";

	public interface ProgressListener {
		public void progress(double percentDone);
	}
	
	public static class SimpleChomboCellIndices implements ChomboCellIndices {
		public final int boxLevel;
		public final int boxNumber;
		public final int boxIndex;
		public SimpleChomboCellIndices(int boxLevel, int boxNumber, int boxIndex){
			this.boxLevel = boxLevel;
			this.boxNumber = boxNumber;
			this.boxIndex = boxIndex;
		}
		
		@Override
		public int getLevel() {
			return boxLevel;
		}
		@Override
		public int getBoxNumber() {
			return boxNumber;
		}
		@Override
		public int getBoxIndex() {
			return boxIndex;
		}
	}

	public static class SimpleChomboVisMembraneIndex implements ChomboVisMembraneIndex {
		public final int membraneIndex;
		
		public SimpleChomboVisMembraneIndex(int membraneIndex){
			this.membraneIndex = membraneIndex;
		}
		
		@Override
		public int getChomboIndex() {
			return membraneIndex;
		}
	}

	public File[] writeVtuExportFiles(ChomboFiles chomboFiles, File destinationDirectory, ProgressListener progressListener) throws Exception{
		throw new RuntimeException("VTK export not implemnented");
//		if (destinationDirectory==null || !destinationDirectory.isDirectory()){
//			throw new RuntimeException("destinationDirectory '"+destinationDirectory+" not valid");
//		}
//		ArrayList<File> files = new ArrayList<File>();
//		int numFiles = chomboFiles.getDomains().size() * chomboFiles.getTimeIndices().size();
//		HashMap<String, VisMesh> domainMeshMap = new HashMap<String, VisMesh>();
//		int filesProcessed = 0;
//		for (int timeIndex : chomboFiles.getTimeIndices()){
//			ChomboDataset chomboDataset = ChomboFileReader.readDataset(chomboFiles,timeIndex);
//			for (ChomboDomain chomboDomain : chomboDataset.getDomains()){
//				ChomboMeshData chomboMeshData = chomboDomain.getChomboMeshData();
//				ChomboMeshMapping chomboMeshMapping = new ChomboMeshMapping();
//				VisMesh visMesh = domainMeshMap.get(chomboDomain.getName());
//				if (visMesh == null){
//					visMesh = chomboMeshMapping.fromMeshData(chomboMeshData, chomboDomain);
//					domainMeshMap.put(chomboDomain.getName(),visMesh);
//				}
//				
//				boolean bMembrane = false;
//				VisDomain visDomain = new VisDomain(chomboDomain.getName(),visMesh);
//				File file = new File(destinationDirectory,chomboFiles.getCannonicalFilePrefix(visDomain.getName(),timeIndex)+".vtu");
//				VtkGridUtils.writeChomboVolumeVtkGrid(visDomain,file);
//				files.add(file);
//				
//				if (chomboMeshData.getMembraneVarData().size() > 0)
//				{
//					bMembrane = true;
//					String filename = chomboFiles.getSimID() + "_" + chomboFiles.getJobIndex() + "_VCellVariableSolution_" + String.format("%06d",timeIndex);
//					File memVtuFile = new File(destinationDirectory,filename+".vtu");
//					File memfile = new File(destinationDirectory,filename+".vtu");
//					VtkGridUtils.writeChomboMembraneVtkGrid(visDomain, memVtuFile);
//					files.add(memfile);
//				}
//
//				filesProcessed++;
//				if (progressListener!=null){
//					progressListener.progress(((double)filesProcessed)/numFiles);
//				}
//			}
//		}
//		return files.toArray(new File[0]);
//
	}

	public double[] getVtuMeshData(ChomboFiles chomboFiles, OutputContext outputContext, File destinationDirectory, double time, VtuVarInfo var, int timeIndex) throws Exception {
		
		ChomboDataset chomboDataset = ChomboFileReader.readDataset(chomboFiles,chomboFiles.getTimeIndices().get(timeIndex));
		String domainName = var.domainName;
		ChomboCombinedVolumeMembraneDomain chomboCombinedVolumeMembraneDomain = chomboDataset.getDomainFromVolumeOrMembraneName(domainName);
		ChomboMeshData chomboMeshData = chomboCombinedVolumeMembraneDomain.getChomboMeshData();
		
		File chomboIndexDataFile = getChomboIndexDataFileName(destinationDirectory, chomboFiles, domainName);
		if (!chomboIndexDataFile.exists()){
			writeEmptyMeshFiles(chomboFiles, destinationDirectory, null);
		}
		
		double data[] = null;
		
		switch (var.variableDomain){
		
			case VARIABLEDOMAIN_CONTOUR:{
				break;
			}
			case VARIABLEDOMAIN_MEMBRANE: {
				if (var.functionExpression!=null){
					// getMembraneCellData answered zeros for a name it does not store: a function was silently all 0
					throw new VtuFunctionNotEvaluatedException("membrane function '"+var.name+"' is not evaluated on Chombo VTU meshes");
				}
				ChomboIndexData chomboIndexData = VisMeshUtils.readChomboIndexData(chomboIndexDataFile);
				List<ChomboVisMembraneIndex> cellIndices = new ArrayList<ChomboVisMembraneIndex>();
				for (ChomboSurfaceIndex chomboSurfaceIndex : chomboIndexData.chomboSurfaceIndices){
					cellIndices.add(new SimpleChomboVisMembraneIndex(chomboSurfaceIndex.index));
				}
				data = chomboMeshData.getMembraneCellData(var.name, cellIndices);
				break;
			}
			case VARIABLEDOMAIN_NONSPATIAL:{
				break;
			}
			case VARIABLEDOMAIN_POSTPROCESSING:{
				break;
			}
			case VARIABLEDOMAIN_UNKNOWN:{
				break;
			}
			case VARIABLEDOMAIN_VOLUME: {
				ChomboIndexData chomboIndexData = VisMeshUtils.readChomboIndexData(chomboIndexDataFile);
				List<ChomboCellIndices> cellIndices = new ArrayList<ChomboCellIndices>();
				for (ChomboVolumeIndex chomboVolIndex : chomboIndexData.getChomboVolumeIndices()){
					cellIndices.add(new SimpleChomboCellIndices(chomboVolIndex.getLevel(), chomboVolIndex.getBoxNumber(), chomboVolIndex.getBoxIndex()));
				}
				if (var.functionExpression!=null){
					data = evaluateFunction(var, chomboDataset, chomboMeshData, cellIndices, time);
				}else{
					data = chomboMeshData.getVolumeCellData(var.name, cellIndices);
				}
				break;
			}
			default:{
				throw new RuntimeException("unsupported variable type "+var.variableDomain.name()+" for variable "+var.name);
			}
		}
		
		return data;
	}

	/**
	 * Evaluates the volume function {@code var} at each cell of {@code cellIndices} (cells of {@code chomboMeshData}'s
	 * domain), as the cartesian path does ({@code DataSetControllerImpl.evaluateFunction}) on a Chombo mesh:
	 * <ul>
	 * <li>a variable stored in this domain (or a built-in such as {@code level}) is its value in the cell;</li>
	 * <li>{@code x}, {@code y}, {@code z} are the cell's centre, {@code origin + (i + 1/2)·extent/N} on the cell's
	 * level, as {@code CartesianMeshChombo.getCoordinate}; {@code t} is {@code time};</li>
	 * <li>a variable stored only in another domain is NaN, as the cartesian path's Chombo data is outside its
	 * domain.</li>
	 * </ul>
	 * Functions of other functions arrive substituted ({@code DataSetControllerImpl.getVtuMeshData}). Anything else
	 * (a name that is not a variable of these results, or a function call such as {@code vcRegionVolume} or a field) is
	 * a {@link VtuFunctionNotEvaluatedException}: such a function has no values on the VTU mesh.
	 */
	static double[] evaluateFunction(VtuVarInfo var, ChomboDataset chomboDataset, ChomboMeshData chomboMeshData,
			List<? extends ChomboCellIndices> cellIndices, double time)
			throws ExpressionException, ExpressionBindingException, DivideByZeroException {

		Expression exp = new Expression(var.functionExpression);
		for (FunctionInvocation fi : exp.getFunctionInvocations(null)){
			if (fi.getFunctionId() == FunctionType.USERDEFINED){
				throw new VtuFunctionNotEvaluatedException("function '"+var.name+"' calls "+fi.getFunctionName()
						+"(), which is not evaluated on Chombo VTU meshes");
			}
		}
		String[] symbols = exp.getSymbols();
		if (symbols == null){
			symbols = new String[0];
		}
		double[][] symbolData = new double[symbols.length][];
		for (int s=0;s<symbols.length;s++){
			symbolData[s] = symbolValues(var, symbols[s], chomboDataset, chomboMeshData, cellIndices, time);
		}
		SimpleSymbolTable symbolTable = new SimpleSymbolTable(symbols);
		exp.bindExpression(symbolTable);
		double[] values = new double[symbols.length];
		double[] functionData = new double[cellIndices.size()];
		for (int c=0;c<cellIndices.size();c++){
			for (int s=0;s<symbols.length;s++){
				values[s] = symbolData[s][c];
			}
			functionData[c] = exp.evaluateVector(values);
		}
		return functionData;
	}

	private static double[] symbolValues(VtuVarInfo var, String symbol, ChomboDataset chomboDataset, ChomboMeshData chomboMeshData,
			List<? extends ChomboCellIndices> cellIndices, double time) {
		if (chomboMeshData.hasVolumeData(symbol)){
			return chomboMeshData.getVolumeCellData(symbol, cellIndices);
		}
		double[] data = new double[cellIndices.size()];
		if (symbol.equals(ReservedVariable.TIME.getName())){
			Arrays.fill(data, time);
			return data;
		}
		int axis = symbol.equals(ReservedVariable.X.getName()) ? 0
				: symbol.equals(ReservedVariable.Y.getName()) ? 1
				: symbol.equals(ReservedVariable.Z.getName()) ? 2 : -1;
		if (axis >= 0){
			ChomboMesh chomboMesh = chomboMeshData.getMesh();
			double origin = axis == 0 ? chomboMesh.getOrigin().x : axis == 1 ? chomboMesh.getOrigin().y : chomboMesh.getOrigin().z;
			double extent = axis == 0 ? chomboMesh.getExtent().x : axis == 1 ? chomboMesh.getExtent().y : chomboMesh.getExtent().z;
			// the number of cells along the axis on each level (getSize walks the level's boxes)
			int[] levelSizes = new int[chomboMesh.getNumLevels()];
			for (int l=0;l<levelSizes.length;l++){
				ISize levelSize = chomboMesh.getLevel(l).getSize();
				levelSizes[l] = axis == 0 ? levelSize.getX() : axis == 1 ? levelSize.getY() : levelSize.getZ();
			}
			for (int c=0;c<cellIndices.size();c++){
				ChomboCellIndices cell = cellIndices.get(c);
				ChomboLevel level = chomboMesh.getLevel(cell.getLevel());
				ChomboBox box = level.getBoxes().get(cell.getBoxNumber());
				// a box's cells are numbered x fastest, then y, then z (ChomboLevel.getCovering)
				int numX = box.getMaxX() - box.getMinX() + 1;
				int numY = box.getMaxY() - box.getMinY() + 1;
				int boxIndex = cell.getBoxIndex();
				int index = axis == 0 ? box.getMinX() + boxIndex % numX
						: axis == 1 ? box.getMinY() + (boxIndex / numX) % numY
						: box.getMinZ() + boxIndex / (numX * numY);
				data[c] = (index + 0.5) * extent / levelSizes[cell.getLevel()] + origin;
			}
			return data;
		}
		for (ChomboCombinedVolumeMembraneDomain other : chomboDataset.getCombinedVolumeMembraneDomains()){
			if (other.getChomboMeshData() != chomboMeshData && other.getChomboMeshData().hasVolumeData(symbol)){
				Arrays.fill(data, Double.NaN);
				return data;
			}
		}
		throw new VtuFunctionNotEvaluatedException("function '"+var.name+"' uses '"+symbol
				+"', which is not a variable of these results, so it is not evaluated on Chombo VTU meshes");
	}

	public VtuVarInfo[] getVtuVarInfos(ChomboFiles chomboFiles,	OutputContext outputContext, VCData vcData) throws DataAccessException, IOException {
		//
		// read the time=0 chombo dataset into memory to get the var names (probably a more efficient way of doing this).
		//
		ChomboDataset chomboDataset;
		try {
			int timeIndex = 0;
			chomboDataset = ChomboFileReader.readDataset(chomboFiles,chomboFiles.getTimeIndices().get(timeIndex));
		} catch (Exception e) {
			throw new DataAccessException("failed to read chombo dataset: "+e.getMessage(),e);
		}
		
		DataIdentifier[] dataIdentifiers = vcData.getVarAndFunctionDataIdentifiers(outputContext);
		for (DataIdentifier di : dataIdentifiers){
			System.out.println(((di.getDomain()!=null)?di.getDomain().getName():"none")+"::"+di.getName()+"-"+di.getVariableType());
		}

		//
		// for each ChomboDomain get list of built-in (mesh) variables, component (regular) volume variables, and Membrane Variables (still tied to the volume).
		//
		ArrayList<VtuVarInfo> varInfos = new ArrayList<VtuVarInfo>();
		for (ChomboCombinedVolumeMembraneDomain chomboCombinedVolumeMembraneDomain : chomboDataset.getCombinedVolumeMembraneDomains()){
			ChomboMeshData chomboMeshData = chomboCombinedVolumeMembraneDomain.getChomboMeshData();
			
			//
			// process Volume variables for this combined domain (chombo stores membrane data with volume)
			//
			{
			String volumeDomainName = chomboCombinedVolumeMembraneDomain.getVolumeDomainName();
			VariableDomain volVariableDomain = VariableDomain.VARIABLEDOMAIN_VOLUME;
			for (String builtinVarName : chomboMeshData.getVolumeBuiltinNames()){
				String varName = builtinVarName;
				String displayName = "("+volumeDomainName+")  "+varName;
				String expressionString = null;
				boolean bMeshVariable = true;
				varInfos.add(new VtuVarInfo(varName, displayName, volumeDomainName, volVariableDomain, expressionString, DataType.CellData, bMeshVariable));
			}
			for (String componentVarName : chomboMeshData.getVisibleVolumeDataNames()){
				String varName = componentVarName;
				String displayName = "("+volumeDomainName+")  "+varName;
				String expressionString = null;
				boolean bMeshVariable = false;
				varInfos.add(new VtuVarInfo(varName, displayName, volumeDomainName, volVariableDomain, expressionString, DataType.CellData, bMeshVariable));
			}
			for (DataIdentifier dataID : dataIdentifiers){
				if (dataID.isVisible() 
						&& dataID.getVariableType().getVariableDomain() == VariableDomain.VARIABLEDOMAIN_VOLUME
						&& (dataID.getDomain()==null || dataID.getDomain().getName().equals(volumeDomainName))){
					String displayName = "("+volumeDomainName+")  "+dataID.getDisplayName();
					String expressionString = null;
					AnnotatedFunction f = vcData.getFunction(outputContext, dataID.getName());
					if (f!=null){
						expressionString = f.getExpression().infix();
					}
					boolean bMeshVar = false;
					varInfos.add(new VtuVarInfo(dataID.getName(), displayName, volumeDomainName, volVariableDomain, expressionString, DataType.CellData, bMeshVar));
				}
			}
			}
			
			//
			// process membrane variables for this combined domain (chombo stores membrane data with volume)
			//
			{
			String memDomainName = chomboCombinedVolumeMembraneDomain.getMembraneDomainName();
			VariableDomain memVariableDomain = VariableDomain.VARIABLEDOMAIN_MEMBRANE;
			for (ChomboMembraneVarData membraneVarData : chomboMeshData.getMembraneVarData()){
				String varName = membraneVarData.getName();
				String displayName = "("+membraneVarData.getDomainName()+")  "+varName;
				String expressionString = null;
				boolean bMeshVariable = false;
				varInfos.add(new VtuVarInfo(varName, displayName, memDomainName, memVariableDomain, expressionString, DataType.CellData, bMeshVariable));
			}
			for (String builtinVarName : chomboMeshData.getMembraneBuiltinNames()){
				String varName = builtinVarName;
				String displayName = "("+memDomainName+")  "+varName;
				String expressionString = null;
				boolean bMeshVariable = true;
				varInfos.add(new VtuVarInfo(varName, displayName, memDomainName, memVariableDomain, expressionString, DataType.CellData, bMeshVariable));
			}
			for (DataIdentifier dataID : dataIdentifiers){
				if (dataID.isVisible() 
						&& dataID.getVariableType().getVariableDomain() == VariableDomain.VARIABLEDOMAIN_MEMBRANE
						&& (dataID.getDomain()==null || dataID.getDomain().getName().equals(memDomainName))){
					String displayName = "("+memDomainName+")  "+dataID.getDisplayName();
					String expressionString = null;
					AnnotatedFunction f = vcData.getFunction(outputContext, dataID.getName());
					if (f!=null){
						expressionString = f.getExpression().infix();
					}
					boolean bMeshVar = false;
					varInfos.add(new VtuVarInfo(dataID.getName(), displayName, memDomainName, memVariableDomain, expressionString, DataType.CellData, bMeshVar));
				}
			}
			}
		}
		return varInfos.toArray(new VtuVarInfo[0]);
	}
	
	private File getVtuMeshFileName(File directory, ChomboFiles chomboFiles, String domainName) {
		return new File(directory,chomboFiles.getCannonicalFilePrefix(domainName)+".vtu");
	}
	
	private File getChomboIndexDataFileName(File directory, ChomboFiles chomboFiles, String domainName) {
		return new File(directory,chomboFiles.getCannonicalFilePrefix(domainName)+".chomboindex");
	}
	
	public VtuFileContainer getEmptyVtuMeshFiles(ChomboFiles chomboFiles, File destinationDirectory) throws IOException, MathException, DataAccessException, InterruptedException {
		//
		// find mesh for each file at time 0
		//
		List<ChomboFileEntry> chomboFileEntries = chomboFiles.getEntries(0);
		ArrayList<File> meshFiles = new ArrayList<File>();
		ArrayList<String> domains = new ArrayList<String>();
		//
		// look at domains returned from chomboFiles (volume domains only) and check for existence of corresponding volume mesh files.
		//
		boolean bMeshFileMissing = false;
		for (ChomboFileEntry cfe : chomboFileEntries){
			File volumeMeshFile = getVtuMeshFileName(destinationDirectory, chomboFiles, cfe.getVolumeDomainName());
			meshFiles.add(volumeMeshFile);
			domains.add(cfe.getVolumeDomainName());
			if (!volumeMeshFile.exists()){
				bMeshFileMissing = true;
			}
		}
		
		//
		// if any volume mesh files are missing, need to force write of all mesh files (both volume and membrane)
		//
		if (bMeshFileMissing){
			writeEmptyMeshFiles(chomboFiles, destinationDirectory, null);
		}
		
		//
		// all mesh files (volume and membrane) are assumed to already exist at this point.
		// if a membrane mesh file is not found, than it doesn't exist, if it is found add it to the list.
		//
		for (ChomboFileEntry cfe : chomboFileEntries){
			String membraneDomainName = cfe.getMembraneDomainName();
			File membraneMeshFile = getVtuMeshFileName(destinationDirectory, chomboFiles, membraneDomainName);
			if (membraneMeshFile.exists()){
				meshFiles.add(membraneMeshFile);
				domains.add(membraneDomainName);
			}
		}

		//
		// for all mesh files (volume and membrane) make a VtuMesh entry (with domainName and file contents).
		//
		VtuFileContainer vtuFileContainer = new VtuFileContainer();
		for (int i=0;i<meshFiles.size();i++){
			byte[] vtuMeshFileContents = FileUtils.readByteArrayFromFile(meshFiles.get(i));
			vtuFileContainer.addVtuMesh(new VtuFileContainer.VtuMesh(domains.get(i), 0.0, vtuMeshFileContents));
		}
		return vtuFileContainer;
	}

	public File[] writeEmptyMeshFiles(ChomboFiles chomboFiles, File destinationDirectory, ProgressListener progressListener) throws IOException, MathException, DataAccessException, InterruptedException {
		ArrayList<File> meshFiles = new ArrayList<File>();
		int timeIndex = 0;
		
		HashMap<String, VisMesh> domainMeshMap = new HashMap<String, VisMesh>();
		ChomboDataset chomboDataset;
		try {
			chomboDataset = ChomboFileReader.readDataset(chomboFiles,chomboFiles.getTimeIndices().get(timeIndex));
		} catch (Exception e) {
			throw new DataAccessException("failed to read Chombo Dataset: "+e.getMessage(),e);
		}
		for (ChomboCombinedVolumeMembraneDomain chomboCombinedVolumeMembraneDomain : chomboDataset.getCombinedVolumeMembraneDomains()){
			ChomboMeshData chomboMeshData = chomboCombinedVolumeMembraneDomain.getChomboMeshData();
			ChomboMeshMapping chomboMeshMapping = new ChomboMeshMapping();
			VisMesh visMesh = domainMeshMap.get(chomboCombinedVolumeMembraneDomain.getVolumeDomainName());
			if (visMesh == null){
				visMesh = chomboMeshMapping.fromMeshData(chomboMeshData, chomboCombinedVolumeMembraneDomain);
				domainMeshMap.put(chomboCombinedVolumeMembraneDomain.getVolumeDomainName(),visMesh);
			}
			String volumeDomainName = chomboCombinedVolumeMembraneDomain.getVolumeDomainName();
			
			//
			// write volume mesh file
			//
			{
			File volumeMeshFile = getVtuMeshFileName(destinationDirectory, chomboFiles, volumeDomainName);
			File chomboIndexDataFile = getChomboIndexDataFileName(destinationDirectory, chomboFiles, volumeDomainName);
			VtkService.getInstance().writeChomboVolumeVtkGridAndIndexData(visMesh, volumeDomainName, volumeMeshFile, chomboIndexDataFile);
			meshFiles.add(volumeMeshFile);
			}
						
			if (chomboMeshData.getMembraneVarData().size() > 0)	{
				//
				// write membrane mesh file
				//
				String membraneDomainName = chomboCombinedVolumeMembraneDomain.getMembraneDomainName();
				
				File membraneMeshFile = getVtuMeshFileName(destinationDirectory, chomboFiles, membraneDomainName);
				File membraneIndexDataFile = getChomboIndexDataFileName(destinationDirectory, chomboFiles, membraneDomainName);
				VtkService.getInstance().writeChomboMembraneVtkGridAndIndexData(visMesh, membraneDomainName, membraneMeshFile, membraneIndexDataFile);
				meshFiles.add(membraneMeshFile);
			}
		}
		return meshFiles.toArray(new File[0]);
	}

}
