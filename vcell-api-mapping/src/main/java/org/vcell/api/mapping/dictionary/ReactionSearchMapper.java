package org.vcell.api.mapping.dictionary;

import org.vcell.util.document.KeyValue;

import cbit.vcell.dictionary.CompoundInfo;
import cbit.vcell.dictionary.FormalCompound;
import cbit.vcell.model.DBFormalSpecies;
import cbit.vcell.model.ReactionQuerySpec;

/**
 * Maps the reaction search between its query parameters ({@code GET /api/v2/dictionary/reactions}) and the RPC
 * method {@code getUserReactionDescriptions}'s {@link ReactionQuerySpec}. A search names a species by a name pattern,
 * by a dictionary entry, or both, either for any participant or per role (reactant or flux, catalyst, product); the
 * two forms are exclusive, as {@code ReactionQuerySpec}'s two constructors are.
 *
 * <p>Of a dictionary entry the search uses only its id ({@code ReactStepTable.getSQLUserReactionListQuery} compares
 * {@code getDBFormalSpeciesKey()} with the bindings' entry references), so the server builds a placeholder entry that
 * carries the id alone.
 */
public final class ReactionSearchMapper {

    private ReactionSearchMapper() {
    }

    /**
     * The query parameters of a reaction search. Ids are dictionary entry ids ({@code compoundId}, {@code enzymeId},
     * {@code proteinId}). All null: every reaction the caller can read.
     */
    public record ReactionSearch(String participantName, String participantDictionaryId,
                                 String reactantName, String reactantDictionaryId,
                                 String catalystName, String catalystDictionaryId,
                                 String productName, String productDictionaryId) {

        /** An empty name or id is no criterion, for every form alike (the desktop never sends one). */
        public ReactionSearch {
            participantName = text(participantName);
            participantDictionaryId = text(participantDictionaryId);
            reactantName = text(reactantName);
            reactantDictionaryId = text(reactantDictionaryId);
            catalystName = text(catalystName);
            catalystDictionaryId = text(catalystDictionaryId);
            productName = text(productName);
            productDictionaryId = text(productDictionaryId);
        }

        /** True when the search names any participant (the any-participant form). */
        public boolean anyParticipant() {
            return participantName != null || participantDictionaryId != null;
        }

        /** True when the search names a species in a role. */
        public boolean byRole() {
            return reactantName != null || reactantDictionaryId != null || catalystName != null
                    || catalystDictionaryId != null || productName != null || productDictionaryId != null;
        }
    }

    /** Desktop: the parameters of {@code spec}. Empty patterns are left out, as the server's SQL ignores them. */
    public static ReactionSearch toSearch(ReactionQuerySpec spec) {
        return new ReactionSearch(
                text(spec.getAnyReactionParticipantLikeString()), id(spec.getAnyReactionParticipantBoundSpecies()),
                text(spec.getReactantLikeString()), id(spec.getReactantBoundSpecies()),
                text(spec.getCatalystLikeString()), id(spec.getCatalystBoundSpecies()),
                text(spec.getProductLikeString()), id(spec.getProductBoundSpecies()));
    }

    /**
     * Server: the {@link ReactionQuerySpec} of a search. The any-participant form if it names a participant,
     * otherwise the per-role form.
     *
     * @throws IllegalArgumentException if the search mixes the two forms
     */
    public static ReactionQuerySpec toQuerySpec(ReactionSearch s) {
        if (s.anyParticipant() && s.byRole()) {
            throw new IllegalArgumentException("a search names any participant or species by role, not both");
        }
        if (s.anyParticipant()) {
            return new ReactionQuerySpec(s.participantName(), entry(s.participantDictionaryId()));
        }
        return new ReactionQuerySpec(s.reactantName(), entry(s.reactantDictionaryId()),
                s.catalystName(), entry(s.catalystDictionaryId()),
                s.productName(), entry(s.productDictionaryId()));
    }

    private static String text(String s) {
        return s == null || s.isEmpty() ? null : s;
    }

    private static String id(DBFormalSpecies species) {
        return species == null ? null : species.getDBFormalSpeciesKey().toString();
    }

    /** A placeholder dictionary entry that carries only {@code id}, which is all the search reads of it. */
    private static DBFormalSpecies entry(String id) {
        if (id == null) {
            return null;
        }
        return new FormalCompound(new KeyValue(id), new CompoundInfo(id, new String[]{id}, null, null, null));
    }
}
