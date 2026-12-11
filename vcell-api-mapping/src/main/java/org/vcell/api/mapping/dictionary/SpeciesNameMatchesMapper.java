package org.vcell.api.mapping.dictionary;

import java.util.ArrayList;
import java.util.List;

import org.vcell.api.dto.dictionary.SpeciesNameMatches;
import org.vcell.util.document.BioModelChildSummary;
import org.vcell.util.document.BioModelInfo;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.VCDocumentInfo;
import org.vcell.util.document.Version;

import cbit.vcell.model.DBFormalSpecies;

/**
 * Maps the species-name search of BioModels between the wire ({@link SpeciesNameMatches}) and what the RPC method
 * {@code getDatabaseSpecies} returns for {@code FormalSpeciesType.speciesMatchSearch}: one
 * {@link DBFormalSpecies.MatchedVCDocumentsFromSearch} holding a {@link BioModelInfo} per matching version, whose
 * {@link Version} carries only the key (the desktop's filter compares versions by key), or {@code null} when nothing
 * matched.
 */
public final class SpeciesNameMatchesMapper {

    private SpeciesNameMatchesMapper() {
    }

    /** Wire to domain: RPC's result shape. */
    public static DBFormalSpecies[] toDomain(SpeciesNameMatches matches) {
        if (matches == null || matches.bioModelIds() == null || matches.bioModelIds().isEmpty()) {
            return null;
        }
        ArrayList<VCDocumentInfo> infos = new ArrayList<>();
        for (String id : matches.bioModelIds()) {
            Version version = new Version(new KeyValue(id), null, null, null, null, null, null, null, null);
            infos.add(new BioModelInfo(version, (BioModelChildSummary) null, null));
        }
        return new DBFormalSpecies[]{new DBFormalSpecies.MatchedVCDocumentsFromSearch(infos)};
    }

    /** The wire form of the server's own search: matching BioModel version ids, newest first. */
    public static SpeciesNameMatches of(List<String> bioModelIds, boolean truncated) {
        return new SpeciesNameMatches(List.copyOf(bioModelIds), truncated);
    }

    /** Domain to wire: the version keys of RPC's result, in its order. */
    public static SpeciesNameMatches toWire(DBFormalSpecies[] found, boolean truncated) {
        List<String> ids = new ArrayList<>();
        if (found != null && found.length > 0) {
            for (VCDocumentInfo info : ((DBFormalSpecies.MatchedVCDocumentsFromSearch) found[0]).getMatchedVCDocumentInfos()) {
                ids.add(info.getVersion().getVersionKey().toString());
            }
        }
        return new SpeciesNameMatches(List.copyOf(ids), truncated);
    }
}
