package cbit.vcell.client.desktop.biomodel;

/**
 * A table model whose rows have a BioNetGen Definition column (Reactions, Species, Molecules, Observables).
 * Used by the "Copy BioNetGen Definition" item of the right click menu in BioModelEditorModelPanel.
 */
public interface BnglDefinitionProvider {

	/**
	 * The BioNetGen Definition of a row as plain text (no html), the same text the column shows.
	 * Returns null or an empty string when the row has no definition (e.g. a species without a pattern).
	 * The row is the table row, these table models sort their own data, so no view to model conversion is needed.
	 */
	String getBnglDefinition(int row);
}
