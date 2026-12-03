package cbit.vcell.biomodel.meta;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * The names that locate a {@link VCID}'s entity, each tagged with the {@link Role} it plays, in order from the
 * outermost owner to the entity itself: a kinetics parameter's are its reaction, then the parameter.
 *
 * <p>Why roles rather than one string: application and reaction names are free text and may contain '.' (e.g.
 * "const. active Ras-GTP, -sorafenib"), so the names of a nested entity can not be recovered by splitting the
 * '.'-joined text a document saves. Kept apart and labeled, each owner can be found directly
 * ({@link cbit.vcell.biomodel.BioModel#getIdentifiableObject(VCID)}), without counting positions.
 *
 * <p>The joined text ({@link #joined()}) is the local name in a VCID's string form, unchanged from before names were
 * kept apart. A VCID read back from that text ({@link VCID#fromString(String)}) has a single {@link Role#NAME}:
 * roles are not part of the text, and documents only save VCIDs of entities located by one name.
 */
public final class VCIDNames {

	/** What a name in a VCID identifies. */
	public enum Role {
		/**
		 * The whole name of an entity located by a single name: a species, reaction, structure, model parameter,
		 * application, ... Also what a VCID read from saved text has, whatever its entity.
		 */
		NAME,
		/** The application (SimulationContext) that owns an application-level entity, e.g. a species' initial condition. */
		APPLICATION,
		/** The species context whose species context spec a parameter belongs to (within its application). */
		SPECIES_CONTEXT,
		/** The structure whose structure mapping a parameter belongs to (within its application). */
		STRUCTURE,
		/** The reaction whose kinetics a parameter belongs to. */
		REACTION,
		/** The parameter itself, after the owners that locate it. */
		PARAMETER
	}

	/** Insertion order is owner first, which is also the order of the joined text. */
	private final LinkedHashMap<Role, String> names;

	private VCIDNames(LinkedHashMap<Role, String> names){
		this.names = names;
	}

	/** The names of an entity located by a single name. */
	public static VCIDNames of(String name){
		return VCIDNames.of(Role.NAME, name);
	}

	/** Starts the names of an entity with its outermost owner (or its only name); add the rest with {@link #with}. */
	public static VCIDNames of(Role role, String name){
		return new VCIDNames(new LinkedHashMap<>()).with(role, name);
	}

	/** These names followed by one more, further in (e.g. the parameter after its reaction). */
	public VCIDNames with(Role role, String name){
		Objects.requireNonNull(role, "VCID name role can not be null");
		Objects.requireNonNull(name, "VCID name for " + role + " can not be null");
		if (this.names.containsKey(role)) throw new IllegalArgumentException("VCID already has a " + role + " name");
		LinkedHashMap<Role, String> extended = new LinkedHashMap<>(this.names);
		extended.put(role, name);
		return new VCIDNames(extended);
	}

	/** The name playing {@code role}, or null when these names have none. */
	public String get(Role role){
		return this.names.get(role);
	}

	/** Whether there is a name for each of {@code roles}. */
	public boolean hasAll(Role... roles){
		for (Role role : roles){
			if (!this.names.containsKey(role)) return false;
		}
		return true;
	}

	/** The names joined with '.', owner first: the local name in a VCID's string form. For display, not for lookup. */
	public String joined(){
		return String.join(".", this.names.values());
	}

	@Override
	public boolean equals(Object obj){
		if (!(obj instanceof VCIDNames other)) return false;
		return VCIDNames.ordered(this.names).equals(VCIDNames.ordered(other.names));
	}

	@Override
	public int hashCode(){
		return VCIDNames.ordered(this.names).hashCode();
	}

	@Override
	public String toString(){
		return this.names.entrySet().stream().map(entry -> entry.getKey() + "=" + entry.getValue()).collect(Collectors.joining(", "));
	}

	/** The entries as an ordered list, since map equality would ignore order. */
	private static List<Map.Entry<Role, String>> ordered(LinkedHashMap<Role, String> names){
		List<Map.Entry<Role, String>> entries = new ArrayList<>();
		for (Map.Entry<Role, String> entry : names.entrySet()){
			entries.add(Map.entry(entry.getKey(), entry.getValue()));
		}
		return entries;
	}
}
