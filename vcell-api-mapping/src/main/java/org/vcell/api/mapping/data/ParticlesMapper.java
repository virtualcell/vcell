package org.vcell.api.mapping.data;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import org.apache.arrow.vector.Float8Vector;
import org.apache.arrow.vector.IntVector;
import org.apache.arrow.vector.types.pojo.Field;
import org.apache.arrow.vector.types.pojo.Schema;
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.ParticleSpecies;
import org.vcell.api.dto.data.Particles;
import org.vcell.api.dto.data.ResultsFormat;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.util.Coordinate;
import org.vcell.util.document.User;

import cbit.vcell.simdata.ParticleDataBlock;

/**
 * Maps the particle positions at one time between the wire ({@link Particles}, and its Arrow form) and the
 * {@link ParticleDataBlock} RPC {@code getParticleDataBlock} (D13) answers (docs/api-v2-field-values-mesh-design.md
 * §2.1 #9, §2.2, §2.3, §2.5).
 *
 * <p><b>Order.</b> Species are sorted by name (a block keeps them in a hash map, so RPC has no order to keep); each
 * species' positions keep the order of the results file. The Arrow form has one row per particle in the same order
 * (grouped by species, in that order), with the columns {@value #SPECIES} (dictionary-encoded: int32 indexes into the
 * sorted species names), {@value #X}, {@value #Y} and {@value #Z} (float64, never missing), so the two forms differ
 * only in encoding.
 *
 * <p>The server reads a results file into a {@link ParticleTable} ({@link ParticleTable.Collector}: primitive arrays,
 * no object per particle) and encodes both forms from it.
 */
public final class ParticlesMapper {

    /** The query parameters of {@code GET …/particles} (design §2.1 #9). */
    public static final String TIME_INDEX_PARAM = "timeIndex";
    public static final String SPECIES_PARAM = "species";

    /** The Arrow form's columns (design §2.3). */
    public static final String SPECIES = "species";
    public static final String X = "x";
    public static final String Y = "y";
    public static final String Z = "z";

    /** The id of the species column's dictionary in the Arrow form. */
    static final long SPECIES_DICTIONARY = 0;

    /** Schema metadata keys of the Arrow form, what the JSON form carries outside its positions. */
    public static final String META_TIME_INDEX = "vcell.timeIndex";
    public static final String META_TIME = "vcell.time";
    /** The species asked for ({@code species=}), when one was. */
    public static final String META_SPECIES = "vcell.species";

    /** {@code validation-failed} code: spatial results without particle positions (design §2.6, step 8). */
    public static final String NO_PARTICLES = org.vcell.api.dto.problem.FieldError.NO_PARTICLES;

    /** Values of the JSON form per particle, for its cap ({@code json-max-values}): x, y and z. */
    public static final int JSON_VALUES_PER_PARTICLE = 3;

    private ParticlesMapper() {
    }

    // ------------------------------------------------------------------ the table the server reads

    /**
     * The particles of one saved time as primitive arrays: species sorted by name, each with its count, and the
     * positions grouped by species in that order, each species' in the results file's order. Never changed.
     */
    public static final class ParticleTable {
        private final String[] species;
        private final int[] counts;
        private final double[] x;
        private final double[] y;
        private final double[] z;

        ParticleTable(String[] species, int[] counts, double[] x, double[] y, double[] z) {
            this.species = species;
            this.counts = counts;
            this.x = x;
            this.y = y;
            this.z = z;
        }

        /** The number of particles. */
        public int count() {
            return x.length;
        }

        /** The species, sorted by name. */
        public List<String> species() {
            return List.of(species);
        }

        /** The number of particles of each species, in {@link #species()} order. */
        public int[] counts() {
            return counts.clone();
        }

