package org.vcell.api.mapping.dictionary;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import org.vcell.api.dto.dictionary.ReactionSource;
import org.vcell.api.dto.dictionary.ReactionSources;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import cbit.vcell.model.ReactionStepInfo;

/**
 * Maps the BioModel versions that contain saved reactions between the wire ({@link ReactionSource}) and what the RPC
 * method {@code getReactionStepInfos} returns ({@link ReactionStepInfo}). The save date is a day: RPC reads it with
 * {@code ResultSet.getDate}, and the desktop shows it as {@code java.sql.Date} prints it ({@code yyyy-mm-dd}).
 */
public final class ReactionSourceMapper {

    private ReactionSourceMapper() {
    }

    /** Domain to wire ({@code null} when nothing matched, as RPC returns). */
    public static ReactionSources toWire(ReactionStepInfo[] infos) {
        List<ReactionSource> items = new ArrayList<>();
        if (infos != null) {
            for (ReactionStepInfo info : infos) {
                items.add(new ReactionSource(info.getReactionKey().toString(), info.getReactionName(),
                        info.getStructType(), info.getBioModelName(), info.getOwner().getID().toString(),
                        info.getOwner().getName(), day(info.getBioModelVersionDate())));
            }
        }
        return new ReactionSources(List.copyOf(items));
    }

    /** Wire to domain: what RPC returns, {@code null} when nothing matched; the date is a {@code java.sql.Date}. */
    public static ReactionStepInfo[] toDomain(ReactionSources sources) {
        List<ReactionSource> items = sources == null || sources.items() == null ? List.of() : sources.items();
        if (items.isEmpty()) {
            return null;
        }
        ReactionStepInfo[] out = new ReactionStepInfo[items.size()];
        for (int i = 0; i < out.length; i++) {
            ReactionSource s = items.get(i);
            out[i] = new ReactionStepInfo(new KeyValue(s.reactionId()), new User(s.ownerName(), new KeyValue(s.ownerId())),
                    s.bioModelName(), s.reactionName(), java.sql.Date.valueOf(s.bioModelSavedOn()), s.structureType());
        }
        return out;
    }

    static LocalDate day(Date date) {
        if (date instanceof java.sql.Date d) {
            return d.toLocalDate();
        }
        return date.toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
    }
}
