package org.vcell.api.mapping.dictionary;

import java.util.ArrayList;
import java.util.List;

import org.vcell.api.dto.dictionary.ModelReaction;
import org.vcell.api.dto.dictionary.ModelReactionParticipant;
import org.vcell.api.dto.dictionary.ModelReactionType;
import org.vcell.api.dto.dictionary.ModelReactions;
import org.vcell.api.dto.dictionary.ReactionParticipantRole;
import org.vcell.util.document.KeyValue;

import cbit.vcell.dictionary.DBNonFormalUnboundSpecies;
import cbit.vcell.model.ReactionDescription;
import cbit.vcell.model.ReactionDescription.ReactionType;

/**
 * Maps the reactions saved in BioModels between the wire ({@link ModelReaction}) and what the RPC method
 * {@code getUserReactionDescriptions} returns ({@link ReactionDescription}, built by
 * {@code ReactStepTable.getUserReactionList}): a name, a type, the reaction, BioModel and structure keys, and one
 * {@link DBNonFormalUnboundSpecies} per participant.
 *
 * <p><b>Fluxes.</b> The database stores a flux's species once; RPC's result holds it twice (the inside and outside of
 * the membrane, {@code ReactionDescription.getFluxIndexInside/Outside}). The wire carries it once, and the desktop's
 * mapping adds it twice again, so both paths give the wizard the same object.
 */
public final class ModelReactionMapper {

    private ModelReactionMapper() {
    }

    // ------------------------------------------------------------------ domain to wire

    /** Domain to wire: a search's result ({@code null} when nothing matched, as RPC returns). */
    public static ModelReactions toWire(ReactionDescription[] found, boolean truncated) {
        List<ModelReaction> items = new ArrayList<>();
        if (found != null) {
            for (ReactionDescription rd : found) {
                items.add(toWire(rd));
            }
        }
        return new ModelReactions(List.copyOf(items), truncated);
    }

    /** Domain to wire: one reaction; the doubled flux species is sent once. */
    public static ModelReaction toWire(ReactionDescription rd) {
        List<ModelReactionParticipant> participants = new ArrayList<>();
        int fluxes = 0;
        for (int i = 0; i < rd.elementCount(); i++) {
            char type = rd.getType(i);
            if (type == ReactionDescription.RX_ELEMENT_FLUX && (fluxes++ % 2) == 1) {
                continue; // the second copy of the flux species (inside, outside)
            }
            participants.add(new ModelReactionParticipant(rd.getReactionElement(i).getPreferredName(), role(type),
                    rd.getStoich(i)));
        }
        return new ModelReaction(key(rd.getVCellRXID()), rd.getReactionName(), type(rd.getReactionType()),
                key(rd.getVCellBioModelID()), key(rd.getVCellStructRef()), List.copyOf(participants));
    }

    static ReactionParticipantRole role(char type) {
        return switch (type) {
            case ReactionDescription.RX_ELEMENT_REACTANT -> ReactionParticipantRole.REACTANT;
            case ReactionDescription.RX_ELEMENT_PRODUCT -> ReactionParticipantRole.PRODUCT;
            case ReactionDescription.RX_ELEMENT_CATALYST -> ReactionParticipantRole.CATALYST;
            case ReactionDescription.RX_ELEMENT_FLUX -> ReactionParticipantRole.FLUX;
            default -> throw new IllegalArgumentException("unknown reaction element type " + type);
        };
    }

    /** The wire type; null for none or {@link ReactionType#UNKNOWN_REACTIONTYPE} (the wire's "unknown" is client-side only). */
    static ModelReactionType type(ReactionType type) {
        if (type == null) {
            return null;
        }
        return switch (type) {
            case REACTTYPE_SIMPLE_REVERSIBLE -> ModelReactionType.SIMPLE_REVERSIBLE;
            case REACTTYPE_SIMPLE_IRREVERSIBLE -> ModelReactionType.SIMPLE_IRREVERSIBLE;
            case REACTTYPE_FLUX_REVERSIBLE -> ModelReactionType.FLUX_REVERSIBLE;
            case REACTTYPE_FLUX_IRREVERSIBLE -> ModelReactionType.FLUX_IRREVERSIBLE;
            case UNKNOWN_REACTIONTYPE -> null;
        };
    }

    private static String key(KeyValue key) {
        return key == null ? null : key.toString();
    }

    // ------------------------------------------------------------------ wire to domain

    /** Wire to domain: what RPC returns: {@code null} when nothing matched. */
    public static ReactionDescription[] toDomain(ModelReactions result) {
        List<ModelReaction> items = result == null || result.items() == null ? List.of() : result.items();
        if (items.isEmpty()) {
            return null;
        }
        ReactionDescription[] out = new ReactionDescription[items.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = toDomain(items.get(i));
        }
        return out;
    }

    /**
     * Wire to domain: one reaction, its participants added as {@code ReactStepTable.getUserReactionList} adds them
     * (a flux species twice).
     *
     * @throws IllegalArgumentException for a role or type this client does not know
     */
    public static ReactionDescription toDomain(ModelReaction r) {
        ReactionDescription rd = new ReactionDescription(r.name(), type(r.type()), keyOrNull(r.reactionId()),
                keyOrNull(r.bioModelId()), keyOrNull(r.structureId()));
        for (ModelReactionParticipant p : r.participants()) {
            char role = role(p.role());
            rd.addReactionElement(new DBNonFormalUnboundSpecies(p.speciesContextName()), p.stoichiometry(), role);
            if (role == ReactionDescription.RX_ELEMENT_FLUX) {
                rd.addReactionElement(new DBNonFormalUnboundSpecies(p.speciesContextName()), p.stoichiometry(), role);
            }
        }
        return rd;
    }

    static char role(ReactionParticipantRole role) {
        return switch (role) {
            case REACTANT -> ReactionDescription.RX_ELEMENT_REACTANT;
            case PRODUCT -> ReactionDescription.RX_ELEMENT_PRODUCT;
            case CATALYST -> ReactionDescription.RX_ELEMENT_CATALYST;
            case FLUX -> ReactionDescription.RX_ELEMENT_FLUX;
            case UNKNOWN -> throw new IllegalArgumentException("a reaction participant role this client does not know");
        };
    }

    /** The domain type; none (null on the wire) reads as RPC's {@code fromDatabaseName} of an unknown value: null. */
    static ReactionType type(ModelReactionType type) {
        if (type == null) {
            return null;
        }
        return switch (type) {
            case SIMPLE_REVERSIBLE -> ReactionType.REACTTYPE_SIMPLE_REVERSIBLE;
            case SIMPLE_IRREVERSIBLE -> ReactionType.REACTTYPE_SIMPLE_IRREVERSIBLE;
            case FLUX_REVERSIBLE -> ReactionType.REACTTYPE_FLUX_REVERSIBLE;
            case FLUX_IRREVERSIBLE -> ReactionType.REACTTYPE_FLUX_IRREVERSIBLE;
            case UNKNOWN -> null;
        };
    }

    private static KeyValue keyOrNull(String id) {
        return id == null ? null : new KeyValue(id);
    }
}
