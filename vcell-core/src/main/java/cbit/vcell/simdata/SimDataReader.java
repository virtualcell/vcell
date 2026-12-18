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

import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipFile;
import org.vcell.util.DataAccessException;

import java.io.*;
import java.util.Arrays;
import java.util.zip.ZipEntry;


/**
 * Insert the type's description here.
 * Creation date: (10/24/2004 3:33:16 PM)
 * @author: Frank Morgan
 */
public class SimDataReader{

	private static final int INDEX_ORIGINAL_POSITION = 0;
	private static final int INDEX_VALUE = 1;
	
	private double[] times;
	private boolean[] wantsThisTime;
	private String[] zipFilenNames;
	private String[] simDataFileNames;
	private String[] varNames;
	private int[][] varIndexes;
	private int masterTimeIndex = 0;
	private long masterStreamIndex = 0;
	private org.apache.commons.compress.archivers.zip.ZipFile currentZipFile = null;
	/** The zip of the current saved time (finite volume): stored entries whose skips seek ({@link SimDataZip}). */
	private SimDataZip currentSimDataZip = null;
	private String currentZipFileName = null;
	/** The last saved time asked for: no zip past it is opened (-1: none asked for). */
	private int lastWantedTimeIndex = -1;
	private DataInputStream dis = null;
	long[][][] sortedVarIndexes = null;

	private int[][][] reMapper;
	private boolean isChombo = false;

	private ReorderVarIndexes rvi = new ReorderVarIndexes();

	/**
	 * The values one buffered read takes from a saved time's file: 8 KB, the {@link java.io.BufferedInputStream} over
	 * the entry, filled from the position a skip left (a skip past the buffer seeks, {@link SimDataZip}).
	 */
	public static final int PAGE_VALUES = 1024;

	/**
	 * The values one pass of this reader takes from one saved time's file to read one variable at {@code indexes}: a
	 * page for the file's headers, then a page at each index the previous page does not hold (indices sorted, as
	 * {@link #order} sorts them). The pages are what is read from storage, so this is the read's own measure, whatever
	 * the mesh's size (docs/api-v2-time-series-design.md §5.2). For a file of a few blocks (one header page).
	 */
	public static long valuesRead(int[] indexes) {
		return valuesRead(indexes, 1);
	}

	/**
	 * {@link #valuesRead(int[])} for a file of {@code blocks} variables: its headers (44 bytes and 136 a block) take
	 * more than one page beyond ~60 blocks.
	 */
	public static long valuesRead(int[] indexes, int blocks) {
		int[] sorted = indexes.clone();
		Arrays.sort(sorted);
		long headerBytes = 44L + 136L * Math.max(blocks, 0);
		long pages = Math.max(1, (headerBytes + 8L * PAGE_VALUES - 1) / (8L * PAGE_VALUES));   // the file and block headers
		long covered = -1;
		for (int index : sorted) {
			if (index > covered) {
				pages++;
				covered = (long) index + PAGE_VALUES - 1;
			}
		}
		return pages * PAGE_VALUES;
	}
	private class ReorderVarIndexes implements java.util.Comparator<long[]>{
		public int compare(long[] o1, long[] o2){
			long[] temp1 = (long[])o1;
			long[] temp2 = (long[])o2;
			return (int)(temp1[1]-temp2[1]);
		}
	};

/**
 * Insert the method's description here.
 * Creation date: (10/24/2004 3:34:31 PM)
 */
public SimDataReader(boolean[] argWantsThisTime,double[] argTimes,String[] argZipFileNames,String[] argSimDataFileNames,
	String[] argVarNames,int[][] argVarIndexes, boolean isChombo){

	// ZipFiles must be stored uncompressed,unencrypted
	// argVarNames can be in any order and with duplicate names
	// argVarIndexes can be in any order and with duplicates
	
	if(argTimes.length != argWantsThisTime.length || (argZipFileNames != null && argTimes.length != argZipFileNames.length) || argTimes.length != argSimDataFileNames.length){
		throw new RuntimeException("WantsTime,Times,ZipFileNames and SimDataNames must be same length");
	}
	
	if(argVarNames.length != argVarIndexes.length){
		throw new RuntimeException("VarNames and VarIndexs must be same length");
	}
	
	times = argTimes;
	wantsThisTime = argWantsThisTime;
	for (int i = argWantsThisTime.length - 1; i >= 0; i--) {
		if (argWantsThisTime[i]) {
			lastWantedTimeIndex = i;
			break;
		}
	}
	zipFilenNames = argZipFileNames;
	simDataFileNames = argSimDataFileNames;
	this.isChombo = isChombo;

	if (isChombo)
	{
		// no need to order for chombo dataset
		varNames = argVarNames;
		varIndexes = argVarIndexes;
	}
	else
	{
		order(argVarNames,argVarIndexes);
	}
}


/**
 * Insert the method's description here.
 * Creation date: (10/27/2004 1:48:40 PM)
 */
public void close(){

	String error = "";
	if(currentSimDataZip != null){
		try{
			currentSimDataZip.close();
		}catch(IOException e){
			error+= "Error closing zipfile "+currentZipFileName+"\n"+(e.getMessage() != null?e.getMessage():e.getClass().getName());
		}
		currentSimDataZip = null;
		currentZipFileName = null;
	}
	if(currentZipFile != null){
		try{
			currentZipFile.close();
			currentZipFile = null;
			currentZipFileName = null;
		}catch(IOException e){
			error+= "Error closing zipfile "+currentZipFileName.toString()+"\n"+(e.getMessage() != null?e.getMessage():e.getClass().getName());
		}
	}
	
	if(dis != null){
		try{
			dis.close();
			dis = null;
		}catch(IOException e){
			error+="Error closing dataInputStream\n"+(error.length() != 0?"\n":"")+(e.getMessage() != null?e.getMessage():e.getClass().getName());
		}
	}
	if(error.length() != 0){
		throw new RuntimeException(error);
	}
}

