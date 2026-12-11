package org.vcell.api.mapping.dictionary;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.dictionary.ModelReaction;
import org.vcell.api.dto.dictionary.ModelReactionParticipant;
import org.vcell.api.dto.dictionary.ModelReactionType;
import org.vcell.api.dto.dictionary.ModelReactions;
import org.vcell.api.dto.dictionary.ReactionParticipantRole;
import org.vcell.api.dto.dictionary.ReactionSources;
import org.vcell.api.dto.dictionary.SpeciesNameMatches;
import org.vcell.api.mapping.dictionary.ReactionSearchMapper.ReactionSearch;
import org.vcell.util.document.BioModelInfo;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VCDocumentInfo;

import cbit.vcell.dictionary.DBNonFormalUnboundSpecies;
import cbit.vcell.model.DBFormalSpecies;
import cbit.vcell.model.ReactionDescription;
import cbit.vcell.model.ReactionDescription.ReactionType;
import cbit.vcell.model.ReactionQuerySpec;
import cbit.vcell.model.ReactionStepInfo;

/** Round trips of the reaction searches' results and parameters, and of the species-name matches (style §2.1 rule 4). */
@Tag("Fast")
public class ReactionMappersTest {

    /** A reaction as {@code ReactStepTable.getUserReactionList} builds it from its rows. */
    static ReactionDescription simple() {
        ReactionDescription rd = new ReactionDescription("r0", ReactionType.REACTTYPE_SIMPLE_REVERSIBLE,
                new KeyValue("91347998"), new KeyValue("201"), new KeyValue("91347990"));
        rd.addReactionElement(new DBNonFormalUnboundSpecies("RanC_cyt"), 1, ReactionDescription.RX_ELEMENT_REACTANT);
        rd.addReactionElement(new DBNonFormalUnboundSpecies("C_cyt"), 1, ReactionDescription.RX_ELEMENT_PRODUCT);
        rd.addReactionElement(new DBNonFormalUnboundSpecies("Ran_cyt"), 2, ReactionDescription.RX_ELEMENT_PRODUCT);
        rd.addReactionElement(new DBNonFormalUnboundSpecies("Enz"), 0, ReactionDescription.RX_ELEMENT_CATALYST);
        return rd;
    }

    static ReactionDescription flux() {
        ReactionDescription rd = new ReactionDescription("flux0", ReactionType.REACTTYPE_FLUX_REVERSIBLE,
                new KeyValue("91348002"), new KeyValue("201"), new KeyValue("91347991"));
        rd.addReactionElement(new DBNonFormalUnboundSpecies("RanC"), 1, ReactionDescription.RX_ELEMENT_FLUX);
        rd.addReactionElement(new DBNonFormalUnboundSpecies("RanC"), 1, ReactionDescription.RX_ELEMENT_FLUX);
        rd.addReactionElement(new DBNonFormalUnboundSpecies("Pump"), 0, ReactionDescription.RX_ELEMENT_CATALYST);
        return rd;
    }

    /** Everything the reaction wizard reads of a reaction, in element order. */
    static List<String> fingerprint(ReactionDescription rd) {
        List<String> f = new ArrayList<>(List.of(rd.getReactionName(), String.valueOf(rd.getReactionType()),
                String.valueOf(rd.getVCellRXID()), String.valueOf(rd.getVCellBioModelID()), String.valueOf(rd.getVCellStructRef()),
                String.valueOf(rd.isFluxReaction())));
        for (int i = 0; i < rd.elementCount(); i++) {
            f.add(rd.getReactionElement(i).getPreferredName() + "/" + rd.getType(i) + "/" + rd.getStoich(i));
        }
        return f;
    }

    @Test
    public void simpleReactionRoundTrips() {
        ReactionDescription in = simple();
        ModelReaction wire = ModelReactionMapper.toWire(in);
        assertEquals(ModelReactionType.SIMPLE_REVERSIBLE, wire.type());
        assertEquals(4, wire.participants().size());
        assertEquals(fingerprint(in), fingerprint(ModelReactionMapper.toDomain(wire)));
    }

    @Test
    public void aFluxSpeciesIsSentOnceAndRestoredTwice() {
        ReactionDescription in = flux();
        ModelReaction wire = ModelReactionMapper.toWire(in);
        assertEquals(List.of(new ModelReactionParticipant("RanC", ReactionParticipantRole.FLUX, 1),
                new ModelReactionParticipant("Pump", ReactionParticipantRole.CATALYST, 0)), wire.participants());
        ReactionDescription back = ModelReactionMapper.toDomain(wire);
        assertEquals(fingerprint(in), fingerprint(back));
        assertTrue(back.isFluxReaction());
    }

    @Test
    public void wireToDomainToWire() {
        ModelReactions wire = ModelReactionMapper.toWire(new ReactionDescription[]{simple(), flux()}, true);
        assertEquals(wire, ModelReactionMapper.toWire(ModelReactionMapper.toDomain(wire), true));
    }

    @Test
    public void anUnknownTypeIsAbsent() {
        ReactionDescription rd = new ReactionDescription("x", null, new KeyValue("1"), new KeyValue("2"), new KeyValue("3"));
        assertNull(ModelReactionMapper.toWire(rd).type());
        assertNull(ModelReactionMapper.toDomain(ModelReactionMapper.toWire(rd)).getReactionType());
        ReactionDescription unknown = new ReactionDescription("x", ReactionType.UNKNOWN_REACTIONTYPE, new KeyValue("1"),
                new KeyValue("2"), new KeyValue("3"));
        assertNull(ModelReactionMapper.toWire(unknown).type());
    }

