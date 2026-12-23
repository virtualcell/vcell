package cbit.vcell.client.task;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.client.DocumentWindowManager;
import cbit.vcell.clientdb.DocumentManager;
import cbit.vcell.mathmodel.MathModel;
import cbit.vcell.xml.XMLSource;
import cbit.vcell.xml.XmlHelper;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.client.versions.VcmlBase;
import org.vcell.client.versions.VersionOrder;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.BioModelInfo;
import org.vcell.util.document.MathModelInfo;
import org.vcell.util.document.VCDocument;
import org.vcell.util.document.VCDocumentInfo;
import org.vcell.util.gui.DialogUtils;

import java.util.Hashtable;

/**
 * The stale-base dialog's option 3, second half: once the work is saved (and named), saves the previous Latest's
 * content again on top of it, so that content is newest, and so Latest, again (docs/undo-redo-design.md §12.3). Parts
 * that keep their keys, simulations and so their results among them, carry over. If this save fails the user is told:
 * the work stays Latest, and the previous Latest stays in Version History.
 */
public class ResavePreviousLatest extends AsynchClientTask {
	private static final Logger lg = LogManager.getLogger(ResavePreviousLatest.class);

	public ResavePreviousLatest(){
		super("Saving the previous Latest again on top", TASKTYPE_NONSWING_BLOCKING);
	}

	@Override
	public void run(Hashtable<String, Object> hashTable) throws Exception {
		VCDocumentInfo previousLatest = (VCDocumentInfo) hashTable.get(CheckLatest.RESAVE_LATEST_KEY);
		if (null == previousLatest) return;
		VCDocument savedWork = (VCDocument) hashTable.get(SaveDocument.DOC_KEY);
		if (null == savedWork || null == savedWork.getVersion()) return; // nothing new was saved
		if (0 != savedWork.getVersion().getBranchID().compareTo(previousLatest.getVersion().getBranchID())) return; // saved as another model
		DocumentWindowManager documentWindowManager = (DocumentWindowManager) hashTable.get(CommonTask.DOCUMENT_WINDOW_MANAGER.name);
		DocumentManager documentManager = (DocumentManager) hashTable.get(CommonTask.DOCUMENT_MANAGER.name);
		try {
			ResavePreviousLatest.checkNothingSavedSince(documentManager, savedWork);
			if (savedWork instanceof BioModel savedBioModel) {
				BioModel latest = documentManager.getBioModel((BioModelInfo) previousLatest);
				String onTop = VcmlBase.withBaseOf(XmlHelper.bioModelToXML(latest), XmlHelper.bioModelToXML(savedBioModel));
				documentManager.save(XmlHelper.XMLToBioModel(new XMLSource(onTop)), null);
			} else if (savedWork instanceof MathModel savedMathModel) {
				MathModel latest = documentManager.getMathModel((MathModelInfo) previousLatest);
				String onTop = VcmlBase.withBaseOf(XmlHelper.mathModelToXML(latest), XmlHelper.mathModelToXML(savedMathModel));
				documentManager.save(XmlHelper.XMLToMathModel(new XMLSource(onTop)), null);
			}
		} catch (Exception notSaved) {
			lg.error("Couldn't save the previous Latest again on top of the named work", notSaved);
			DialogUtils.showWarningDialog(documentWindowManager.getComponent(),
					"Your work was saved, but the previous Latest could not be saved again on top of it: " + notSaved.getMessage()
							+ "\n\nThe previous Latest is still in File > Version History.");
		}
	}

	// saving the old Latest over a version someone just saved elsewhere would hide that work
	static void checkNothingSavedSince(DocumentManager documentManager, VCDocument savedWork) throws DataAccessException {
		VCDocumentInfo newest = VersionOrder.newestOf(CheckLatest.readBranch(documentManager, savedWork));
		if (null == newest || 0 >= CheckLatest.key(newest.getVersion()).compareTo(CheckLatest.key(savedWork.getVersion()))) return;
		throw new DataAccessException("another version of this model was saved meanwhile, and is Latest now.");
	}
}
