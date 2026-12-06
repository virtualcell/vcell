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

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.apache.commons.io.FileUtils;
import org.apache.commons.io.IOUtils;
import org.vcell.util.CommentStringTokenizer;
import org.vcell.util.Coordinate;
import org.vcell.util.DataAccessException;
import org.vcell.util.VCAssert;
import org.vcell.util.document.User;
/**
 * This type was created in VisualAge.
 */
@SuppressWarnings("serial")
public class ParticleDataBlock implements java.io.Serializable {
	private static final long serialVersionUID = 8905861850632712277L;

	private ParticleDataInfo particleDataInfo = null;
	/**
	 * species -> coordinates map
	 */
	private Map<String, List<Coordinate> > cMap;

/**
 * SimDataBlock constructor comment.
 */
public ParticleDataBlock(User user, String simIdentifier, double time, File file, File zipFile) throws DataAccessException, IOException {
	cMap =  new HashMap<>();
	long timeStamp = read(file, zipFile);
	this.particleDataInfo = new ParticleDataInfo(user,simIdentifier,time,timeStamp);
}

/**
 * A block from positions already read, per species in the given order (the /api/v2 particles mapper rebuilds the
 * desktop's block with it; docs/api-v2-field-values-mesh-design.md section 2.5). The lists are copied.
 */
public ParticleDataBlock(User user, String simIdentifier, double time, long timeStamp, Map<String, List<Coordinate>> positions) {
	cMap = new LinkedHashMap<>();
	for (Map.Entry<String, List<Coordinate>> e : positions.entrySet()) {
		VCAssert.assertValid(e.getKey());
		cMap.put(e.getKey(), new ArrayList<>(e.getValue()));
	}
	this.particleDataInfo = new ParticleDataInfo(user,simIdentifier,time,timeStamp);
}

/**
 * set of species in data block
 * @return unmodifiable Set
 */
public Set<String> getSpecies( ) {
	return Collections.unmodifiableSet( cMap.keySet() );
}

/**
 * coordinates of particles of specified species
 * @param speciesName
 * @return unmodifiable List
 * @throws IllegalArgumentException if speciesName not in {@link #getSpecies()}
 */
public List<Coordinate> getCoordinates(String speciesName) {
	List<Coordinate> lst = cMap.get(speciesName);
	if (lst != null) {
		return Collections.unmodifiableList( lst );
	}
	throw new IllegalArgumentException("Invalid speciesName " + speciesName);
}
/**
 * This method was created in VisualAge.
 * @return cbit.vcell.server.SimDataInfo
 */
public ParticleDataInfo getParticleDataInfo() {
	return particleDataInfo;
}
/**
 * not really implemented
 * @return long
 */
public long getSizeInBytes() {
	return 1;
}
/**
 * This method was created in VisualAge.
 * @return long
 */
public long getTimeStamp() {
	return particleDataInfo.getTimeStamp();
}

/**
 * lazy get ( create) list for species name
 * @param speciesName not null
 * @return new or existing list
 */
private List<Coordinate> fetch(String speciesName) {
	VCAssert.assertValid(speciesName);
	List<Coordinate> lst = cMap.get(speciesName);
	if (lst != null) {
		return lst;
	}
	lst = new ArrayList<>();
	cMap.put(speciesName, lst);
	return lst;
}

/**
 * read data from either existing file or zipped entry in zipfile
 * @param file
 * @param zipFile
 * @return timeStamp of data (from either file or zipFile entry)
 * @throws DataAccessException
 * @throws IOException
 */
private long read(File file, File zipFile) throws DataAccessException, IOException {
	VCAssert.assertValid(file);

	List<String> lines;
	long timeStamp;
	if (file.exists( )) {
		lines = FileUtils.readLines(file);
		timeStamp = file.lastModified();
	}
	else {
		VCAssert.assertValid(zipFile);
		try (ZipFile zf = new ZipFile(zipFile)) {
			ZipEntry entry = zf.getEntry(file.getName( ));
			if (entry != null) {
				InputStream is = zf.getInputStream(entry);
				lines = IOUtils.readLines(is);
				timeStamp= entry.getTime();
			}
			else {
				throw new DataAccessException("Unable to find " + file + " in zip file " + zipFile);
			}

		}
	}
	readParticleData(lines);
	return timeStamp;
}

private void readParticleData(List<String> lines) throws DataAccessException {
	for (String line: lines) {
		readParticle(line, (species, x, y, z) -> fetch(species).add(new Coordinate(x,y,z)));
	}
}

/**
 * Receives the particles of a results file one at a time, in the file's order.
 */
@FunctionalInterface
public interface ParticleSink {
	void accept(String species, double x, double y, double z) throws DataAccessException;
}

/**
 * Reads the particles of a Smoldyn output file one line at a time, exactly as a block reads them (the same
 * tokenizing, the same refusals), without holding the file's lines or a {@link Coordinate} per particle: the
 * /api/v2 particles endpoint reads with it into primitive arrays, and stops at its size limit when the sink throws
 * (docs/api-v2-field-values-mesh-design.md section 2.1 #9). The reader is not closed.
 *
 * @throws DataAccessException a line is not "species x y z", or the sink refuses a particle
 */
public static void readParticles(BufferedReader reader, ParticleSink sink) throws DataAccessException, IOException {
	String line;
	while ((line = reader.readLine()) != null) {
		readParticle(line, sink);
	}
}

/**
 * One line of a Smoldyn output file, "species x y z". The sink is called outside the parse's own error handling, so
 * whatever it throws propagates as it is.
 */
private static void readParticle(String line, ParticleSink sink) throws DataAccessException {
	String sp;
	double x, y, z;
	try {
		CommentStringTokenizer st = new CommentStringTokenizer(line);
		sp = st.nextToken();
		java.util.Objects.requireNonNull(sp, "no species");
		x = Double.parseDouble(st.nextToken());
		y = Double.parseDouble(st.nextToken());
		z = Double.parseDouble(st.nextToken());
	} catch (Exception exc) {
		throw new DataAccessException("Particle data file invalid. " + exc.getMessage());
	}
	sink.accept(sp, x, y, z);
}
}
