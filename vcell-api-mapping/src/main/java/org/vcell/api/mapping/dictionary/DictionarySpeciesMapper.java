package org.vcell.api.mapping.dictionary;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.vcell.api.dto.dictionary.DictionaryCompound;
import org.vcell.api.dto.dictionary.DictionaryCompounds;
import org.vcell.api.dto.dictionary.DictionaryEnzyme;
import org.vcell.api.dto.dictionary.DictionaryEnzymes;
import org.vcell.api.dto.dictionary.DictionaryProtein;
import org.vcell.api.dto.dictionary.DictionaryProteins;
import org.vcell.util.document.KeyValue;

import cbit.vcell.dictionary.BoundCompound;
import cbit.vcell.dictionary.BoundEnzyme;
import cbit.vcell.dictionary.BoundProtein;
import cbit.vcell.dictionary.CompoundInfo;
import cbit.vcell.dictionary.EnzymeInfo;
import cbit.vcell.dictionary.FormalCompound;
import cbit.vcell.dictionary.FormalEnzyme;
import cbit.vcell.dictionary.FormalProtein;
import cbit.vcell.dictionary.ProteinInfo;
import cbit.vcell.model.DBFormalSpecies;
import cbit.vcell.model.DBSpecies;
import cbit.vcell.model.FormalSpeciesType;

/**
 * Maps the dictionary searches between the wire and what the RPC method {@code getDatabaseSpecies} takes and returns
 * (docs/api-v2-database-families-design.md §2.9): the search's {@code field} values and {@code scope}, and the entries
 * ({@link FormalCompound}, {@link BoundCompound} and their enzyme and protein equivalents). The server maps the
 * domain result to the wire; the desktop maps it back, so the reaction wizard's species search gets the same objects
 * either way.
 */
public final class DictionarySpeciesMapper {

    private DictionarySpeciesMapper() {
    }

    // ------------------------------------------------------------------ the search: fields and scope

    /** {@code scope}: every entry, entries bound to a species in some saved model, or in the caller's own models. */
    public static final String SCOPE_ALL = "all";
    public static final String SCOPE_BOUND = "bound";
    public static final String SCOPE_MINE = "mine";
    public static final List<String> SCOPES = List.of(SCOPE_ALL, SCOPE_BOUND, SCOPE_MINE);

    /** The {@code field} values of a compound search, with the {@code restrictSearch} bit of each. */
    public static final Map<String, Integer> COMPOUND_FIELDS = fields(
            "name", FormalSpeciesType.COMPOUND_ALIAS,
            "kegg-id", FormalSpeciesType.COMPOUND_KEGGID,
            "cas-id", FormalSpeciesType.COMPOUND_CASID,
            "formula", FormalSpeciesType.COMPOUND_FORMULA);

    /** The {@code field} values of an enzyme search, with the {@code restrictSearch} bit of each. */
    public static final Map<String, Integer> ENZYME_FIELDS = fields(
            "name", FormalSpeciesType.ENZYME_ALIAS,
            "ec-number", FormalSpeciesType.ENZYME_ECNUMBER,
            "systematic-name", FormalSpeciesType.ENZYME_SYSNAME,
            "reaction", FormalSpeciesType.ENZYME_REACTION,
            "cas-id", FormalSpeciesType.ENZYME_CASID);

    /** The {@code field} values of a protein search, with the {@code restrictSearch} bit of each. */
    public static final Map<String, Integer> PROTEIN_FIELDS = fields(
            "name", FormalSpeciesType.PROTEIN_ALIAS,
            "organism", FormalSpeciesType.PROTEIN_ORGANISM,
            "accession", FormalSpeciesType.PROTEIN_ACCESSION,
            "swiss-prot-id", FormalSpeciesType.PROTEIN_SWISSPROTID,
            "keyword", FormalSpeciesType.PROTEIN_KEYWORD,
            "description", FormalSpeciesType.PROTEIN_DESCR);