    @Test
    public void aRoleThisClientDoesNotKnowIsRefused() {
        ModelReaction r = new ModelReaction("1", "x", null, "2", "3",
                List.of(new ModelReactionParticipant("s", ReactionParticipantRole.UNKNOWN, 1)));
        assertThrows(IllegalArgumentException.class, () -> ModelReactionMapper.toDomain(r));
    }

    @Test
    public void nothingFoundIsNullLikeRpc() {
        assertNull(ModelReactionMapper.toDomain(new ModelReactions(List.of(), false)));
        assertNull(ReactionSourceMapper.toDomain(new ReactionSources(List.of())));
        assertNull(SpeciesNameMatchesMapper.toDomain(new SpeciesNameMatches(List.of(), false)));
    }

    @Test
    public void reactionSourcesRoundTrip() {
        ReactionStepInfo in = new ReactionStepInfo(new KeyValue("91347998"), new User("jdoe", new KeyValue("7")),
                "Calcium wave", "r0", java.sql.Date.valueOf("2026-03-01"), "feature");
        ReactionSources wire = ReactionSourceMapper.toWire(new ReactionStepInfo[]{in});
        assertEquals(LocalDate.of(2026, 3, 1), wire.items().get(0).bioModelSavedOn());
        ReactionStepInfo back = ReactionSourceMapper.toDomain(wire)[0];
        assertEquals(in.getReactionKey(), back.getReactionKey());
        assertEquals(in.getOwner(), back.getOwner());
        assertEquals(in.getOwner().getName(), back.getOwner().getName());
        assertEquals(in.getBioModelName(), back.getBioModelName());
        assertEquals(in.getReactionName(), back.getReactionName());
        assertEquals(in.getStructType(), back.getStructType());
        assertEquals(in.getBioModelVersionDate(), back.getBioModelVersionDate());
        // the desktop prints the date: the same text both ways
        assertEquals(in.getBioModelVersionDate().toString(), back.getBioModelVersionDate().toString());
        assertEquals(in.getDescriptiveText(), back.getDescriptiveText());
        assertEquals(wire, ReactionSourceMapper.toWire(ReactionSourceMapper.toDomain(wire)));
    }

    @Test
    public void speciesNameMatchesRoundTrip() {
        SpeciesNameMatches wire = new SpeciesNameMatches(List.of("300", "201"), false);
        DBFormalSpecies[] domain = SpeciesNameMatchesMapper.toDomain(wire);
        List<VCDocumentInfo> infos = ((DBFormalSpecies.MatchedVCDocumentsFromSearch) domain[0]).getMatchedVCDocumentInfos();
        assertEquals(2, infos.size());
        assertTrue(infos.get(0) instanceof BioModelInfo);
        assertEquals(new KeyValue("300"), infos.get(0).getVersion().getVersionKey());
        assertEquals(wire, SpeciesNameMatchesMapper.toWire(domain, false));
        assertTrue(SpeciesNameMatchesMapper.toWire(null, false).bioModelIds().isEmpty());
    }

    @Test
    public void aSearchByAnyParticipantRoundTrips() {
        ReactionQuerySpec spec = new ReactionQuerySpec("%atp%", entry("1004"));
        ReactionSearch search = ReactionSearchMapper.toSearch(spec);
        assertEquals(new ReactionSearch("%atp%", "1004", null, null, null, null, null, null), search);
        ReactionQuerySpec back = ReactionSearchMapper.toQuerySpec(search);
        assertEquals("%atp%", back.getAnyReactionParticipantLikeString());
        assertEquals(new KeyValue("1004"), back.getAnyReactionParticipantBoundSpecies().getDBFormalSpeciesKey());
        assertNull(back.getReactantLikeString());
    }

    @Test
    public void aSearchByRoleRoundTrips() {
        ReactionQuerySpec spec = new ReactionQuerySpec("%ran%", null, "", entry("2017"), null, entry("1005"));
        ReactionSearch search = ReactionSearchMapper.toSearch(spec);
        assertEquals(new ReactionSearch(null, null, "%ran%", null, null, "2017", null, "1005"), search);
        ReactionQuerySpec back = ReactionSearchMapper.toQuerySpec(search);
        assertEquals("%ran%", back.getReactantLikeString());
        assertNull(back.getReactantBoundSpecies());
        assertNull(back.getCatalystLikeString());
        assertEquals(new KeyValue("2017"), back.getCatalystBoundSpecies().getDBFormalSpeciesKey());
        assertEquals(new KeyValue("1005"), back.getProductBoundSpecies().getDBFormalSpeciesKey());
        assertNull(back.getAnyReactionParticipantLikeString());
    }

    @Test
    public void theTwoFormsAreExclusive() {
        assertThrows(IllegalArgumentException.class, () -> ReactionSearchMapper.toQuerySpec(
                new ReactionSearch("%a%", null, "%b%", null, null, null, null, null)));
    }

    private static DBFormalSpecies entry(String id) {
        return new cbit.vcell.dictionary.FormalCompound(new KeyValue(id),
                new cbit.vcell.dictionary.CompoundInfo("C0", new String[]{"n"}, null, null, null));
    }
}