        /**
         * Collects the particles of a results file in the file's order ({@link ParticleDataBlock#readParticles}),
         * keeping only those of one species when asked, and builds the table. Holds 28 bytes a kept particle (its
         * species and position), arrays grown by doubling.
         */
        public static final class Collector implements ParticleDataBlock.ParticleSink {
            private final String only;
            private final Map<String, Integer> ids = new HashMap<>();
            private final List<String> names = new ArrayList<>();
            private int[] speciesOf = new int[INITIAL_CAPACITY];
            private double[] xs = new double[INITIAL_CAPACITY];
            private double[] ys = new double[INITIAL_CAPACITY];
            private double[] zs = new double[INITIAL_CAPACITY];
            private int rows;
            private long speciesBytes;

            /** @param only the one species to keep; null for all */
            public Collector(String only) {
                this.only = only;
            }

            @Override
            public void accept(String species, double x, double y, double z) {
                if (only != null && !only.equals(species)) {
                    return;
                }
                Integer id = ids.get(species);
                if (id == null) {
                    id = names.size();
                    ids.put(species, id);
                    names.add(species);
                    speciesBytes += SPECIES_OVERHEAD_BYTES + 2L * species.length();
                }
                if (rows == xs.length) {
                    int capacity = (int) Math.min(Integer.MAX_VALUE - 8, 2L * rows);
                    if (capacity == rows) {
                        throw new IllegalStateException("more particles than an array holds");
                    }
                    speciesOf = Arrays.copyOf(speciesOf, capacity);
                    xs = Arrays.copyOf(xs, capacity);
                    ys = Arrays.copyOf(ys, capacity);
                    zs = Arrays.copyOf(zs, capacity);
                }
                speciesOf[rows] = id;
                xs[rows] = x;
                ys[rows] = y;
                zs[rows] = z;
                rows++;
            }

            /** The particles kept so far. */
            public int rows() {
                return rows;
            }

            /**
             * Heap bytes the distinct species names hold ({@value #SPECIES_OVERHEAD_BYTES} each for the string, its map
             * entry and list slot, and 2 bytes a character): a file can name a new species on every line.
             */
            public long speciesBytes() {
                return speciesBytes;
            }

            /** Bytes a distinct species holds besides its characters (see {@link #speciesBytes}). */
            public static final long SPECIES_OVERHEAD_BYTES = 160;

            /** The capacity the arrays start with: a collector holds this many particles' arrays before any is kept. */
            public static final int INITIAL_CAPACITY = 1024;

            /** The table: species sorted by name, a stable regrouping of the rows by species. */
            public ParticleTable build() {
                String[] sorted = new TreeSet<>(names).toArray(new String[0]);
                int[] rank = new int[names.size()];
                for (int i = 0; i < sorted.length; i++) {
                    rank[ids.get(sorted[i])] = i;
                }
                int[] counts = new int[sorted.length];
                for (int r = 0; r < rows; r++) {
                    counts[rank[speciesOf[r]]]++;
                }
                int[] next = new int[sorted.length];
                for (int i = 1; i < sorted.length; i++) {
                    next[i] = next[i - 1] + counts[i - 1];
                }
                double[] x = new double[rows], y = new double[rows], z = new double[rows];
                for (int r = 0; r < rows; r++) {
                    int at = next[rank[speciesOf[r]]]++;
                    x[at] = xs[r];
                    y[at] = ys[r];
                    z[at] = zs[r];
                }
                return new ParticleTable(sorted, counts, x, y, z);
            }
        }

        /** The table of a block RPC answered (tests, and a server that reads blocks). */
        public static ParticleTable of(ParticleDataBlock block) {
            Collector c = new Collector(null);
            for (String name : new TreeSet<>(block.getSpecies())) {
                for (Coordinate p : block.getCoordinates(name)) {
                    c.accept(name, p.getX(), p.getY(), p.getZ());
                }
            }
            return c.build();
        }
    }

    // ------------------------------------------------------------------ request validation (design §2.6)