    private static Map<String, Integer> fields(Object... pairs) {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            m.put((String) pairs[i], (Integer) pairs[i + 1]);
        }
        return java.util.Collections.unmodifiableMap(m);
    }

    /** The {@code field} values of {@code type}'s search (compound, enzyme or protein). */
    public static Map<String, Integer> fieldsOf(FormalSpeciesType type) {
        if (FormalSpeciesType.compound.equals(type)) return COMPOUND_FIELDS;
        if (FormalSpeciesType.enzyme.equals(type)) return ENZYME_FIELDS;
        if (FormalSpeciesType.protein.equals(type)) return PROTEIN_FIELDS;
        throw new IllegalArgumentException("not a dictionary entry type: " + type);
    }

    /**
     * Desktop: the {@code field} values for {@code restrictSearch}, in the order of {@link #fieldsOf}.
     *
     * @throws IllegalArgumentException if {@code restrictSearch} has a bit with no field (an id search, which no v2
     *                                  search offers)
     */
    public static List<String> fieldNames(FormalSpeciesType type, int restrictSearch) {
        List<String> names = new ArrayList<>();
        int covered = 0;
        for (Map.Entry<String, Integer> e : fieldsOf(type).entrySet()) {
            if ((restrictSearch & e.getValue()) != 0) {
                names.add(e.getKey());
                covered |= e.getValue();
            }
        }
        if (covered != restrictSearch) {
            throw new IllegalArgumentException("restrictSearch 0x" + Integer.toHexString(restrictSearch)
                    + " has bits no " + type.getName() + " search field maps");
        }
        return names;
    }

    /** Server: the {@code restrictSearch} bits of {@code fieldNames}, which must all be fields of {@code type}. */
    public static int restrictSearch(FormalSpeciesType type, List<String> fieldNames) {
        Map<String, Integer> fields = fieldsOf(type);
        int bits = 0;
        for (String f : fieldNames) {
            Integer bit = fields.get(f);
            if (bit == null) {
                throw new IllegalArgumentException("not a " + type.getName() + " search field: " + f);
            }
            bits |= bit;
        }
        return bits;
    }

    /** Desktop: the {@code scope} of RPC's {@code isBound} and {@code bOnlyUser} flags. */
    public static String scope(boolean isBound, boolean onlyUser) {
        if (onlyUser) {
            if (!isBound) {
                throw new IllegalArgumentException("onlyUser needs isBound (as the RPC method requires)");
            }
            return SCOPE_MINE;
        }
        return isBound ? SCOPE_BOUND : SCOPE_ALL;
    }

    /** Server: RPC's {@code isBound} for a valid {@code scope}. */
    public static boolean isBound(String scope) {
        return SCOPE_BOUND.equals(scope) || SCOPE_MINE.equals(scope);
    }

    /** Server: RPC's {@code bOnlyUser} for a valid {@code scope}. */
    public static boolean onlyUser(String scope) {
        return SCOPE_MINE.equals(scope);
    }

    // ------------------------------------------------------------------ domain to wire

    /**
     * Domain to wire: a compound search's result ({@code null} when nothing matched, as RPC returns).
     *
     * @throws IllegalArgumentException if an entry is not a compound
     */
    public static DictionaryCompounds compounds(DBFormalSpecies[] found, boolean truncated) {
        List<DictionaryCompound> items = new ArrayList<>();
        for (DBFormalSpecies s : nonNull(found)) {
            CompoundInfo info = (CompoundInfo) info(s, CompoundInfo.class);
            items.add(new DictionaryCompound(s.getDBFormalSpeciesKey().toString(), info.getFormalID(),
                    List.of(info.getNames()), info.getFormula(), info.getCasID(), bindingId(s)));
        }
        return new DictionaryCompounds(List.copyOf(items), truncated);
    }

    /** Domain to wire: an enzyme search's result. */
    public static DictionaryEnzymes enzymes(DBFormalSpecies[] found, boolean truncated) {
        List<DictionaryEnzyme> items = new ArrayList<>();
        for (DBFormalSpecies s : nonNull(found)) {
            EnzymeInfo info = (EnzymeInfo) info(s, EnzymeInfo.class);
            items.add(new DictionaryEnzyme(s.getDBFormalSpeciesKey().toString(), info.getFormalID(),
                    List.of(info.getNames()), info.getReaction(), info.getSysname(), info.getCasID(), bindingId(s)));
        }
        return new DictionaryEnzymes(List.copyOf(items), truncated);
    }

    /** Domain to wire: a protein search's result. An unknown molecular weight ({@link ProteinInfo#UNKNOWN_MW}) is null. */
    public static DictionaryProteins proteins(DBFormalSpecies[] found, boolean truncated) {
        List<DictionaryProtein> items = new ArrayList<>();
        for (DBFormalSpecies s : nonNull(found)) {
            ProteinInfo info = (ProteinInfo) info(s, ProteinInfo.class);
            double mw = info.getMolecularWeight();
            items.add(new DictionaryProtein(s.getDBFormalSpeciesKey().toString(), info.getFormalID(),
                    List.of(info.getNames()), info.getOrganism(), info.getAccession(), info.getKeyWords(),
                    info.getDescription(), mw == ProteinInfo.UNKNOWN_MW ? null : mw, bindingId(s)));
        }
        return new DictionaryProteins(List.copyOf(items), truncated);
    }

    /** How many names the entries carry: what RPC's {@code rowLimit} counts. */
    public static int nameCount(DBFormalSpecies[] found) {
        int n = 0;
        for (DBFormalSpecies s : nonNull(found)) {
            n += s.getFormalSpeciesInfo().getNames().length;
        }
        return n;
    }

    private static List<DBFormalSpecies> nonNull(DBFormalSpecies[] found) {
        return found == null ? List.of() : Arrays.asList(found);
    }

    private static Object info(DBFormalSpecies s, Class<?> expected) {
        Object info = s.getFormalSpeciesInfo();
        if (!expected.isInstance(info)) {
            throw new IllegalArgumentException("expected a " + expected.getSimpleName() + ", got " + info.getClass().getSimpleName());
        }
        return info;
    }

    private static String bindingId(DBFormalSpecies s) {
        return s instanceof DBSpecies b ? b.getDBSpeciesKey().toString() : null;
    }

    // ------------------------------------------------------------------ wire to domain

    /**
     * Wire to domain: what RPC {@code getDatabaseSpecies} returns for this result: {@code null} when nothing matched,
     * a {@code BoundCompound[]} when the entries carry bindings, a {@code FormalCompound[]} otherwise.
     */
    public static DBFormalSpecies[] toDomain(DictionaryCompounds result) {
        List<DictionaryCompound> items = result == null || result.items() == null ? List.of() : result.items();
        if (items.isEmpty()) {
            return null;
        }
        boolean bound = items.get(0).bindingId() != null;
        DBFormalSpecies[] out = bound ? new BoundCompound[items.size()] : new FormalCompound[items.size()];
        for (int i = 0; i < out.length; i++) {
            DictionaryCompound c = items.get(i);
            FormalCompound formal = new FormalCompound(new KeyValue(c.compoundId()),
                    new CompoundInfo(c.keggId(), c.names().toArray(new String[0]), c.formula(), c.casId(), null));
            out[i] = bound ? new BoundCompound(new KeyValue(requireBinding(c.bindingId(), c.compoundId())), formal) : formal;
        }
        return out;
    }

    /** As {@link #toDomain(DictionaryCompounds)}, for enzymes. */
    public static DBFormalSpecies[] toDomain(DictionaryEnzymes result) {
        List<DictionaryEnzyme> items = result == null || result.items() == null ? List.of() : result.items();
        if (items.isEmpty()) {
            return null;
        }
        boolean bound = items.get(0).bindingId() != null;
        DBFormalSpecies[] out = bound ? new BoundEnzyme[items.size()] : new FormalEnzyme[items.size()];
        for (int i = 0; i < out.length; i++) {
            DictionaryEnzyme e = items.get(i);
            FormalEnzyme formal = new FormalEnzyme(new KeyValue(e.enzymeId()),
                    new EnzymeInfo(e.ecNumber(), e.names().toArray(new String[0]), e.reaction(), e.systematicName(), e.casId()));
            out[i] = bound ? new BoundEnzyme(new KeyValue(requireBinding(e.bindingId(), e.enzymeId())), formal) : formal;
        }
        return out;
    }

    /** As {@link #toDomain(DictionaryCompounds)}, for proteins. */
    public static DBFormalSpecies[] toDomain(DictionaryProteins result) {
        List<DictionaryProtein> items = result == null || result.items() == null ? List.of() : result.items();
        if (items.isEmpty()) {
            return null;
        }
        boolean bound = items.get(0).bindingId() != null;
        DBFormalSpecies[] out = bound ? new BoundProtein[items.size()] : new FormalProtein[items.size()];
        for (int i = 0; i < out.length; i++) {
            DictionaryProtein p = items.get(i);
            double mw = p.molecularWeight() == null ? ProteinInfo.UNKNOWN_MW : p.molecularWeight();
            FormalProtein formal = new FormalProtein(new KeyValue(p.proteinId()),
                    new ProteinInfo(p.swissProtId(), p.names().toArray(new String[0]), p.organism(), p.accession(),
                            p.keywords(), p.description(), mw));
            out[i] = bound ? new BoundProtein(new KeyValue(requireBinding(p.bindingId(), p.proteinId())), formal) : formal;
        }
        return out;
    }

    private static String requireBinding(String bindingId, String entryId) {
        if (bindingId == null) {
            throw new IllegalArgumentException("entry " + entryId + " has no binding in a result of bound entries");
        }
        return bindingId;
    }
}
