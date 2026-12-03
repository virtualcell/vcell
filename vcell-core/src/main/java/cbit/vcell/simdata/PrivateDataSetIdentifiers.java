package cbit.vcell.simdata;

import java.util.HashMap;
import java.util.Map;

import cbit.vcell.parser.SymbolTable;
import cbit.vcell.parser.SymbolTableEntry;

/**
 * A dataset's symbol table for one binding of one expression: every {@link DataSetIdentifier} it answers is a copy of
 * the dataset's own, made once per name for this table and seen by nothing else.
 *
 * <p>Function evaluation numbers an expression's arguments by {@link DataSetIdentifier#setIndex} and reads the numbers
 * back while it evaluates ({@code ASTIdNode.evaluateVector}). Bound to the dataset's shared identifiers, two functions
 * using one variable at different argument positions overwrote each other's numbers when evaluated at the same time,
 * in the data service and the /api/v2 data area alike, and returned wrong values without an error (the
 * field-values design's step 4 review). Bound through this table, an evaluation numbers only its own copies. The
 * copies carry everything an identifier is (name, variable type, domain, function or not) except the number.
 */
final class PrivateDataSetIdentifiers implements SymbolTable {

    private final SymbolTable dataset;
    private final Map<String, SymbolTableEntry> copies = new HashMap<>();

    PrivateDataSetIdentifiers(SymbolTable dataset) {
        this.dataset = dataset;
    }

    @Override
    public synchronized SymbolTableEntry getEntry(String identifier) {
        SymbolTableEntry copy = copies.get(identifier);
        if (copy != null) {
            return copy;
        }
        SymbolTableEntry entry = dataset.getEntry(identifier);
        if (entry instanceof DataSetIdentifier dsi) {
            copy = new DataSetIdentifier(dsi.getName(), dsi.getVariableType(), dsi.getDomain(), dsi.isFunction());
            copies.put(identifier, copy);
            return copy;
        }
        return entry;
    }

    @Override
    public void getEntries(Map<String, SymbolTableEntry> entryMap) {
        Map<String, SymbolTableEntry> all = new HashMap<>();
        dataset.getEntries(all);
        for (Map.Entry<String, SymbolTableEntry> e : all.entrySet()) {
            entryMap.put(e.getKey(), e.getValue() instanceof DataSetIdentifier ? getEntry(e.getKey()) : e.getValue());
        }
    }

    @Override
    public boolean allowPartialBinding() {
        return dataset.allowPartialBinding();
    }
}