    /**
     * The {@code validation-failed} errors of the query of {@code GET …/particles} as sent (every occurrence of each
     * parameter), before anything is resolved or read, as {@code field-values} validates its own
     * ({@link FieldValuesMapper#validateQuery(List, List, List)}): a parameter sent more than once is
     * {@link FieldError#INVALID_VALUE}; a missing or empty {@code timeIndex} is {@link FieldError#REQUIRED}, one that is
     * not a whole number {@link FieldError#INVALID_VALUE}; an empty {@code species} is {@link FieldError#INVALID_VALUE}
     * (omit it for every species).
     */
    public static List<FieldError> validateQuery(List<String> timeIndex, List<String> species) {
        List<FieldError> errors = new ArrayList<>();
        for (Map.Entry<String, List<String>> p : List.of(Map.entry(TIME_INDEX_PARAM, timeIndex == null ? List.<String>of() : timeIndex),
                Map.entry(SPECIES_PARAM, species == null ? List.<String>of() : species))) {
            if (p.getValue().size() > 1) {
                errors.add(new FieldError(p.getKey(), FieldError.INVALID_VALUE,
                        "Send " + p.getKey() + " once; it was sent " + p.getValue().size() + " times."));
            }
        }
        if (!errors.isEmpty()) {
            return errors;
        }
        String t = timeIndex == null || timeIndex.isEmpty() ? null : timeIndex.get(0);
        String s = species == null || species.isEmpty() ? null : species.get(0);
        if (t == null || t.isEmpty()) {
            errors.add(new FieldError(TIME_INDEX_PARAM, FieldError.REQUIRED,
                    "Send the saved time's index into the dataset's info.times."));
        } else if (FieldValuesMapper.timeIndexOf(t) == null) {
            errors.add(new FieldError(TIME_INDEX_PARAM, FieldError.INVALID_VALUE,
                    "The time index is a whole number, an index into the dataset's info.times."));
        }
        if (s != null && s.isEmpty()) {
            errors.add(new FieldError(SPECIES_PARAM, FieldError.INVALID_VALUE,
                    "Omit the parameter for every species instead of sending it empty."));
        }
        return errors;
    }

    /**
     * The {@code validation-failed} errors of a request for the particles at {@code timeIndex} of a dataset:
     * {@value FieldValuesMapper#NOT_SPATIAL} for non-spatial results (as {@code field-values} answers them),
     * {@value #NO_PARTICLES} for spatial results that saved no particle positions ({@code info.outputs.particles}),
     * {@link FieldError#OUT_OF_RANGE} for a time index outside {@code info.times}. Empty when valid.
     */
    public static List<FieldError> validate(DatasetInfo info, int timeIndex) {
        if (info.format() == ResultsFormat.NONSPATIAL) {
            return List.of(new FieldError(TIME_INDEX_PARAM, FieldValuesMapper.NOT_SPATIAL,
                    "These results are not spatial: they have no particle positions."));
        }
        if (info.outputs() == null || !info.outputs().particles()) {
            return List.of(new FieldError(TIME_INDEX_PARAM, NO_PARTICLES,
                    "These results saved no particle positions (info.outputs.particles is false)."));
        }
        int times = info.times() == null ? 0 : info.times().size();
        if (timeIndex < 0 || timeIndex >= times) {
            return List.of(new FieldError(TIME_INDEX_PARAM, FieldError.OUT_OF_RANGE, times == 0
                    ? "The results have no saved times." : "The time index must be from 0 to " + (times - 1) + "."));
        }
        return List.of();
    }

    // ------------------------------------------------------------------ domain to wire

    /** Domain to wire: the block at saved time {@code timeIndex}. */
    public static Particles toDto(ParticleDataBlock block, int timeIndex) {
        return toDto(ParticleTable.of(block), timeIndex, block.getParticleDataInfo().getSimTime());
    }

