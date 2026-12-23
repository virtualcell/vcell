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
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;

import org.vcell.db.DatabaseSyntax;
import org.vcell.db.KeyFactory;
import org.vcell.util.document.KeyValue;

import cbit.sql.Field;
import cbit.sql.Field.SQLDataType;
import cbit.sql.Table;
/**
 * Insert the type's description here.
 * Creation date: (5/4/2005 6:27:59 AM)
 * @author: Frank Morgan
 */
public class SoftwareVersionTable extends cbit.sql.Table {
	private static final String TABLE_NAME = "vc_softwareversion";
	public static final String REF_TYPE = "REFERENCES " + TABLE_NAME + "(" + Table.id_ColumnName + ")";

	public final Field versionableRef		= new Field("versionableRef",	SQLDataType.integer,		"UNIQUE NOT NULL");
	public final Field softwareVersion		= new Field("softwareVersion",	SQLDataType.varchar2_64,	"NOT NULL");
	/**
	 * The name a user gave this version (#2541): an Official version has one, a Backup version (kept automatically) has
	 * null. It can change after the save: renamed, or removed, which makes it a Backup version unless it was saved
	 * before names (before VCell 8.4). Null for every version saved before names, and for versionables other than
	 * BioModels and MathModels. Unicode on Oracle (nvarchar2: the database character set is WE8MSWIN1252), so always
	 * bound with bindGivenName, never put into the SQL; 255 UTF-16 units on Oracle, 255 characters on PostgreSQL.
	 */
	public final Field givenName			= new Field("givenName",	SQLDataType.nvarchar2_255,	"");

	private final Field fields[] = {versionableRef,softwareVersion,givenName};

	public static final SoftwareVersionTable table = new SoftwareVersionTable();

/**
 * SoftwareVersionTable constructor comment.
 * @param argTableName java.lang.String
 */
protected SoftwareVersionTable() {
	super(TABLE_NAME);
	addFields(fields);

}


/**
 * The VALUES list of a new version's row. givenName is left as a placeholder, bound with bindGivenName at index 1.
 */
public String getSQLValueList(KeyValue newVersionKey, KeyFactory keyFactory) {
	String softwareVersionS = org.vcell.util.TokenMangler.getSQLEscapedString(
		cbit.vcell.resource.PropertyLoader.getRequiredProperty(cbit.vcell.resource.PropertyLoader.vcellSoftwareVersion));
	return "(" + keyFactory.nextSEQ() + "," + newVersionKey.toString() + ",'" + softwareVersionS + "',?)";
}


/**
 * Names a saved version, renames it, or (null or blank) removes its name, making it a Backup version unless it was
 * saved before names (before VCell 8.4). givenName is bound with bindGivenName at index 1. Changes one row at most:
 * none for a version saved before 2005, which has no row here (the caller decides what that means). It does not check
 * that the version is current: DocumentVersionName.write adds that.
 */
public String getSQLGivenNameUpdate(KeyValue versionKey) {
	return "UPDATE " + this.getTableName() + " SET " + this.givenName.getUnqualifiedColName() + " = ?"
			+ " WHERE " + this.versionableRef.getUnqualifiedColName() + " = " + versionKey.toString();
}


/**
 * Binds a version's name. Null or blank is null on both databases (Oracle would store '' as null, PostgreSQL would
 * not). Oracle needs setNString for the nvarchar2 column: setString converts through the database character set and
 * loses what Windows-1252 lacks. PostgreSQL's driver has no setNString, and its varchar is already Unicode.
 */
public static void bindGivenName(PreparedStatement statement, int index, String givenName, DatabaseSyntax dbSyntax) throws SQLException {
	boolean isOracle = DatabaseSyntax.ORACLE == dbSyntax;
	if (null == givenName || givenName.isBlank()) {
		statement.setNull(index, isOracle ? Types.NVARCHAR : Types.VARCHAR);
		return;
	}
	if (isOracle) {
		statement.setNString(index, givenName);
		return;
	}
	statement.setString(index, givenName);
}
}
