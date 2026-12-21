package org.vcell.client.undo;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Names an edit for the Edit menu ("Undo Delete Reaction r1") by comparing the document's VCML before and after it.
 * VCell's editors change the model directly, with no event that says what an edit was, but the two snapshots a history
 * step is made of do: which named elements (species, reactions, applications, ...) appeared, disappeared, were renamed or
 * changed, and whether only the diagram's layout moved.
 * <br/>
 * Adds and deletes name the outermost kind involved (deleting a compartment deletes what was in it); changes name the
 * innermost (editing a reaction's kinetics also regenerates every application's math).
 */
public final class VcmlEditDescriber {
	private static final int MAX_NAME_LENGTH = 30;
	private static final Pattern DIAGRAM_BLOCK = Pattern.compile("<Diagram\\b[^>]*?(?:/>|>.*?</Diagram>)", Pattern.DOTALL);

	/**
	 * A kind of named VCML element.
	 * @param tag          the element's tag
	 * @param singular     what users call one ("Reaction")
	 * @param plural       and several ("Reactions")
	 * @param hasIdentity  whether appearing, disappearing or a new name means the user added, deleted or renamed one
	 *                     (false for elements whose names follow something else, such as an application's geometry)
	 * @param withinTag    only elements inside this element count (null: anywhere), as global parameters are inside
	 *                     ModelParameters while kinetics parameters are not
	 * @param showName     whether a label names the element ("Edit Reaction r1") or only its kind ("Edit Math")
	 */
	record ElementKind(String tag, String singular, String plural, boolean hasIdentity, String withinTag, boolean showName) {
		private Pattern startPattern(){
			return Pattern.compile("<" + this.tag + "\\b[^>]*?\\bName=\"([^\"]*)\"");
		}

		// any start tag of the kind, named or not: the math of a new math model has no name yet
		private Pattern anyStartPattern(){
			return Pattern.compile("<" + this.tag + "(?=[\\s/>])[^>]*>");
		}
	}

	// an element's name (null if it has none) and its whole text
	private record Block(String name, String text) {
	}

	private static final ElementKind APPLICATION = new ElementKind("SimulationSpec", "Application", "Applications", true, null, true);
	private static final ElementKind SIMULATION = new ElementKind("Simulation", "Simulation", "Simulations", true, null, true);
	private static final ElementKind COMPARTMENT = new ElementKind("Feature", "Compartment", "Compartments", true, null, true);
	private static final ElementKind MEMBRANE = new ElementKind("Membrane", "Membrane", "Membranes", true, null, true);
	private static final ElementKind REACTION = new ElementKind("SimpleReaction", "Reaction", "Reactions", true, null, true);
	private static final ElementKind FLUX = new ElementKind("FluxStep", "Flux Reaction", "Flux Reactions", true, null, true);
	private static final ElementKind RULE = new ElementKind("ReactionRule", "Reaction Rule", "Reaction Rules", true, null, true);
	private static final ElementKind MOLECULE = new ElementKind("MolecularType", "Molecule", "Molecules", true, null, true);
	private static final ElementKind OBSERVABLE = new ElementKind("Observable", "Observable", "Observables", true, null, true);
	private static final ElementKind SPECIES = new ElementKind("LocalizedCompound", "Species", "Species", true, null, true);
	private static final ElementKind PARAMETER = new ElementKind("Parameter", "Parameter", "Parameters", true, "ModelParameters", true);
	private static final ElementKind GEOMETRY = new ElementKind("Geometry", "Geometry", "Geometries", false, null, true);
	private static final ElementKind MATH = new ElementKind("MathDescription", "Math", "Math", false, null, false);

	/** For BioModel documents. */
	public static final VcmlEditDescriber BIOMODEL = new VcmlEditDescriber(
			List.of(APPLICATION, SIMULATION, COMPARTMENT,
					MEMBRANE, REACTION, FLUX, RULE,
					MOLECULE, OBSERVABLE, SPECIES, PARAMETER),
			List.of(SIMULATION, PARAMETER, REACTION, FLUX,
					RULE, SPECIES, OBSERVABLE, MOLECULE,
					MEMBRANE, COMPARTMENT, GEOMETRY, APPLICATION));

	/** For MathModel documents. */
	public static final VcmlEditDescriber MATHMODEL = new VcmlEditDescriber(
			List.of(SIMULATION),
			List.of(SIMULATION, GEOMETRY, MATH));

	private final List<ElementKind> outermostFirst; // kinds whose adds, deletes and renames are named, containers first
	private final List<ElementKind> innermostFirst; // kinds whose changes are named, most specific first

	VcmlEditDescriber(List<ElementKind> outermostFirst, List<ElementKind> innermostFirst){
		this.outermostFirst = List.copyOf(outermostFirst);
		this.innermostFirst = List.copyOf(innermostFirst);
	}