	/**
 * Insert the method's description here.
 * Creation date: (10/26/2004 10:18:50 AM)
 */
public void getNextDataAtCurrentTime(double[][] returnValues) throws IOException, DataAccessException {
	if (isChombo) {
		try {
			if (zipFilenNames == null || zipFilenNames[masterTimeIndex] == null) {
				return;
			}
			if (!wantsThisTime[masterTimeIndex]) {
				// a time not asked for is not read (its HDF5 file was copied out for nothing before)
				++ masterTimeIndex;
				if (!hasMoreData()) {
					close();
				}
				return;
			}
			if (currentZipFile == null || !currentZipFileName.equals(zipFilenNames[masterTimeIndex])) {
				close();
				currentZipFile = DataSet.openZipFile(new File(zipFilenNames[masterTimeIndex]));
				currentZipFileName=zipFilenNames[masterTimeIndex];
			}
			ChomboSimDataReader.getNextDataAtCurrentTimeChombo(returnValues, currentZipFile, varNames, varIndexes, simDataFileNames, masterTimeIndex);
			++ masterTimeIndex;
			if (masterTimeIndex >= times.length) {
				close();
			}
		} catch (Exception e) {
			throw new DataAccessException(e.getMessage(), e);
		}
	} else {
		getNextDataAtCurrentTime0(returnValues);
	}
}

private void getNextDataAtCurrentTime0(double[][] returnValues) throws IOException,DataAccessException{
	
	if(masterTimeIndex >= times.length){
		throw new RuntimeException("No More Time Data");
	}

//	long currentTimeIndex = masterTimeIndex;

//long beginTime = System.currentTimeMillis();

	try{

		//Setup the proper DataInputStream
		String currentSimDataFileName = simDataFileNames[masterTimeIndex];
		// a zip is opened only for a time asked for (every zip of the results was opened before, whatever the window)
		if(zipFilenNames != null && zipFilenNames[masterTimeIndex] != null){
			if(wantsThisTime[masterTimeIndex]){
				if(currentSimDataZip == null || !currentZipFileName.equals(zipFilenNames[masterTimeIndex])){
					if(currentSimDataZip != null){
						currentSimDataZip.close();
						currentSimDataZip = null;
						currentZipFileName=null;
					}
					currentSimDataZip = SimDataZip.open(new File(zipFilenNames[masterTimeIndex]));
					currentZipFileName=zipFilenNames[masterTimeIndex];
				}
				if(dis != null){dis.close();dis = null;}
				ZipArchiveEntry ze = currentSimDataZip.getEntry(currentSimDataFileName);
				// buffered as ZipFile's own stream was (8 KB); a skip past the buffer seeks
				dis = new java.io.DataInputStream(new java.io.BufferedInputStream(currentSimDataZip.getInputStream(ze)));
			}
		}else if(wantsThisTime[masterTimeIndex]){
			File file = new File(currentSimDataFileName);
			FileInputStream fis = new java.io.FileInputStream(file);
			dis = new java.io.DataInputStream(new java.io.BufferedInputStream(fis));
		}

//long entryTime = System.currentTimeMillis();
//System.out.println("Time for Entry="+(entryTime-beginTime));

		if(wantsThisTime[masterTimeIndex]){
			masterStreamIndex = 0;
			// Read the SimDataHeader and SimdataBlock Info
			FileHeader fileHeader = readFileHeader(dis);//This will fail if mis-aligned in stream
//System.out.println(currentSimDataFileName+" numBlocks="+fileHeader.numBlocks);
			DataBlock[] dataBlockList = new DataBlock[fileHeader.numBlocks];
			for (int j = 0; j < fileHeader.numBlocks; j++) {
				DataBlock dataBlock = new DataBlock();
				incrementStreamCounts(dataBlock.readBlockHeader(dis));//This will fail if mis-aligned in stream
//System.out.println("varName="+dataBlock.getVarName()+" Offset="+dataBlock.getDataOffset()+" type="+dataBlock.getVariableTypeInteger());
				dataBlockList[j] = dataBlock;
			}
			
//long blockTime = System.currentTimeMillis();
//System.out.println("Time for Blocks="+(blockTime-entryTime));

			// Beginning of All SimData(Blocks) (All doubles) check DataBlocks in order (Always move forward in stream)
			int variableFoundCount = 0;
			for(int j=0;j<dataBlockList.length;j+= 1){
				boolean isBlockIndexAligned = false;
				// See if current block is a variable we want
				for(int k=0;k<varNames.length;k+= 1){
					if(varNames[k].equals(dataBlockList[j].getVarName())){
						variableFoundCount+= 1;
						// Align to beginning of current block
						if(!isBlockIndexAligned){
							skip(dis,dataBlockList[j].getDataOffset()-masterStreamIndex);
							isBlockIndexAligned = true;
						}
						double val = 0;
						for(int l=0;l<varIndexes[k].length;l+= 1){
							long skip = (sortedVarIndexes[k][l][INDEX_VALUE] - (l>0?sortedVarIndexes[k][l-1][INDEX_VALUE]:0));
							// If current data offset was same as last, re-use val
							if((l==0) || (skip != 0)){
								// Align to desired data index
								skip(dis,(l==0?skip:skip-1)*8);
								val = dis.readDouble();
								incrementStreamCounts(8);
							}
							// Store value in original order
							int unSortedVarIndex = (int)sortedVarIndexes[k][l][INDEX_ORIGINAL_POSITION];
							int reMappedVarNameIndex =  reMapper[k][unSortedVarIndex][0];
							int reMappedVarIndexIndex = reMapper[k][unSortedVarIndex][1];
//System.out.println("k="+k+" l="+l+" uvi="+unSortedVarIndex+" rvni="+reMappedVarNameIndex+" rmvii="+reMappedVarIndexIndex);
							returnValues[reMappedVarNameIndex][reMappedVarIndexIndex] = val;
//System.out.println("var="+varNames[k]+" sortindex="+l+
//" unsortindex="+sortedVarIndexes[k][l][INDEX_ORIGINAL_POSITION]+" index="+sortedVarIndexes[k][l][INDEX_VALUE]+" val="+val);
						}
					}
				}
			}
			if(variableFoundCount != varNames.length){
				throw new DataAccessException(this.getClass().getName()+".getNextDataAtCurrentTime: At least 1 variable name was not found in Datablock list");
			}
//long dataTime = System.currentTimeMillis();
//System.out.println("Time for data="+(dataTime-blockTime)+"\n");

		}

		if(dis != null){dis.close();dis = null;}
		
		masterTimeIndex+= 1;
		
		if(!hasMoreData()){
			close();
		}
		
//long totalTime = System.currentTimeMillis();
//System.out.println("Total Time="+(totalTime-beginTime));
		
	}catch(Throwable e){
		close();
		throw new RuntimeException("Error reading SimData: "+(e.getMessage() != null?e.getMessage():e.getClass().getName()));
	}
}


/**
 * Insert the method's description here.
 * Creation date: (10/27/2004 6:43:22 PM)
 * @return boolean
 */
public boolean hasMoreData(){
	
	// no time after the last one asked for is visited (its zip was opened for nothing before)
	boolean bHasMoreData = (masterTimeIndex < times.length && masterTimeIndex <= lastWantedTimeIndex);
	if(!bHasMoreData){
		close();
	}
	return bHasMoreData;
}


/**
 * Insert the method's description here.
 * Creation date: (10/26/2004 10:52:49 AM)
 * @param incr long
 */
private void incrementStreamCounts(long incr) {

	masterStreamIndex+= incr;
	//currentZipFileOffset+= incr;
	//currentSimDataOffset+= incr;
	//currentDoublesOffset+= incr;
//System.out.println("before="+(currentSimDataOffset-incr)+" delta="+incr+" after="+currentSimDataOffset);

}


/**
 * Insert the method's description here.
 * Creation date: (11/7/2004 10:26:07 AM)
 * @param argVarNames java.lang.String[]
 * @param argVarIndexes int[][]
 */
private void order(String[] argVarNames, int[][] argVarIndexes) {
	
	//Collect equal varNames indexes
	//keep record of their original order
	String[] compactVarNames = new String[0];
	int[][] compactIndexes = new int[0][];
	for(int i=0;i<argVarNames.length;i+= 1){
			int compactVarNameIndex = -1;
			for(int j=0;j<compactVarNames.length;j+= 1){
				if(compactVarNames[j].equals(argVarNames[i])){
					compactVarNameIndex = j;
					break;
				}
			}
			if(compactVarNameIndex == -1){
				String[] temp = new String[compactVarNames.length+1];
				System.arraycopy(compactVarNames,0,temp,0,compactVarNames.length);
				temp[temp.length-1] = argVarNames[i];
				compactVarNames = temp;
				compactVarNameIndex = compactVarNames.length-1;
			}
			//
			if(compactIndexes.length == compactVarNameIndex){
				int[][] temp = new int[compactIndexes.length+1][];
				for(int j=0;j<compactIndexes.length;j+= 1){
					temp[j] = compactIndexes[j];
				}
				compactIndexes = temp;
			}
			int[] temp = null;
			if(compactIndexes[compactVarNameIndex] == null){
				temp = argVarIndexes[i];
			}else{
				temp = new int[compactIndexes[compactVarNameIndex].length+argVarIndexes[i].length];
				System.arraycopy(compactIndexes[compactVarNameIndex],0,temp,0,compactIndexes[compactVarNameIndex].length);
				System.arraycopy(argVarIndexes[i],0,temp,compactIndexes[compactVarNameIndex].length,argVarIndexes[i].length);
			}
			compactIndexes[compactVarNameIndex] = temp;

			int[][][]tempreMapper = new int[compactVarNames.length][0][2];
			for(int j=0;j<compactVarNames.length;j+= 1){
				tempreMapper[j] = new int[compactIndexes[j].length][2];
				for(int k=0;k<compactIndexes[j].length;k+= 1){
					boolean isNew = (j == compactVarNameIndex) && (k >= (compactIndexes[j].length-argVarIndexes[i].length));
					if(!isNew){
						tempreMapper[j][k][0] = reMapper[j][k][0];
					}else{
						tempreMapper[j][k][0] = i;
					}
					//
					if(!isNew){
						tempreMapper[j][k][1] = reMapper[j][k][1];
					}else{
						tempreMapper[j][k][1] = k - (compactIndexes[j].length-argVarIndexes[i].length);
					}
					
				}
			}
			reMapper = tempreMapper;
			
	}
	
	varNames = compactVarNames;
	varIndexes = compactIndexes;

	// Sort indexes so only need to jump forward in SimData stream
	// keep record of their original order
	sortedVarIndexes = new long[varIndexes.length][][];
	for(int i=0;i<varIndexes.length;i+= 1){
		sortedVarIndexes[i] = new long[varIndexes[i].length][2];
		for(int j=0;j<varIndexes[i].length;j+= 1){
			sortedVarIndexes[i][j][INDEX_ORIGINAL_POSITION] = j;
			sortedVarIndexes[i][j][INDEX_VALUE] = varIndexes[i][j];
		}
		Arrays.sort(sortedVarIndexes[i],rvi);
	}
	
}


/**
 * Insert the method's description here.
 * Creation date: (10/26/2004 10:50:57 AM)
 * @return cbit.vcell.simdata.FileHeader
 * @param dis java.io.DataInputStream
 */
private FileHeader readFileHeader(DataInputStream dis) throws IOException{
	FileHeader fileHeader = new FileHeader();
	incrementStreamCounts(fileHeader.read(dis));//reads 44 bytes
	return fileHeader;
}


/**
 * Insert the method's description here.
 * Creation date: (10/25/2004 8:24:27 AM)
 * @param skipCount int
 */
private void skip(InputStream is,long skipCount) throws IOException{
	if(skipCount == 0){
		return;
	}
	
	// long: a stored entry's skip (SimDataZip) moves the position by the whole count, which may pass 2^31
	long total = 0;
	long cur = 0;

	while ((total<skipCount) && ((cur = is.skip(skipCount-total)) > 0)) {
	    total += cur;
	}

	incrementStreamCounts(total);
}
}