    /** Domain to wire: the table read at saved time {@code timeIndex}, which is {@code time}. */
    public static Particles toDto(ParticleTable table, int timeIndex, double time) {
        List<ParticleSpecies> species = new ArrayList<>(table.species.length);
        int row = 0;
        for (int s = 0; s < table.species.length; s++) {
            List<List<Double>> positions = new ArrayList<>(table.counts[s]);
            for (int i = 0; i < table.counts[s]; i++, row++) {
                positions.add(List.of(table.x[row], table.y[row], table.z[row]));
            }
            species.add(new ParticleSpecies(table.species[s], positions.size(), java.util.Collections.unmodifiableList(positions)));
        }
        return new Particles(timeIndex, time, List.copyOf(species));
    }

    /**
     * Domain to wire, binary form (design §2.3): one row per particle, in {@link #toDto}'s order, with the columns
     * {@value #SPECIES} (dictionary-encoded), {@value #X}, {@value #Y}, {@value #Z}, in record batches of at most
     * {@code batchRows}; the schema metadata carries {@value #META_TIME_INDEX}, {@value #META_TIME}, and
     * {@value #META_SPECIES} when one species was asked for ({@link ArrowStream} adds the row count).
     */
    public static ArrowStream toArrow(ParticleTable table, int timeIndex, double time, String onlySpecies, int batchRows) {
        if (batchRows < 1) {
            throw new IllegalArgumentException("batchRows must be positive: " + batchRows);
        }
        Map<String, String> metadata = new HashMap<>();
        metadata.put(META_TIME_INDEX, Integer.toString(timeIndex));
        metadata.put(META_TIME, Double.toString(time));
        if (onlySpecies != null) {
            metadata.put(META_SPECIES, onlySpecies);
        }
        metadata.put(ArrowStream.BATCH_ROWS_KEY, Integer.toString(batchRows));
        Schema schema = new Schema(List.of(ArrowStream.dictionaryField(SPECIES, SPECIES_DICTIONARY),
                ArrowStream.float64NonNullField(X), ArrowStream.float64NonNullField(Y), ArrowStream.float64NonNullField(Z)),
                metadata);
        int rows = table.count();
        // the species index of each row, from the counts: rows are grouped by species in dictionary order
        int[] ends = new int[table.counts.length];
        for (int s = 0, end = 0; s < ends.length; s++) {
            end += table.counts[s];
            ends[s] = end;
        }
        return new ArrowStream(schema, rows,
                List.of(new ArrowStream.StringDictionary(SPECIES_DICTIONARY, List.of(table.species))), (root, sink) -> {
            IntVector species = (IntVector) root.getVector(SPECIES);
            Float8Vector[] xyz = {(Float8Vector) root.getVector(X), (Float8Vector) root.getVector(Y),
                    (Float8Vector) root.getVector(Z)};
            double[][] columns = {table.x, table.y, table.z};
            int n0 = Math.min(batchRows, rows);
            species.allocateNew(n0);
            for (Float8Vector v : xyz) {
                v.allocateNew(n0);
            }
            int offset = 0;
            int s = 0;
            do {
                int n = Math.min(batchRows, rows - offset);
                for (int i = 0; i < n; i++) {
                    int row = offset + i;
                    while (row >= ends[s]) {
                        s++;
                    }
                    species.set(i, s);
                    for (int c = 0; c < 3; c++) {
                        xyz[c].set(i, columns[c][row]);
                    }
                }
                species.setValueCount(n);
                for (Float8Vector v : xyz) {
                    v.setValueCount(n);
                }
                sink.writeBatch(n);
                offset += n;
            } while (offset < rows);
        });
    }

    // ------------------------------------------------------------------ wire to domain