	/**
	 * @param beforeVcml the document before the edit
	 * @param afterVcml  the document after it
	 * @return what the edit did, such as "Add Species s1", "Rename r0 to binding", "Edit Reaction r0" or "Move in
	 * Diagram"; null if it cannot tell
	 */
	public String describe(String beforeVcml, String afterVcml){
		if (null == beforeVcml || null == afterVcml || beforeVcml.equals(afterVcml)) return null;
		return this.describeWithoutPixels(VcmlEditDescriber.withoutPixels(beforeVcml), VcmlEditDescriber.withoutPixels(afterVcml));
	}

	private String describeWithoutPixels(String beforeVcml, String afterVcml){
		String identityChange = this.describeIdentityChange(beforeVcml, afterVcml);
		if (null != identityChange) return identityChange;
		String contentChange = this.describeContentChange(beforeVcml, afterVcml);
		if (null != contentChange) return contentChange;
		if (VcmlEditDescriber.withoutDiagrams(beforeVcml).equals(VcmlEditDescriber.withoutDiagrams(afterVcml))) return "Move in Diagram";
		return null;
	}

	// the document with each image's pixels replaced by a hash of them, so a large image is scanned once, not per kind
	static String withoutPixels(String vcml){
		String openTag = "<ImageData";
		String closeTag = "</ImageData>";
		int start = vcml.indexOf(openTag);
		if (start < 0) return vcml;
		StringBuilder stripped = new StringBuilder();
		int copiedTo = 0;
		while (start >= 0) {
			int contentStart = vcml.indexOf('>', start) + 1;
			int contentEnd = vcml.indexOf(closeTag, contentStart);
			if (0 == contentStart || contentEnd < 0 || '/' == vcml.charAt(contentStart - 2)) break;
			stripped.append(vcml, copiedTo, contentStart).append(vcml.substring(contentStart, contentEnd).hashCode());
			copiedTo = contentEnd;
			start = vcml.indexOf(openTag, contentEnd);
		}
		return stripped.append(vcml, copiedTo, vcml.length()).toString();
	}

	// elements added, deleted or renamed: the outermost kind with any decides
	private String describeIdentityChange(String beforeVcml, String afterVcml){
		for (ElementKind kind : this.outermostFirst) {
			List<String> beforeNames = VcmlEditDescriber.namesOf(kind, beforeVcml);
			List<String> afterNames = VcmlEditDescriber.namesOf(kind, afterVcml);
			List<String> added = VcmlEditDescriber.minus(afterNames, beforeNames);
			List<String> removed = VcmlEditDescriber.minus(beforeNames, afterNames);
			if (added.isEmpty() && removed.isEmpty()) continue;
			if (1 == added.size() && 1 == removed.size()) {
				return "Rename " + VcmlEditDescriber.shortened(removed.get(0)) + " to " + VcmlEditDescriber.shortened(added.get(0));
			}
			if (removed.isEmpty()) return VcmlEditDescriber.countedLabel("Add", kind, added);
			if (added.isEmpty()) return VcmlEditDescriber.countedLabel("Delete", kind, removed);
			return null; // adds and deletes of one kind together, as a paste that replaces: no single name fits
		}
		return null;
	}

	// same names, different content: the innermost kind with a change decides
	private String describeContentChange(String beforeVcml, String afterVcml){
		String beforeWithoutDiagrams = VcmlEditDescriber.withoutDiagrams(beforeVcml);
		String afterWithoutDiagrams = VcmlEditDescriber.withoutDiagrams(afterVcml);
		for (ElementKind kind : this.innermostFirst) {
			Map<String, Block> beforeBlocks = VcmlEditDescriber.blocksOf(kind, beforeWithoutDiagrams);
			Map<String, Block> afterBlocks = VcmlEditDescriber.blocksOf(kind, afterWithoutDiagrams);
			List<String> changed = VcmlEditDescriber.changedNames(kind, beforeBlocks, afterBlocks);
			if (changed.isEmpty()) continue;
			if (!kind.showName()) return "Edit " + kind.singular();
			return VcmlEditDescriber.countedLabel("Edit", kind, changed);
		}
		return null;
	}

	// the names of the elements in both whose text differs (the kind's name for one with no name of its own)
	private static List<String> changedNames(ElementKind kind, Map<String, Block> beforeBlocks, Map<String, Block> afterBlocks){
		List<String> changed = new ArrayList<>();
		for (Map.Entry<String, Block> afterBlock : afterBlocks.entrySet()) {
			Block beforeBlock = beforeBlocks.get(afterBlock.getKey());
			if (null == beforeBlock || beforeBlock.text().equals(afterBlock.getValue().text())) continue;
			String name = afterBlock.getValue().name();
			changed.add(null != name ? name : kind.singular());
		}
		return changed;
	}

