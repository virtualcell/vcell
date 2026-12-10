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
	// Named and record versions (issue #2541). All three are null for versions saved before them, and for every
	// versionable other than a BioModel or MathModel.
	/** {@link VersionKind#NAMED} or {@link VersionKind#RECORD}, as its code; null: saved before kinds (treated as named) */
	public final Field versionKind			= new Field("versionKind",	SQLDataType.varchar2_10,	"");
	/** the name the user gave a named version; null otherwise */
	public final Field versionName			= new Field("versionName",	SQLDataType.varchar2_255,	"");
	/** the desktop's VCell version that made the save (softwareVersion is the server's); null if not sent */
	public final Field clientSoftwareVersion	= new Field("clientSoftwareVersion",	SQLDataType.varchar2_64,	"");

	private final Field fields[] = {versionableRef,softwareVersion,versionKind,versionName,clientSoftwareVersion};

	/** Whether a version was saved on purpose, with a name (Save New Version), or kept automatically (a plain Save). */
	public enum VersionKind {
		NAMED("named"), RECORD("record");

		/** as stored in versionKind */
		public final String code;

		VersionKind(String code) {
			this.code = code;
		}

		/** The kind stored as <code>code</code>; null for null or a code this software does not know (a newer writer's). */
		public static VersionKind fromCode(String code) {
			for (VersionKind kind : VersionKind.values()) {
				if (kind.code.equals(code)) return kind;
			}
			return null;
		}
	}
	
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
 * Insert the method's description here.
 * Creation date: (5/4/2005 6:51:42 AM)
 */
public String getSQLValueList(KeyValue newVersionKey,KeyFactory keyFactory) {
	return this.getSQLValueList(newVersionKey, keyFactory, null, null, null);
}


/**
 * The row of a new version, with its kind, name and the desktop's VCell version (each may be null).
 */
public String getSQLValueList(KeyValue newVersionKey, KeyFactory keyFactory, VersionKind kind, String name, String clientVersion) {

	String softwareVersionS =
		cbit.vcell.resource.PropertyLoader.getRequiredProperty(cbit.vcell.resource.PropertyLoader.vcellSoftwareVersion);

	softwareVersionS = org.vcell.util.TokenMangler.getSQLEscapedString(softwareVersionS);
	
	return "(" + keyFactory.nextSEQ() + "," + newVersionKey.toString() + ",'" + softwareVersionS + "',"
			+ SoftwareVersionTable.sqlStringOrNull(null == kind ? null : kind.code) + ","
			+ SoftwareVersionTable.sqlStringOrNull(name) + ","
			+ SoftwareVersionTable.sqlStringOrNull(clientVersion) + ")";
}


// a quoted, escaped SQL string, or NULL
private static String sqlStringOrNull(String value) {
	if (null == value) return "NULL";
	return "'" + org.vcell.util.TokenMangler.getSQLEscapedString(value) + "'";
}
}
