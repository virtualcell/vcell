package org.vcell.client.versions;

import org.vcell.util.document.VCDocumentInfo;
import org.vcell.util.document.Version;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;

/**
 * The order of saved versions (docs/undo-redo-design.md §12.1): by key, which only rises, never by date, which ties
 * within a second, repeats in November's 1:00-2:00 and follows each server pod's clock. A model's Latest is its
 * newest version by key, named or not.
 */
public final class VersionOrder {

	/** Newest first, by key; versions without a key last. */
	public static final Comparator<VCDocumentInfo> NEWEST_FIRST =
			Comparator.comparing(VersionOrder::key, Comparator.nullsLast(Comparator.reverseOrder()));

	private VersionOrder(){
	}

	/** A version's key as a number, or null when it has none. */
	public static BigDecimal key(VCDocumentInfo info){
		Version version = null == info ? null : info.getVersion();
		if (null == version || null == version.getVersionKey()) return null;
		return new BigDecimal(version.getVersionKey().toString());
	}

	/** The newer of two versions of a model, by key. */
	public static VCDocumentInfo newer(VCDocumentInfo a, VCDocumentInfo b){
		return 0 >= VersionOrder.NEWEST_FIRST.compare(a, b) ? a : b;
	}

	/** Whether the version was saved after the other. */
	public static boolean isNewer(VCDocumentInfo info, VCDocumentInfo other){
		return 0 > VersionOrder.NEWEST_FIRST.compare(info, other);
	}

	/** The newest of a model's versions, its Latest; null of none. */
	public static VCDocumentInfo newestOf(Collection<? extends VCDocumentInfo> versions){
		return versions.stream().map(VCDocumentInfo.class::cast).min(VersionOrder.NEWEST_FIRST).orElse(null);
	}

	/** The version saved just before this one, of a model's versions; null for its first. */
	public static VCDocumentInfo previousTo(VCDocumentInfo info, Collection<? extends VCDocumentInfo> versions){
		return VersionOrder.newestOf(versions.stream().filter(other -> VersionOrder.isNewer(info, other)).toList());
	}

	/**
	 * The versions a model's entry offers beside opening its Latest: Latest first, then the other Official versions
	 * newest first; none when Latest is all there is. Backup versions are left to Version History.
	 */
	public static List<VCDocumentInfo> latestAndOfficial(List<VCDocumentInfo> versions){
		List<VCDocumentInfo> newestFirst = new ArrayList<>(versions);
		newestFirst.sort(VersionOrder.NEWEST_FIRST);
		List<VCDocumentInfo> offered = new ArrayList<>();
		for (VCDocumentInfo info : newestFirst) {
			if (offered.isEmpty() || VersionKind.isOfficial(info)) offered.add(info); // the first is Latest, Official or not
		}
		return 1 < offered.size() ? offered : List.of();
	}

	/**
	 * A model's versions as a version list offers them: Latest first, then the Official versions newest first, then the
	 * Backup versions newest first.
	 */
	public static List<VCDocumentInfo> latestThenOfficialThenBackup(List<VCDocumentInfo> versions){
		List<VCDocumentInfo> newestFirst = new ArrayList<>(versions);
		newestFirst.sort(VersionOrder.NEWEST_FIRST);
		List<VCDocumentInfo> ordered = new ArrayList<>(newestFirst.size());
		if (newestFirst.isEmpty()) return ordered;
		ordered.add(newestFirst.get(0));
		for (VCDocumentInfo info : newestFirst.subList(1, newestFirst.size())) {
			if (VersionKind.isOfficial(info)) ordered.add(info);
		}
		for (VCDocumentInfo info : newestFirst.subList(1, newestFirst.size())) {
			if (!VersionKind.isOfficial(info)) ordered.add(info);
		}
		return ordered;
	}
}
