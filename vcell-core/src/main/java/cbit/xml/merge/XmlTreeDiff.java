/*
 * Copyright (C) 1999-2011 University of Connecticut Health Center
 *
 * Licensed under the MIT License (the "License").
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at:
 *
 *  http://www.opensource.org/licenses/mit-license.php
 */

package cbit.xml.merge;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;

import org.jdom2.Attribute;
import org.jdom2.Document;
import org.jdom2.Element;

import cbit.vcell.xml.VCMLComparator;
import cbit.vcell.xml.XMLTags;
/**
 * This class performs the comparision and merge of two XML documents.
 * Creation date: (8/29/2001 12:33:52 PM)
 * @author: Daniel Lucio
 */
public class XmlTreeDiff {

	private static final String BASELINE_NODE = "baseline_node";
	private static final String MODIFIED_NODE = "modified_node";
	// how alike an unpaired removed item and an unpaired new one must be to be shown as one altered item
	private static final double LOOK_ALIKE = 0.75;
	private HashMap<String, String> elementTable = new HashMap<String, String>();
	private boolean ignoreVersionInfo = false;         //allows ignoring version info from the modified. 
	private NodeInfo fieldRootNode;
	public enum DiffConfiguration {
		COMPARE_DOCS_SAVED,
		COMPARE_DOCS_OTHER;
	}

/**
 * This class performs the comparision and merge of two XML documents..
 * Creation date: (8/29/2001 2:26:52 PM)
 */
public XmlTreeDiff() throws java.io.IOException {
	super();
	
	elementTable.put("Function","Name");
	elementTable.put("Constant","Name");
	elementTable.put("VolumeVariable","Name");
	elementTable.put("Feature","Name");
	elementTable.put("OdeEquation","Name");
	elementTable.put("Version","Name");
	elementTable.put("Compound","Name");
	elementTable.put("Membrane","Name");
	elementTable.put("LocalizedCompoundSpec","LocalizedCompoundRef");
	elementTable.put("ReactionSpec","ReactionStepRef");
	elementTable.put("LocalizedCompound","Name");
	elementTable.put("SimulationSpec","Name");
	elementTable.put("Diagram","Structure");
	elementTable.put("BoundaryType","Boundary");
}


	public XmlTreeDiff(boolean ignoreVersionInfo) throws java.io.IOException {

		this();
		this.ignoreVersionInfo = ignoreVersionInfo;
	}


/**
 * Insert the method's description here.
 * Creation date: (8/29/2001 2:41:50 PM)
 * @return cbit.xml.merge.NodeInfo
 * @param parsed Element
 * @param status int
 */
private NodeInfo createNodes(Element parsed, int status, String nodeSource) {
	NodeInfo parent = null;
	NodeInfo temp;

	if ( parsed != null ){
		parent = new NodeInfo( parsed, status );
		
	    //get all the attributes children
		List children = parsed.getAttributes();
		if ( !children.isEmpty()) {
			Iterator i = children.iterator();
			while ( i.hasNext() ) {
				Attribute atchild = (Attribute) i.next();
				if (atchild.getName().equals(XMLTags.KeyValueAttrTag) && ignoreVersionInfo) {   //keep the read-only key values for the baseline.
					if (nodeSource.equals(BASELINE_NODE)) {
						parent.add(new NodeInfo(atchild, status));
					} else {
						continue;                        //ignore all the modified key values.
					}
				} else {
					parent.add( new NodeInfo(atchild, status) );
				}
			}
		}
	    //get all the element children
		List elementchildren = parsed.getChildren();
		if ( !elementchildren.isEmpty() ) {
			Iterator i = elementchildren.iterator();			
			while ( i.hasNext() ) {
				Element child = (Element) i.next();
				//ignore all version info.
				if (child.getName().equals(XMLTags.VersionTag) && ignoreVersionInfo) {         
					if (nodeSource.equals(BASELINE_NODE)) {         //keep the baseline versions, as their element is
						temp = createNodes (child, status, nodeSource);
						parent.add( temp);
					} else if (nodeSource.equals(MODIFIED_NODE)) {   //ignore version info for the modified. 
						continue;
					}
				} else {
					temp = createNodes (child, status, nodeSource);
					parent.add( temp);
				}
			}
		}
	}

	return parent;
}


/**
 * This method can return a mangled name for the given Element as: Tagname + _ + Value of a specific attribute if it belongs to a user specific list.
 * Creation date: (8/29/2001 3:15:42 PM)
 * @return java.lang.String
 * @param param Element
 * @exception java.lang.IllegalArgumentException The exception description.
 */
public String getMangledName(Element param) throws java.lang.IllegalArgumentException {
	//check that is not null
	if (param == null)
		throw new IllegalArgumentException("The given Element should not be null!");
	
	String name = param.getName();
	//Check if this element name should be mangled
	if ( elementTable.containsKey(name) ) {
		String temp = (String)elementTable.get(name);
		//return mangled name
		//System.out.println(name + "_" + param.getAttributeValue(temp)+"\n");
		return  (name + "_" + param.getAttributeValue(temp));
	}
	//otherwise its Name identifies it, if it has one
	String elementName = param.getAttributeValue(XMLTags.NameAttrTag);
	if (null != elementName) return name + "_" + elementName;
	
	//just return the name by default
	return name;
}


