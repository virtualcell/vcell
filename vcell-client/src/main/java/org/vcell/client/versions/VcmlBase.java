package org.vcell.client.versions;

import cbit.util.xml.XmlUtil;
import org.jdom2.Document;
import org.jdom2.Element;

/**
 * Gives one saved version's content a different base. A save is compared with its base, the version named by the
 * document's own top-level &lt;Version&gt;, and the server refuses one that matches it; it reuses every part (an
 * application, a simulation and so its results) that keeps its key. So to save the previous Latest's content again on
 * top of another version (the stale-base dialog's option 3, docs/undo-redo-design.md §12.3), its VCML takes that
 * version's top-level &lt;Version&gt; and keeps everything else.
 */
public final class VcmlBase {

	private VcmlBase(){
	}

	/**
	 * @param contentVcml the VCML whose content to save (a BioModel's or MathModel's)
	 * @param baseVcml    the VCML of the version to save it on top of, of the same kind
	 * @return contentVcml with baseVcml's top-level &lt;Version&gt;
	 */
	public static String withBaseOf(String contentVcml, String baseVcml){
		Document content = XmlUtil.stringToXML(contentVcml, null);
		Document base = XmlUtil.stringToXML(baseVcml, null);
		Element contentDocument = VcmlBase.documentElement(content.getRootElement());
		Element baseDocument = VcmlBase.documentElement(base.getRootElement());
		if (!contentDocument.getName().equals(baseDocument.getName())) {
			throw new IllegalArgumentException("a " + contentDocument.getName() + " can't be saved on top of a " + baseDocument.getName());
		}
		Element contentVersion = contentDocument.getChild("Version", contentDocument.getNamespace());
		Element baseVersion = baseDocument.getChild("Version", baseDocument.getNamespace());
		if (null == contentVersion || null == baseVersion) throw new IllegalArgumentException("both must be saved versions");
		int position = contentDocument.indexOf(contentVersion);
		contentDocument.removeContent(position);
		contentDocument.addContent(position, baseVersion.clone());
		return XmlUtil.xmlToString(content, false);
	}

	// the BioModel or MathModel element: the root, or the root's child (VCML wraps it in <vcml>)
	private static Element documentElement(Element root){
		if (VcmlBase.isDocument(root)) return root;
		for (Element child : root.getChildren()) {
			if (VcmlBase.isDocument(child)) return child;
		}
		throw new IllegalArgumentException("no BioModel or MathModel in " + root.getName());
	}

	private static boolean isDocument(Element element){
		return "BioModel".equals(element.getName()) || "MathModel".equals(element.getName());
	}
}
