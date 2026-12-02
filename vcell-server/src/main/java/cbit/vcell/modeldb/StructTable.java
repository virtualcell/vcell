/*
 * Copyright (C) 1999-2011 University of Connecticut Health Center
 *
 * Licensed under the MIT License (the "License").
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at:
 *
 *  http://www.opensource.org/licenses/mit-license.php
 */

package cbit.vcell.modeldb;
import org.vcell.util.DataAccessException;
import org.vcell.util.TokenMangler;
import org.vcell.util.document.KeyValue;

import cbit.sql.Field;
import cbit.sql.Field.SQLDataType;
import cbit.sql.Table;
import cbit.vcell.model.Feature;
import cbit.vcell.model.Membrane;
import cbit.vcell.model.Structure;
/**
 * This type was created in VisualAge.
 */
public class StructTable extends cbit.sql.Table {
	private static final String TABLE_NAME = "vc_struct";
	public static final String REF_TYPE = "REFERENCES " + TABLE_NAME + "(" + Table.id_ColumnName + ")";

	public final Field strName			= new Field("strName",			SQLDataType.varchar_255,	"NOT NULL");
	public final Field structType		= new Field("structType",		SQLDataType.varchar_10,		"NOT NULL");
	public final Field parentRef 		= new Field("parentRef",		SQLDataType.integer,		"");  // StructTable.REF_TYPE);
	public final Field cellTypeRef 		= new Field("cellTypeRef",		SQLDataType.integer,  		CellTypeTable.REF_TYPE);
	public final Field memVoltName		= new Field("memVoltName",		SQLDataType.varchar_64,		"");
	public final Field negFeatureRef 	= new Field("negFeatureRef",	SQLDataType.integer,		StructTable.REF_TYPE);
	public final Field posFeatureRef 	= new Field("posFeatureRef",	SQLDataType.integer,		StructTable.REF_TYPE);

	private final Field fields[] = {strName,structType,parentRef,cellTypeRef,memVoltName, negFeatureRef, posFeatureRef};
	
	private static final String STRUCTTYPE_FEATURE = "feature";
	private static final String STRUCTTYPE_MEMBRANE = "membrane";
	private static final String STRUCTTYPE_CONTOUR = "contour";

	public static final StructTable table = new StructTable();

/**
 * ModelTable constructor comment.
 */
private StructTable() {
	super(TABLE_NAME);
	addFields(fields);
}


/**
 * This method was created in VisualAge.
 * @return java.lang.String
 * @param key KeyValue
 * @param modelName java.lang.String
 */
public String getSQLValueList(KeyValue key, Structure structure, KeyValue parentKey, KeyValue cellTypeKey, KeyValue negKey, KeyValue posKey, java.util.List<Object> bindValues) throws DataAccessException {

	int defaultCharge = 0;

	StringBuffer buffer = new StringBuffer();
	buffer.append("(");
	buffer.append(key+",");
	buffer.append("'"+TokenMangler.getSQLEscapedString(structure.getName())+"',");
	buffer.append("'"+getStructType(structure)+"',");
	buffer.append(parentKey+",");  // structRef
	buffer.append(cellTypeKey+",");  // cellTypeRef
	if (structure instanceof Membrane){
		buffer.append("?,");
		bindValues.add(String.valueOf(((Membrane)structure).getMembraneVoltage().getName()));
	}else{
		buffer.append("null"+",");
	}
	buffer.append(negKey+",");  // negative feature key
	buffer.append(posKey+")");  // positive feature key
	
	return buffer.toString();
}


/**
 * This method was created in VisualAge.
 * @return java.lang.String
 * @param structure cbit.vcell.model.Structure
 */
private String getStructType(Structure structure) throws DataAccessException {
	if (structure instanceof Feature){
		return STRUCTTYPE_FEATURE;
	}else if (structure instanceof Membrane){
		return STRUCTTYPE_MEMBRANE;
//	}else if (structure instanceof Contour){
//		return STRUCTTYPE_CONTOUR;
	}else{
		throw new DataAccessException("unsupported structure type "+structure);
	}
}


/**
 * This method was created in VisualAge.
 * @return cbit.vcell.model.ReactionParticipant
 * @param rset java.sql.ResultSet
 */
public Structure getStructure(java.sql.ResultSet rset, KeyValue structKey) throws java.sql.SQLException, DataAccessException {
	
	//KeyValue key = new KeyValue(rset.getBigDecimal(StructTable.id.toString(),0));
	String name = TokenMangler.getSQLRestoredString(rset.getString(StructTable.table.strName.toString()));

	String structType = rset.getString(StructTable.table.structType.toString());

	String membraneVoltageNameString = rset.getString(StructTable.table.memVoltName.toString());
	if (rset.wasNull()){
		membraneVoltageNameString=null;
	}

	Structure structure = null;
	if (structType.equals(StructTable.STRUCTTYPE_FEATURE)){
		try {
			structure = new Feature(structKey, name);
		}catch (java.beans.PropertyVetoException e){
		}
	}else if (structType.equals(StructTable.STRUCTTYPE_MEMBRANE)){
		try {
			structure = new Membrane(structKey, name);
			if (membraneVoltageNameString!=null){
				((Membrane)structure).getMembraneVoltage().setName(membraneVoltageNameString);
			}
		}catch (java.beans.PropertyVetoException e){
		}
	}

	return structure;
}
}
