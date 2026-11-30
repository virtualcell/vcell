/*
 * Copyright (C) 1999-2011 University of Connecticut Health Center
 *
 * Licensed under the MIT License (the "License").
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at:
 *
 *  http://www.opensource.org/licenses/mit-license.php
 */

package cbit.vcell.biomodel.meta;

import java.util.Objects;
import java.util.StringTokenizer;

import org.vcell.util.TokenMangler;

/**
 * Identifies a model entity within a document, e.g. {@code SpeciesContext(s1)}, independent of the object itself.
 *
 * <p>A VCID holds its entity's class and the names that locate it ({@link VCIDNames}): each labeled with its role,
 * owner first, e.g. a kinetics parameter's reaction, then the parameter. See {@link VCIDNames} for why they are kept
 * apart rather than parsed out of a joined string.
 *
 * <p>The string form ({@link #toASCIIString()}), which documents save, is unchanged: the class, then the names joined
 * with '.', mangled, in parentheses. Documents only save VCIDs of entities located by a single name (species,
 * reactions, structures, ...), so {@link #fromString(String)} gives a VCID with one {@link VCIDNames.Role#NAME}.
 */
public final class VCID {
	public static final String CLASS_BIOMODEL = "BioModel";
	public static final String CLASS_REACTION_STEP = "ReactionStep";
	public static final String CLASS_SPECIES = "Species";
	public static final String CLASS_SPECIES_CONTEXT = "SpeciesContext";
	public static final String CLASS_STRUCTURE = "Structure";
	public static final String CLASS_MODEL_PARAMETER = "ModelParameter";
	
	public static final String CLASS_MOLECULE = "MolecularType";
	public static final String CLASS_REACTION_RULE = "ReactionRule";
	public static final String CLASS_OBSERVABLE = "RbmObservable";

	public static final String CLASS_BIOPAX_OBJECT = "BioPaxObject";
	public static final String CLASS_APPLICATION = "SimulationContext";
	public static final String CLASS_SIMULATION = "Simulation";
	public static final String CLASS_SPECIES_CONTEXT_SPEC = "SpeciesContextSpec";
	public static final String CLASS_SPECIES_CONTEXT_SPEC_PARAMETER = "SpeciesContextSpecParameter";
	public static final String CLASS_STRUCTURE_MAPPING_PARAMETER = "StructureMappingParameter";
	public static final String CLASS_SIMULATION_CONTEXT_PARAMETER = "SimulationContextParameter";
	public static final String CLASS_KINETICS_PARAMETER = "KineticsParameter";
	public static final String CLASS_REACTION_SPEC = "ReactionSpec";


	private final String className;
	private final VCIDNames names;
	
	@SuppressWarnings("serial")
	public static class InvalidVCIDException extends Exception {
		public InvalidVCIDException(String message){
			super(message);
		}
	};
	
	private VCID(String className, VCIDNames names){
		this.className = className;
		this.names = names;
	}

	/**
	 * @param className one of the {@code CLASS_} constants
	 * @param names     the names locating the entity, by role, owner first
	 */
	public static VCID of(String className, VCIDNames names){
		if (null == className || className.isEmpty()) throw new IllegalArgumentException("VCID needs a class");
		Objects.requireNonNull(names, "VCID needs names");
		return new VCID(className, names);
	}

	/** The VCID of an entity located by a single name. */
	public static VCID of(String className, String name){
		return VCID.of(className, VCIDNames.of(name));
	}

	/** Reads a saved VCID; its whole local name is its one name (see the class comment). */
	public static VCID fromString(String id) throws InvalidVCIDException {
		StringTokenizer token = new StringTokenizer(id,"()",true);
		String className = token.nextToken();
		String beginParentheses = token.nextToken();
		String name = TokenMangler.unmangleVCId(token.nextToken());
		String endParentheses = token.nextToken();
		if (!("(".equals(beginParentheses) && ")".equals(endParentheses))){
			throw new InvalidVCIDException("illegal syntax");
		}
		if (className.isEmpty()){
			throw new InvalidVCIDException("Invalid VCID: unable to parse class");
		}
		return new VCID(className, VCIDNames.of(name));
	}
	
	/**
	 * The string form documents save: the class, then the names joined with '.' and mangled, in parentheses. Computed
	 * from the class and names, which are the VCID's only state; it reproduces the text a saved VCID was read from.
	 */
	public String toASCIIString(){
		return this.className + "(" + TokenMangler.mangleVCId(this.names.joined()) + ")";
	}

	public String getClassName(){
		return this.className;
	}

	/** The names locating the entity, by role, owner first. */
	public VCIDNames getNames(){
		return this.names;
	}

	/** The names joined with '.', as in the string form; for display, not for finding the entity. */
	public String getLocalName(){
		return this.names.joined();
	}
	
	@Override
	public int hashCode(){
		return Objects.hash(this.className, this.names);
	}
	
	@Override
	public boolean equals(Object obj){
		if (!(obj instanceof VCID vcid)) return false;
		return this.className.equals(vcid.className) && this.names.equals(vcid.names);
	}

}