	public NodeInfo getMergedRootNode() {

		return fieldRootNode;
	}


	public boolean isIgnoringVersionInfo() { 
	
		return ignoreVersionInfo;	
	}


/**
 * This method merges two XML Documents and returns a NodeInfo with the differences included.
 * Creation date: (8/29/2001 3:02:38 PM)
 * @return cbit.xml.merge.NodeInfo
 * @param docA Document
 * @param docB Document
 */
public NodeInfo merge(Document docA, Document docB, DiffConfiguration comparisonSetting) throws java.io.IOException {

	if (DiffConfiguration.COMPARE_DOCS_SAVED == comparisonSetting || DiffConfiguration.COMPARE_DOCS_OTHER == comparisonSetting) { // always use docA as baseline
		fieldRootNode = this.merge(docA.getRootElement(), docB.getRootElement(), comparisonSetting);
	} else {
		throw new IllegalArgumentException("Invalid comparison setting: " + comparisonSetting);
	}
	
	return fieldRootNode;
}


/**
 * This method merges two XML elements and returns a new one with the differences included.
 * Creation date: (8/29/2001 2:28:42 PM)
 * @return cbit.xml.merge.NodeInfo
 * @param parsedA Element
 * @param parsedB Element
 */
private cbit.xml.merge.NodeInfo merge(  
    Element parsedA,
    Element parsedB, DiffConfiguration comparisonSetting) throws java.io.IOException {
    NodeInfo parent = null; 

    if (parsedA == null || parsedB == null) {
        throw new IllegalArgumentException("An invalid NULL argument was received!");
    }
 	if ( parsedA.getName().equals(parsedB.getName()) ) {
        //ok, they have te same name but...
        if (parsedA.getTextTrim().equals(parsedB.getTextTrim())) {
            //check if they have the same content
            //they different content
            parent = new NodeInfo(parsedA, NodeInfo.STATUS_NORMAL);
        } else {
            parent = new ChangedNodeInfo(parsedA, parsedB);
        }
         
        //check for the attributes
        ArrayList templistA = new ArrayList(parsedA.getAttributes());
        ArrayList templistB = new ArrayList(parsedB.getAttributes());
        List restemp = mergeAttrList(templistA, templistB, comparisonSetting);
        Iterator i = restemp.iterator();
        while (i.hasNext()) {
	        NodeInfo temp = (NodeInfo) i.next();
	        parent.add(temp);
	        if (temp.getStatus()!=NodeInfo.STATUS_NORMAL){
		        parent.setStatus(NodeInfo.STATUS_PROBLEM);
	        }
        }

        //check for the subelements
        templistA = new ArrayList(parsedA.getChildren());
        templistB = new ArrayList(parsedB.getChildren());
        restemp = mergeElementList(templistA, templistB, comparisonSetting);
        i = restemp.iterator();
        while (i.hasNext()) {
	        NodeInfo temp = (NodeInfo) i.next();
            parent.add(temp);
	        if (temp.getStatus()!=NodeInfo.STATUS_NORMAL){
		        parent.setStatus(NodeInfo.STATUS_PROBLEM);
	        }
        }
    }
 	
    return parent;
}


/**
 * This method merges to attributes list into one.
 * Creation date: (8/29/2001 2:51:33 PM)
 * @return java.util.List
 * @param listA java.util.List
 * @param listB java.util.List
 */
private List mergeAttrList(List listA, List listB, DiffConfiguration comparisonSetting) {
    List result = new java.util.ArrayList();    
    XmlElementComparator comparator = new XmlElementComparator(this);

    Iterator i = listA.iterator();
    while (i.hasNext()) {
        Attribute temp = (Attribute) (i.next());
        if (temp.getName().equals(XMLTags.KeyValueAttrTag) && ignoreVersionInfo) {
	        if (DiffConfiguration.COMPARE_DOCS_SAVED == comparisonSetting) { 
	        	result.add(new NodeInfo(temp, NodeInfo.STATUS_NORMAL));
	        }
	        i.remove();
			continue;
        } else {
	        int index = comparator.getindexof(temp, listB);
	        if (index >= 0) {
	            //this attribute exists in both!
	            result.add(new NodeInfo(temp, NodeInfo.STATUS_NORMAL));
	            i.remove();
	            listB.remove(index);
	        }
        }
    }
    //If there are already Attributes in ListA, try to find similars in ListB
    i = listA.iterator();
    while (i.hasNext()) {
        Attribute temp = (Attribute) (i.next());

        int index = comparator.getsimilarAttr(temp, listB);
        if (index >= 0) {
            result.add(new ChangedNodeInfo(temp, (Attribute) listB.get(index)));
            //I found one similar
            listB.remove(index);
        } else {
            //It seems that this nodes only exist in ListA
            result.add(new NodeInfo(temp, NodeInfo.STATUS_REMOVED));
        }
    }

    //Add the remaining of listB
    i = listB.iterator();
    while (i.hasNext()) {
        //these nodes only exists in ListB
        Attribute tempAtt = (Attribute)i.next();
        if (tempAtt.getName().equals(XMLTags.KeyValueAttrTag) && ignoreVersionInfo) {          //ignore keys in the modified
	        if (DiffConfiguration.COMPARE_DOCS_OTHER == comparisonSetting) {
				result.add(new NodeInfo((tempAtt), NodeInfo.STATUS_NORMAL));
	        }
			continue;
        }
        result.add(new NodeInfo((tempAtt), NodeInfo.STATUS_NEW));
    }

    return result;
}


/**
 * This method merges to lists of elements.
 * Creation date: (8/29/2001 2:52:51 PM)
 * @return java.util.List
 * @param list1 java.util.List
 * @param list2 java.util.List
 */
private List mergeElementList(List list1, List list2, DiffConfiguration comparisonSetting) throws java.io.IOException {

	//preliminary sorting.
	ArrayList listA = new ArrayList(sortElementList(list1));
	ArrayList listB = new ArrayList(sortElementList(list2));
	
    List result = new java.util.ArrayList();      
    XmlElementComparator comparator = new XmlElementComparator(this);
	Iterator i = listA.iterator();
	
    //process all that are equal
    while (i.hasNext()) {
        Element temp = (Element) (i.next());
        //exclude all version nodes from comparison, and load the version of the baseline based on the comparison setting
	 	if (temp.getName().equals(XMLTags.VersionTag) && ignoreVersionInfo) {
		 	if (DiffConfiguration.COMPARE_DOCS_SAVED == comparisonSetting) { 
		    	result.add(createNodes(temp, NodeInfo.STATUS_NORMAL, BASELINE_NODE));
		 	}
		 	i.remove();	
		 	continue;
		}
        int index = comparator.getindexof(temp, listB);
        if (index >= 0) { //try to get one equal
	        if (DiffConfiguration.COMPARE_DOCS_SAVED == comparisonSetting) {
            	result.add(createNodes(temp, NodeInfo.STATUS_NORMAL, BASELINE_NODE));
        	} else {
            	result.add(createNodes((Element)listB.get(index), NodeInfo.STATUS_NORMAL, BASELINE_NODE));
        	}
            i.remove(); //listA.remove(temp);
            listB.remove(index);
        }
    }

    //the same database key: one item, whatever else changed, a new name included
    i = listA.iterator();
    while (i.hasNext()) {
        Element temp = (Element) (i.next());
        int index = XmlTreeDiff.indexOfSameKey(temp, listB);
        if (index < 0) continue;
        result.add(this.merge(temp, (Element) listB.remove(index), comparisonSetting));
        i.remove();
    }

    //try to find similar objects to the remaining in ListA
    i = listA.iterator();
    while (i.hasNext()) {
        Element temp = (Element) (i.next());
        int index = comparator.getsimilarElement(temp, listB);
        if (index < 0) continue;
        result.add(this.merge(temp, (Element) listB.remove(index), comparisonSetting));
        i.remove();
    }

    //an item renamed since it was saved has no key yet: pair it with the one new item that is mostly the same
    i = listA.iterator();
    while (i.hasNext()) {
        Element temp = (Element) (i.next());
        int index = XmlTreeDiff.indexOfLookAlike(temp, listB, listA, comparator);
        if (index < 0) continue;
        result.add(this.merge(temp, (Element) listB.remove(index), comparisonSetting));
        i.remove();
    }

    //what remains of ListA only exists in it
    i = listA.iterator();
    while (i.hasNext()) {
        result.add(createNodes((Element) i.next(), NodeInfo.STATUS_REMOVED, BASELINE_NODE));
    }
    //
    //Insert the remaining objects of ListB that seems to be unique
    i = listB.iterator();
    while (i.hasNext()) {
	    Element temp = (Element)i.next();
	    //ignore the 'modified' version nodes.
	 	if (temp.getName().equals(XMLTags.VersionTag) && ignoreVersionInfo) { 
		 	if (DiffConfiguration.COMPARE_DOCS_OTHER == comparisonSetting) { 
		    	result.add(createNodes(temp, NodeInfo.STATUS_NORMAL, BASELINE_NODE)); 
		 	} 
		 	continue; 
		}
        result.add(createNodes(temp, NodeInfo.STATUS_NEW, MODIFIED_NODE));
    }

    return result;
}