    /**
     * Wire to domain: the particles read from their Arrow stream ({@link #toArrow}) through
     * {@link ArrowStream#readWithDictionaries}, which checks the declared row count, as the JSON form's record: species
     * in dictionary order (a species of the dictionary with no row is left out, as the JSON form has none), each one's
     * positions in row order.
     *
     * @throws IOException the stream is malformed or short, lacks a column of {@link #toArrow}'s, has a species index
     *                     outside its dictionary, or lacks the time metadata
     */
    @SuppressWarnings("unchecked")
    public static Particles fromArrow(InputStream in) throws IOException {
        List<String>[] dictionary = new List[1];
        Map<Integer, List<List<Double>>> bySpecies = new LinkedHashMap<>();
        Schema schema = ArrowStream.readWithDictionaries(in, (batch, dictionaries) -> {
            if (!(batch.getVector(SPECIES) instanceof IntVector species)
                    || !(batch.getVector(X) instanceof Float8Vector x) || !(batch.getVector(Y) instanceof Float8Vector y)
                    || !(batch.getVector(Z) instanceof Float8Vector z)) {
                throw new IOException("the stream has no species, x, y and z columns: not particles");
            }
            if (dictionary[0] == null) {
                dictionary[0] = ArrowStream.dictionaryValues(batch.getSchema().findField(SPECIES), dictionaries);
            }
            for (int i = 0; i < batch.getRowCount(); i++) {
                if (species.isNull(i) || x.isNull(i) || y.isNull(i) || z.isNull(i)) {
                    throw new IOException("a particle of the stream has a missing value");
                }
                int s = species.get(i);
                if (s < 0 || s >= dictionary[0].size()) {
                    throw new IOException("species index " + s + " is outside the dictionary of " + dictionary[0].size());
                }
                bySpecies.computeIfAbsent(s, k -> new ArrayList<>()).add(List.of(x.get(i), y.get(i), z.get(i)));
            }
        });
        Map<String, String> md = schema.getCustomMetadata();
        Field speciesField = schema.findField(SPECIES);
        if (md == null || speciesField == null || speciesField.getDictionary() == null) {
            throw new IOException("the stream has no dictionary-encoded species column: not particles");
        }
        List<ParticleSpecies> species = new ArrayList<>();
        new TreeSet<>(bySpecies.keySet()).forEach(s -> species.add(new ParticleSpecies(dictionary[0].get(s),
                bySpecies.get(s).size(), java.util.Collections.unmodifiableList(bySpecies.get(s)))));
        try {
            String timeIndex = md.get(META_TIME_INDEX), time = md.get(META_TIME);
            if (timeIndex == null || time == null) {
                throw new IOException("the stream's metadata has no " + META_TIME_INDEX + " or " + META_TIME);
            }
            return new Particles(Integer.parseInt(timeIndex), Double.parseDouble(time), List.copyOf(species));
        } catch (NumberFormatException e) {
            throw new IOException("the stream's metadata is not a particle set's: " + e.getMessage(), e);
        }
    }

    /**
     * Wire to domain: the block RPC answers.
     *
     * @param owner     the dataset's owner, as the desktop's identifier names it
     * @param simId     the dataset's id, as the desktop's identifier names it
     * @param timeStamp the results file's modification time
     * @throws IllegalArgumentException if a count disagrees with its positions, a position is not [x, y, z], or a
     *                                  species is named twice
     */
    public static ParticleDataBlock toParticleDataBlock(Particles particles, User owner, String simId, long timeStamp) {
        Map<String, List<Coordinate>> bySpecies = new LinkedHashMap<>();
        for (ParticleSpecies s : particles.species()) {
            if (s.count() != s.positions().size()) {
                throw new IllegalArgumentException("species " + s.name() + " counts " + s.count() + " particles but has "
                        + s.positions().size() + " positions");
            }
            List<Coordinate> coordinates = new ArrayList<>(s.count());
            for (List<Double> p : s.positions()) {
                if (p == null || p.size() != 3 || p.stream().anyMatch(java.util.Objects::isNull)) {
                    throw new IllegalArgumentException("a position of species " + s.name() + " is not [x, y, z]: " + p);
                }
                coordinates.add(new Coordinate(p.get(0), p.get(1), p.get(2)));
            }
            if (bySpecies.put(s.name(), coordinates) != null) {
                throw new IllegalArgumentException("species " + s.name() + " is named twice");
            }
        }
        return new ParticleDataBlock(owner, simId, particles.time(), timeStamp, bySpecies);
    }
}
