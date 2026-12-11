package org.vcell.api.mapping.dictionary;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.dictionary.DictionaryCompounds;
import org.vcell.api.dto.dictionary.DictionaryEnzymes;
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
import cbit.vcell.model.FormalSpeciesType;

/** Round trips of the dictionary entries and of the search's fields and scope (style §2.1 rule 4). */
@Tag("Fast")
public class DictionarySpeciesMapperTest {

    static FormalCompound atp() {
        return new FormalCompound(new KeyValue("1004"),
                new CompoundInfo("C00002", new String[]{"ATP", "Adenosine 5'-triphosphate"}, "C10H16N5O13P3", "56-65-5", null));
    }

    static FormalEnzyme hexokinase() {
        return new FormalEnzyme(new KeyValue("2017"),
                new EnzymeInfo("2.7.1.1", new String[]{"hexokinase"}, "ATP + D-hexose = ADP + D-hexose 6-phosphate",
                        "ATP:D-hexose 6-phosphotransferase", "9001-51-8"));
    }

    static FormalProtein khk(double mw) {
        return new FormalProtein(new KeyValue("3051"),
                new ProteinInfo("KHK_HUMAN", new String[]{"Ketohexokinase", "Hepatic fructokinase"}, "Homo sapiens",
                        "P50053", "Kinase; Transferase", "Ketohexokinase.", mw));
    }

    @Test
    public void formalCompoundsRoundTrip() {
        DBFormalSpecies[] in = {atp(), new FormalCompound(new KeyValue("1005"),
                new CompoundInfo("C00008", new String[]{"ADP"}, null, null, null))};
        DictionaryCompounds wire = DictionarySpeciesMapper.compounds(in, true);
        assertTrue(wire.truncated());
        assertNull(wire.items().get(0).bindingId());
        DBFormalSpecies[] back = DictionarySpeciesMapper.toDomain(wire);
        assertInstanceOf(FormalCompound[].class, back);
        assertEquals(in.length, back.length);
        for (int i = 0; i < in.length; i++) {
            assertTrue(in[i].compareEqual(back[i]), in[i] + " vs " + back[i]);
        }
    }

    @Test
    public void boundEntriesKeepTheirBinding() {
        BoundCompound c = new BoundCompound(new KeyValue("77"), atp());
        DBFormalSpecies[] back = DictionarySpeciesMapper.toDomain(DictionarySpeciesMapper.compounds(new DBFormalSpecies[]{c}, false));
        assertInstanceOf(BoundCompound[].class, back);
        assertTrue(c.compareEqual(back[0]));

        BoundEnzyme e = new BoundEnzyme(new KeyValue("78"), hexokinase());
        DBFormalSpecies[] backE = DictionarySpeciesMapper.toDomain(DictionarySpeciesMapper.enzymes(new DBFormalSpecies[]{e}, false));
        assertInstanceOf(BoundEnzyme[].class, backE);
        assertTrue(e.compareEqual(backE[0]));

        BoundProtein p = new BoundProtein(new KeyValue("79"), khk(32713));
        DBFormalSpecies[] backP = DictionarySpeciesMapper.toDomain(DictionarySpeciesMapper.proteins(new DBFormalSpecies[]{p}, false));
        assertInstanceOf(BoundProtein[].class, backP);
        assertTrue(p.compareEqual(backP[0]));
        assertEquals(32713, ((ProteinInfo) backP[0].getFormalSpeciesInfo()).getMolecularWeight());
    }

    @Test
    public void enzymeFieldsRoundTrip() {
        DictionaryEnzymes wire = DictionarySpeciesMapper.enzymes(new DBFormalSpecies[]{hexokinase()}, false);
        EnzymeInfo back = (EnzymeInfo) DictionarySpeciesMapper.toDomain(wire)[0].getFormalSpeciesInfo();
        EnzymeInfo in = hexokinase().getEnzymeInfo();
        assertEquals(in.getCasID(), back.getCasID());
        assertEquals(in.getReaction(), back.getReaction());
        assertEquals(in.getSysname(), back.getSysname());
        assertArrayEquals(in.getNames(), back.getNames());
    }

