package org.vcell.api.messaging;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.api.dto.dictionary.ModelReactions;
import org.vcell.api.dto.dictionary.SpeciesNameMatches;
import org.vcell.api.mapping.dictionary.DictionarySpeciesMapper;
import org.vcell.api.mapping.dictionary.ModelReactionMapper;
import org.vcell.api.mapping.dictionary.ReactionSearchMapper;
import org.vcell.api.mapping.dictionary.ReactionSourceMapper;
import org.vcell.api.mapping.dictionary.SpeciesNameMatchesMapper;
import org.vcell.restclient.ApiException;
import cbit.vcell.client.server.SignInRequired;
import cbit.vcell.client.server.SignInRequiredException;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;

import cbit.vcell.model.DBFormalSpecies;
import cbit.vcell.model.FormalSpeciesType;
import cbit.vcell.model.ReactionDescription;
import cbit.vcell.model.ReactionQuerySpec;
import cbit.vcell.model.ReactionStepInfo;

/**
 * The desktop's species and reaction dictionary (docs/api-v2-database-families-design.md §2.9; plan D-21, amended
 * 2026-12-10, §5.1.1 G10): B9 ({@code getDatabaseSpecies}), B18 ({@code getUserReactionDescriptions}), B13
 * ({@code getReactionStepInfos}) and B12 ({@code getReactionStepAsModel}) go to {@code /api/v2/dictionary}; nothing
 * goes to RPC (D-26). Each
 * method returns what the RPC method returned, through the shared mappers ({@code org.vcell.api.mapping.dictionary}),
 * so the dialogs are unchanged.
 *
 * <p>Bounds: RPC had none for the BioModel species search and the reaction search; v2 reads at most
 * {@link #MATCHES_LIMIT} BioModel versions and {@link #REACTIONS_LIMIT} reactions, the server's maxima. A cut result is
 * logged; the dialogs show what came back.
 */
public final class DictionaryV2Facade {

    private static final Logger lg = LogManager.getLogger(DictionaryV2Facade.class);

    /** The server's maximum of {@code …/compounds} and the like: names read. */
    static final int SPECIES_LIMIT_MAX = 1000;
    /** The server's maximum of {@code …/species-name-matches}; RPC's search had no limit ({@code rowLimit} -1). */
    static final int MATCHES_LIMIT = 10000;
    /** The server's maximum of {@code …/reactions}; RPC's search had no limit. */
    static final int REACTIONS_LIMIT = 5000;
    /** The server's maximum ids per {@code …/reaction-sources} call. */
    static final int SOURCES_PER_CALL = 200;

    private final DictionaryClient v2;

    public DictionaryV2Facade(DictionaryClient v2) {
        this.v2 = v2;
    }

    /** B9: a dictionary search (compound, enzyme, protein) or the BioModel species-name search. */
    public DBFormalSpecies[] getDatabaseSpecies(String likeString, boolean isBound, FormalSpeciesType speciesType,
                                                int restrictSearch, int rowLimit, boolean bOnlyUser) throws DataAccessException {
        try {
            if (speciesType instanceof FormalSpeciesType.MatchSearchFormalSpeciesType match) {
                String[] criteria = match.getMatchCriterias();
                if (criteria == null || criteria.length == 0) {
                    return null;
                }
                SpeciesNameMatches found = v2.listSpeciesNameMatches(List.of(criteria), MATCHES_LIMIT);
                if (found.truncated()) {
                    lg.warn("species-name search cut at " + MATCHES_LIMIT + " BioModel versions");
                }
                return SpeciesNameMatchesMapper.toDomain(found);
            }
            List<String> fields = DictionarySpeciesMapper.fieldNames(speciesType, restrictSearch);
            String scope = DictionarySpeciesMapper.scope(isBound, bOnlyUser);
            int limit = rowLimit <= 0 ? SPECIES_LIMIT_MAX : Math.min(rowLimit, SPECIES_LIMIT_MAX);
            if (FormalSpeciesType.compound.equals(speciesType)) {
                return DictionarySpeciesMapper.toDomain(v2.listCompounds(likeString, fields, scope, limit));
            } else if (FormalSpeciesType.enzyme.equals(speciesType)) {
                return DictionarySpeciesMapper.toDomain(v2.listEnzymes(likeString, fields, scope, limit));
            } else if (FormalSpeciesType.protein.equals(speciesType)) {
                return DictionarySpeciesMapper.toDomain(v2.listProteins(likeString, fields, scope, limit));
            }
            throw new DataAccessException("The dictionary has no " + speciesType.getName() + " search over API v2");
        } catch (IllegalArgumentException e) {
            throw new DataAccessException("The dictionary search cannot be sent over API v2: " + e.getMessage(), e);
        } catch (ApiException e) {
            throw refused("the dictionary search", e);
        }
    }

    /** B18: reactions in the BioModel versions the caller can read. */
    public ReactionDescription[] getUserReactionDescriptions(ReactionQuerySpec spec) throws DataAccessException {
        try {
            ModelReactions found = v2.listModelReactions(ReactionSearchMapper.toSearch(spec), REACTIONS_LIMIT);
            if (found.truncated()) {
                lg.warn("reaction search cut at " + REACTIONS_LIMIT + " reactions");
            }
            return ModelReactionMapper.toDomain(found);
        } catch (IllegalArgumentException e) {
            throw new DataAccessException("The reaction search cannot be read over API v2: " + e.getMessage(), e);
        } catch (ApiException e) {
            throw refused("the reaction search", e);
        }
    }

    /** B13: the BioModel versions that contain reactions, in calls of at most {@link #SOURCES_PER_CALL} ids. */
    public ReactionStepInfo[] getReactionStepInfos(KeyValue[] reactionStepKeys) throws DataAccessException {
        if (reactionStepKeys == null || reactionStepKeys.length == 0) {
            return null;
        }
        List<String> ids = new ArrayList<>(new LinkedHashSet<>(Arrays.stream(reactionStepKeys).map(KeyValue::toString).toList()));
        List<ReactionStepInfo> all = new ArrayList<>();
        try {
            for (int from = 0; from < ids.size(); from += SOURCES_PER_CALL) {
                ReactionStepInfo[] part = ReactionSourceMapper.toDomain(
                        v2.listReactionSources(ids.subList(from, Math.min(ids.size(), from + SOURCES_PER_CALL))));
                if (part != null) {
                    all.addAll(Arrays.asList(part));
                }
            }
        } catch (ApiException e) {
            throw refused("the reactions' BioModels", e);
        }
        return all.isEmpty() ? null : all.toArray(new ReactionStepInfo[0]);
    }

    /** B12: the VCML of the physiology that contains a reaction. */
    public String getReactionStepAsModel(KeyValue reactionStepKey) throws DataAccessException {
        try {
            return v2.getReactionModelVcml(reactionStepKey.toString());
        } catch (ApiException e) {
            throw refused("the reaction " + reactionStepKey, e);
        }
    }

    /**
     * A refusal as the dictionary shows it: a {@code 401} (a session that is not signed in) asks to sign in, with a
     * {@link SignInRequiredException} among its causes so the dialog offers the Sign in button; the rest as the
     * documents facade's.
     */
    static DataAccessException refused(String what, ApiException e) {
        if (e.getCode() == 401) {
            SignInRequiredException signIn = new SignInRequiredException(SignInRequired.SEARCH_DATABASE);
            signIn.initCause(e);
            return new DataAccessException(SignInRequired.SEARCH_DATABASE, signIn);
        }
        return DocumentFamiliesV2Facade.refused(what, e);
    }
}