	private static String countedLabel(String verb, ElementKind kind, List<String> names){
		if (1 == names.size()) return verb + " " + kind.singular() + " " + VcmlEditDescriber.shortened(names.get(0));
		return verb + " " + names.size() + " " + kind.plural();
	}

	// the names of a kind's elements, once per element (a name can repeat, as simulations in different applications)
	static List<String> namesOf(ElementKind kind, String vcml){
		List<String> names = new ArrayList<>();
		for (String region : VcmlEditDescriber.regionsFor(kind, vcml)) {
			Matcher matcher = kind.startPattern().matcher(region);
			while (matcher.find()) names.add(VcmlEditDescriber.unescaped(matcher.group(1)));
		}
		return names;
	}

	// each element's text, keyed so the same element matches before and after: by name (a repeated name numbered) for
	// kinds with identity; by position for the others, whose names follow other things and may be missing
	private static Map<String, Block> blocksOf(ElementKind kind, String vcml){
		Map<String, Block> blocks = new LinkedHashMap<>();
		Map<String, Integer> occurrences = new HashMap<>();
		Pattern namePattern = Pattern.compile("\\bName=\"([^\"]*)\"");
		for (String region : VcmlEditDescriber.regionsFor(kind, vcml)) {
			VcmlEditDescriber.addBlocks(kind, region, namePattern, blocks, occurrences);
		}
		return blocks;
	}

	// adds the kind's elements in one region to blocks, keyed as blocksOf says; occurrences counts the names seen so far
	private static void addBlocks(ElementKind kind, String region, Pattern namePattern, Map<String, Block> blocks,
			Map<String, Integer> occurrences){
		Matcher matcher = (kind.hasIdentity() ? kind.startPattern() : kind.anyStartPattern()).matcher(region);
		while (matcher.find()) {
			String text = VcmlEditDescriber.elementText(kind.tag(), region, matcher.start());
			if (!kind.hasIdentity()) {
				Matcher nameMatcher = namePattern.matcher(matcher.group());
				String name = nameMatcher.find() ? VcmlEditDescriber.unescaped(nameMatcher.group(1)) : null;
				blocks.put("#" + blocks.size(), new Block(name, text));
				continue;
			}
			String name = VcmlEditDescriber.unescaped(matcher.group(1));
			int occurrence = occurrences.merge(name, 1, Integer::sum);
			blocks.put(1 == occurrence ? name : name + "#" + occurrence, new Block(name, text));
		}
	}

	// where a kind's elements are: inside its withinTag elements, or the whole document
	private static List<String> regionsFor(ElementKind kind, String vcml){
		if (null == kind.withinTag()) return List.of(vcml);
		List<String> regions = new ArrayList<>();
		String openTag = "<" + kind.withinTag();
		String closeTag = "</" + kind.withinTag() + ">";
		int searchFrom = 0;
		while (true) {
			int start = vcml.indexOf(openTag, searchFrom);
			if (start < 0) return regions;
			int end = vcml.indexOf(closeTag, start);
			if (end < 0) return regions;
			regions.add(vcml.substring(start, end));
			searchFrom = end + closeTag.length();
		}
	}

	// the text of the element starting at start: to its "/>" if it closes itself, else to its matching end tag
	private static String elementText(String tag, String vcml, int start){
		int startTagEnd = vcml.indexOf('>', start);
		if (startTagEnd < 0) return vcml.substring(start);
		if ('/' == vcml.charAt(startTagEnd - 1)) return vcml.substring(start, startTagEnd + 1);
		Pattern tagPattern = Pattern.compile("<(/?)" + tag + "\\b[^>]*?(/?)>");
		Matcher matcher = tagPattern.matcher(vcml);
		matcher.region(startTagEnd + 1, vcml.length());
		int depth = 1;
		while (matcher.find()) {
			if ("/".equals(matcher.group(2))) continue; // a nested element of the same tag that closes itself
			depth += "/".equals(matcher.group(1)) ? -1 : 1;
			if (0 == depth) return vcml.substring(start, matcher.end());
		}
		return vcml.substring(start);
	}

	private static String withoutDiagrams(String vcml){
		return DIAGRAM_BLOCK.matcher(vcml).replaceAll("");
	}

	// what is in the first list and not the second, counting repeats
	private static List<String> minus(List<String> from, List<String> taken){
		List<String> remaining = new ArrayList<>(from);
		for (String name : taken) remaining.remove(name);
		return remaining;
	}

	private static String shortened(String name){
		if (name.length() <= MAX_NAME_LENGTH) return name;
		return name.substring(0, MAX_NAME_LENGTH - 1) + "…";
	}

	private static String unescaped(String attributeValue){
		if (attributeValue.indexOf('&') < 0) return attributeValue;
		return attributeValue.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&");
	}
}