    @Test
    public void unknownProteinWeightIsNullOnTheWire() {
        DictionaryProteins wire = DictionarySpeciesMapper.proteins(new DBFormalSpecies[]{khk(ProteinInfo.UNKNOWN_MW)}, false);
        assertNull(wire.items().get(0).molecularWeight());
        ProteinInfo back = (ProteinInfo) DictionarySpeciesMapper.toDomain(wire)[0].getFormalSpeciesInfo();
        assertEquals(ProteinInfo.UNKNOWN_MW, back.getMolecularWeight());
        assertEquals("Ketohexokinase.", back.getDescription());
        assertEquals("Homo sapiens", back.getOrganism());
    }

    @Test
    public void nothingFoundIsNullLikeRpc() {
        assertTrue(DictionarySpeciesMapper.compounds(null, false).items().isEmpty());
        assertNull(DictionarySpeciesMapper.toDomain(new DictionaryCompounds(List.of(), false)));
        assertNull(DictionarySpeciesMapper.toDomain(new DictionaryEnzymes(List.of(), false)));
        assertNull(DictionarySpeciesMapper.toDomain(new DictionaryProteins(List.of(), false)));
    }

    @Test
    public void aCompoundIsNotAnEnzyme() {
        assertThrows(IllegalArgumentException.class,
                () -> DictionarySpeciesMapper.enzymes(new DBFormalSpecies[]{atp()}, false));
    }

    @Test
    public void searchFieldsRoundTripForEveryType() {
        for (FormalSpeciesType type : List.of(FormalSpeciesType.compound, FormalSpeciesType.enzyme, FormalSpeciesType.protein)) {
            int all = 0;
            for (int bit : DictionarySpeciesMapper.fieldsOf(type).values()) {
                all |= bit;
                List<String> one = DictionarySpeciesMapper.fieldNames(type, bit);
                assertEquals(bit, DictionarySpeciesMapper.restrictSearch(type, one));
            }
            assertTrue(type.bValidProperties(all));
            assertEquals(all, DictionarySpeciesMapper.restrictSearch(type, DictionarySpeciesMapper.fieldNames(type, all)));
        }
    }

    @Test
    public void theDesktopsSearchesMapToTheirFields() {
        // SpeciesQueryPanel.search(): every field but the id, per type
        int compound = FormalSpeciesType.COMPOUND_ALIAS | FormalSpeciesType.COMPOUND_CASID
                | FormalSpeciesType.COMPOUND_FORMULA | FormalSpeciesType.COMPOUND_KEGGID;
        assertEquals(List.of("name", "kegg-id", "cas-id", "formula"),
                DictionarySpeciesMapper.fieldNames(FormalSpeciesType.compound, compound));
    }

    @Test
    public void anIdSearchHasNoField() {
        assertThrows(IllegalArgumentException.class,
                () -> DictionarySpeciesMapper.fieldNames(FormalSpeciesType.compound, FormalSpeciesType.COMPOUND_ID));
        assertThrows(IllegalArgumentException.class,
                () -> DictionarySpeciesMapper.restrictSearch(FormalSpeciesType.compound, List.of("ec-number")));
    }

    @Test
    public void scopeRoundTrips() {
        for (boolean bound : new boolean[]{false, true}) {
            for (boolean mine : new boolean[]{false, true}) {
                if (mine && !bound) {
                    assertThrows(IllegalArgumentException.class, () -> DictionarySpeciesMapper.scope(false, true));
                    continue;
                }
                String scope = DictionarySpeciesMapper.scope(bound, mine);
                assertEquals(bound, DictionarySpeciesMapper.isBound(scope));
                assertEquals(mine, DictionarySpeciesMapper.onlyUser(scope));
            }
        }
    }

    @Test
    public void nameCountIsWhatRowLimitCounts() {
        assertEquals(3, DictionarySpeciesMapper.nameCount(new DBFormalSpecies[]{atp(), hexokinase()}));
        assertEquals(0, DictionarySpeciesMapper.nameCount(null));
    }
}