	// the one item of the same kind with the same database key, or -1
	private static int indexOfSameKey(Element baselineItem, List modifiedItems) {
		String key = XmlTreeDiff.keyOf(baselineItem);
		if (null == key) return -1;
		int found = -1;
		for (int index = 0; index < modifiedItems.size(); index++) {
			Element modifiedItem = (Element) modifiedItems.get(index);
			if (!baselineItem.getName().equals(modifiedItem.getName())) continue;
			if (!key.equals(XmlTreeDiff.keyOf(modifiedItem))) continue;
			if (0 <= found) return -1;
			found = index;
		}
		return found;
	}

	// an element's database key: its own KeyValue, or its Version's
	private static String keyOf(Element element) {
		String key = element.getAttributeValue(XMLTags.KeyValueAttrTag);
		if (null != key) return key;
		Element version = element.getChild(XMLTags.VersionTag, element.getNamespace());
		if (null == version) return null;
		return version.getAttributeValue(XMLTags.KeyValueAttrTag);
	}

	// the modified item most like the baseline item, if it is alike enough, clearly the most alike,
	// and no other baseline item is as like it; otherwise -1
	private static int indexOfLookAlike(Element baselineItem, List modifiedItems, List baselineItems, XmlElementComparator comparator) {
		if (XmlElementComparator.hasOnlyAName(baselineItem)) return XmlTreeDiff.indexOfLoneNamed(baselineItem, modifiedItems, baselineItems);
		int bestIndex = -1;
		double best = 0;
		double secondBest = 0;
		for (int index = 0; index < modifiedItems.size(); index++) {
			double similarity = comparator.similarity(baselineItem, (Element) modifiedItems.get(index));
			if (similarity <= best) {
				secondBest = Math.max(secondBest, similarity);
				continue;
			}
			secondBest = best;
			best = similarity;
			bestIndex = index;
		}
		if (bestIndex < 0 || best < LOOK_ALIKE || best == secondBest) return -1;
		Element candidate = (Element) modifiedItems.get(bestIndex);
		for (Object rival : baselineItems) {
			if (rival == baselineItem) continue;
			if (comparator.similarity((Element) rival, candidate) >= best) return -1;
		}
		return bestIndex;
	}

	// an item with nothing but a name pairs only when it is the one of its kind left on each side; otherwise -1
	private static int indexOfLoneNamed(Element baselineItem, List modifiedItems, List baselineItems) {
		for (Object rival : baselineItems) {
			if (rival != baselineItem && baselineItem.getName().equals(((Element) rival).getName())) return -1;
		}
		int found = -1;
		for (int index = 0; index < modifiedItems.size(); index++) {
			Element modifiedItem = (Element) modifiedItems.get(index);
			if (!baselineItem.getName().equals(modifiedItem.getName())) continue;
			if (0 <= found || !XmlElementComparator.hasOnlyAName(modifiedItem)) return -1;
			found = index;
		}
		return found;
	}

	private ArrayList sortElementList(List list) {

		Element listArray [] = (Element [])list.toArray(new Element[list.size()]);
		Arrays.sort(listArray, new VCMLComparator.VCMLElementSorter());
		ArrayList sortedList = new ArrayList(Arrays.asList(listArray));

		return sortedList;
	}
}
