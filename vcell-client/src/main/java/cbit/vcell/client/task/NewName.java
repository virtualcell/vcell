/*
 * Copyright (C) 1999-2011 University of Connecticut Health Center
 *
 * Licensed under the MIT License (the "License").
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at:
 *
 *  http://www.opensource.org/licenses/mit-license.php
 */

package cbit.vcell.client.task;

import java.awt.Component;
import java.time.LocalDateTime;
import java.util.Hashtable;

import org.vcell.client.versions.VersionNames;
import cbit.vcell.client.desktop.DocumentNameDialog;

import org.vcell.util.UserCancelException;
import cbit.vcell.client.server.SignInRequired;
import org.vcell.util.document.User;
import org.vcell.util.document.VCDocument;
import org.vcell.util.document.VCDocument.VCDocumentType;
import org.vcell.util.document.VCDocumentInfo;
import org.vcell.util.gui.DialogUtils;

import cbit.vcell.client.DocumentWindowManager;
import cbit.vcell.client.MDIManager;
import cbit.vcell.client.MathModelWindowManager;
import cbit.vcell.client.PopupGenerator;
import cbit.vcell.clientdb.DocumentManager;
/**
 * Insert the type's description here.
 * Creation date: (5/31/2004 6:03:16 PM)
 * @author: Ion Moraru
 */
public class NewName extends AsynchClientTask {
	
	public NewName() {
		super("Getting document name", TASKTYPE_SWING_BLOCKING);
	}

/**
 * Insert the method's description here.
 * Creation date: (5/31/2004 6:04:14 PM)
 * @param hashTable java.util.Hashtable
 * @param clientWorker cbit.vcell.desktop.controls.ClientWorker
 */
public void run(Hashtable<String, Object> hashTable) throws java.lang.Exception {
	DocumentWindowManager documentWindowManager = (DocumentWindowManager)hashTable.get(CommonTask.DOCUMENT_WINDOW_MANAGER.name);
	if(!documentWindowManager.isSignedIn()){
		throw new cbit.vcell.client.server.SignInRequiredException(SignInRequired.SAVE); // shown with a Sign in button
	}
	VCDocument document = documentWindowManager.getVCDocument();
	if (document.getDocumentType() == VCDocumentType.MATHMODEL_DOC) {
		if (((MathModelWindowManager)documentWindowManager).hasUnappliedChanges()) {
			String msg = "Changes have been made in VCML Editor, please click \"Apply Changes\" or \"Cancel\" to proceed.";
			PopupGenerator.showErrorDialog(documentWindowManager, msg);
			throw UserCancelException.CANCEL_UNAPPLIED_CHANGES;			
		}
	}

	MDIManager mdiManager = (MDIManager)hashTable.get("mdiManager");
	String oldName = document.getName();
	
	User user = mdiManager.getFocusedWindowManager().getRequestManager().getDocumentManager().getUser();
	DocumentManager documentManager = mdiManager.getFocusedWindowManager().getRequestManager().getDocumentManager();
	VCDocumentInfo[] vcDocumentInfos = new VCDocumentInfo[0];
	String documentTypeDescription = "unknown";
	if(document.getDocumentType() == VCDocumentType.MATHMODEL_DOC){
		documentTypeDescription = "MathModel";
		vcDocumentInfos = documentManager.getMathModelInfos();
	}else if(document.getDocumentType() == VCDocumentType.BIOMODEL_DOC){
		documentTypeDescription = "BioModel";
		vcDocumentInfos = documentManager.getBioModelInfos();
	}else if(document.getDocumentType() == VCDocumentType.GEOMETRY_DOC){
		documentTypeDescription = "Geometry";
		vcDocumentInfos = documentManager.getGeometryInfos();
	}
	String newDocumentName = (oldName==null?"New"+documentTypeDescription:oldName);
	java.util.Set<String> takenNames = new java.util.HashSet<>(); // the dialog won't accept these; the check below stays as a backstop
	for (VCDocumentInfo vcDocumentInfo : vcDocumentInfos) {
		if (!vcDocumentInfo.getVersion().getOwner().compareEqual(user)) continue;
		takenNames.add(vcDocumentInfo.getVersion().getName());
	}
	// BioModels and MathModels have version names: ask for the first version's beside the model's
	boolean withVersionName = VCDocumentType.BIOMODEL_DOC == document.getDocumentType() || VCDocumentType.MATHMODEL_DOC == document.getDocumentType();
	String suggestedVersionName = withVersionName ? VersionNames.forNewVersion(LocalDateTime.now()) : null;
	String newVersionName = null;
	while(true){
		if (withVersionName) {
			DocumentNameDialog.Names names = mdiManager.getDatabaseWindowManager().showSaveAsDialog(
					document.getDocumentType(),
					(Component)hashTable.get("currentDocumentWindow"),
					newDocumentName,
					takenNames,
					null == newVersionName ? suggestedVersionName : newVersionName);
			newDocumentName = names.documentName();
			newVersionName = names.versionName();
		} else {
		newDocumentName =
			mdiManager.getDatabaseWindowManager().showSaveDialog(
					document.getDocumentType(),
					(Component)hashTable.get("currentDocumentWindow"),
					newDocumentName,
					takenNames);
		}
			if (newDocumentName == null || newDocumentName.trim().length()==0){
				newDocumentName = null;
				DialogUtils.showWarningDialog(
						(Component)hashTable.get("currentDocumentWindow"),
						"New "+documentTypeDescription+" name cannot be empty.");
				continue;
			}
			//Check name conflict
			boolean bNameConflict = false;
			for (int i = 0; i < vcDocumentInfos.length; i++) {
				if(vcDocumentInfos[i].getVersion().getOwner().compareEqual(user)){
					if(vcDocumentInfos[i].getVersion().getName().equals(newDocumentName)){
						bNameConflict = true;
						break;
					}
				}
			}
			if(bNameConflict){
				DialogUtils.showWarningDialog((Component)hashTable.get("currentDocumentWindow"),
				"A "+documentTypeDescription+" with name '"+newDocumentName+"' already exists.  Choose a different name.");
				continue;
			}else{
				break;
			}
		}
	hashTable.put("newName", newDocumentName);
	if (null != newVersionName) hashTable.put(NameSavedVersion.VERSION_NAME_KEY, newVersionName);
	else hashTable.remove(NameSavedVersion.VERSION_NAME_KEY);
}

}
