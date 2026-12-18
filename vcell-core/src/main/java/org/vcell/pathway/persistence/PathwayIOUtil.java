/*
 * Copyright (C) 1999-2011 University of Connecticut Health Center
 *
 * Licensed under the MIT License (the "License").
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at:
 *
 *  http://www.opensource.org/licenses/mit-license.php
 */

package org.vcell.pathway.persistence;

import org.jdom2.Document;
import org.jdom2.Element;
import org.jdom2.Namespace;
import org.sbpax.schemas.BioPAX3;
import org.vcell.pathway.PathwayModel;
import org.vcell.util.ClientTaskStatusSupport;


public class PathwayIOUtil {

	public static final String BIOPAX_LEVEL2_NAMESPACE_URI = "http://www.biopax.org/release/biopax-level2.owl#";

	/**
	 * Reads a BioPAX document. Level 3 is the default; the Level 2 reader is used only when the document
	 * declares the Level 2 namespace, as files saved from older databases do (no source VCell downloads
	 * from still serves Level 2: Reactome's Level 2 exporter answers 404 since late 2026).
	 */
	public static PathwayModel extractPathwayFromJDOM(Document jdomDocument, RDFXMLContext context, 
			ClientTaskStatusSupport statusSupport) {
		PathwayModel pathwayModel;
		Element rootElement = jdomDocument.getRootElement();
		if(PathwayIOUtil.isBiopaxLevel2(rootElement)) {
			PathwayReader pathwayReader = new PathwayReader(context);
			pathwayModel = pathwayReader.parse(rootElement, statusSupport);
		} else {
			PathwayReaderBiopax3 pathwayReader = new PathwayReaderBiopax3(context);
			pathwayModel = pathwayReader.parse(rootElement, true);
		}
		pathwayModel.reconcileReferences(statusSupport);
		pathwayModel.refreshParentMap();
		return pathwayModel;
	}

	/** True when the root declares the BioPAX Level 2 namespace and not the Level 3 one. */
	public static boolean isBiopaxLevel2(Element rootElement) {
		boolean declaresLevel2 = false;
		for(Namespace namespace : rootElement.getNamespacesInScope()) {
			if(BioPAX3.ns.uri.equals(namespace.getURI())) {
				return false;
			}
			if(PathwayIOUtil.BIOPAX_LEVEL2_NAMESPACE_URI.equals(namespace.getURI())) {
				declaresLevel2 = true;
			}
		}
		return declaresLevel2;
	}
	
}
