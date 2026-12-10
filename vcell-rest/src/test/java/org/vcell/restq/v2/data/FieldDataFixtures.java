package org.vcell.restq.v2.data;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import cbit.image.VCImageUncompressed;
import cbit.vcell.field.FieldDataExternalDataIDEntry;
import cbit.vcell.field.io.FieldData;
import cbit.vcell.geometry.RegionImage;
import cbit.vcell.math.VariableType;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.simdata.Cachetable;
import cbit.vcell.simdata.DataServerImpl;
import cbit.vcell.simdata.DataSetControllerImpl;
import cbit.vcell.solvers.CartesianMesh;
import org.vcell.restq.db.AgroalConnectionFactory;
import org.vcell.util.Extent;
import org.vcell.util.ISize;
import org.vcell.util.Origin;
import org.vcell.util.document.ExternalDataIdentifier;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

/**
 * Real field data for the field data tests (FM §9 row 10), written exactly as {@code FieldDataService} writes it: a
 * {@code vc_externaldata} row by {@code DatabaseServerImpl.saveFieldDataEDI}, and files under {@code primary} by
 * {@code DataSetControllerImpl}, either {@code fieldDataCopySim} from a repository result fixture (the "save the
 * results as field data" of a simulation, which copies its {@code .functions} too) or {@code fieldDataAdd} from an
 * image (two channels, three times, with a NaN and an infinity). Shared by {@code FieldDataDatasetResourceTest} (the
 * endpoints) and {@code DesktopFieldDataFacadeEquivalenceTest} (the desktop's facade over them). {@link #deleteRows}
 * removes the rows written.
 */
final class FieldDataFixtures {

    static final User FIXTURE_OWNER = MeshResourceTest.FIXTURE_OWNER;

    /** The image field data's grid and channels. */
    static final ISize IMAGE_SIZE = new ISize(7, 5, 1);
    static final List<String> CHANNELS = List.of("chan0", "chan1");
    static final List<Double> IMAGE_TIMES = List.of(0.0, 0.5, 1.0);

    private final AgroalConnectionFactory connections;
    final File primary;
    private final List<KeyValue> rows = new ArrayList<>();
    private int names;

    FieldDataFixtures(AgroalConnectionFactory connections, File primary) {
        this.connections = connections;
        this.primary = primary;
    }

    /** Deletes the {@code vc_externaldata} rows this instance wrote. */
    void deleteRows() throws Exception {
        for (KeyValue key : rows) {
            try (Connection con = connections.getConnection(new Object());
                 PreparedStatement ps = con.prepareStatement("DELETE FROM vc_externaldata WHERE id = ?")) {
                ps.setObject(1, Long.parseLong(key.toString()));
                ps.executeUpdate();
                con.commit();
            }
        }
        rows.clear();
    }

    private DatabaseServerImpl databaseServer() throws Exception {
        return new DatabaseServerImpl(connections, connections.getKeyFactory());
    }

    /** A {@code vc_externaldata} row of {@code owner}, as {@code FieldDataService} writes one; no files. */
    ExternalDataIdentifier row(User owner) throws Exception {
        return row(owner, "fdtest" + (++names) + "_" + System.nanoTime());
    }

    /** {@link #row(User)} named {@code name}. */
    ExternalDataIdentifier row(User owner, String name) throws Exception {
        ExternalDataIdentifier edi = databaseServer().saveFieldDataEDI(new FieldDataExternalDataIDEntry(owner, name, "test"));
        rows.add(edi.getKey());
        return edi;
    }

    /** The controller {@code FieldDataService} writes field data files with, over this storage. */
    private DataSetControllerImpl writer() throws Exception {
        return new DataSetControllerImpl(null, primary, primary);
    }

    /**
     * Field data of {@code owner} copied from a result fixture's job 0 ({@code fieldDataCopySim}, as "save the results as
     * field data" does): the source files under the fixture's owner, the copy under {@code owner}.
     */
    ExternalDataIdentifier copied(User owner, String[] fixture) throws Exception {
        return copied(owner, fixture, null);
    }

    /** {@link #copied(User, String[])} named {@code name} (null for a generated name). */
    ExternalDataIdentifier copied(User owner, String[] fixture, String setName) throws Exception {
        Path sourceDir = Files.createDirectories(primary.toPath().resolve(FIXTURE_OWNER.getName()));
        try (Stream<Path> files = Files.list(Paths.get(fixture[0]))) {
            for (Path p : (Iterable<Path>) files::iterator) {
                String name = p.getFileName().toString();
                if (Files.isRegularFile(p) && name.startsWith("SimID_" + fixture[1] + "_") && !Files.exists(sourceDir.resolve(name))) {
                    Files.copy(p, sourceDir.resolve(name));
                }
            }
        }
        ExternalDataIdentifier edi = setName == null ? row(owner) : row(owner, setName);
        writer().fieldDataCopySim(new KeyValue(fixture[1]), FIXTURE_OWNER, edi, 0, owner);
        return edi;
    }

    /** The image's value of channel {@code c} at time index {@code t}, element {@code i}: distinct for every triple. */
    static double imageValue(int t, int c, int i) {
        if (t == 1 && c == 0 && i == 3) {
            return Double.NaN;
        }
        if (t == 2 && c == 1 && i == 4) {
            return Double.POSITIVE_INFINITY;
        }
        return 1000.0 * t + 100.0 * c + 0.25 * i + (t + 1) * 0.001;
    }

    /** Field data of {@code owner} from an image ({@code fieldDataAdd}, as {@code FieldDataService.saveNewFieldDataFromFile}). */
    ExternalDataIdentifier image(User owner) throws Exception {
        ExternalDataIdentifier edi = row(owner);
        int n = IMAGE_SIZE.getXYZ();
        double[][][] data = new double[IMAGE_TIMES.size()][CHANNELS.size()][n];
        for (int t = 0; t < data.length; t++) {
            for (int c = 0; c < CHANNELS.size(); c++) {
                for (int i = 0; i < n; i++) {
                    data[t][c][i] = imageValue(t, c, i);
                }
            }
        }
        Extent extent = new Extent(7.0, 5.0, 1.0);
        Origin origin = new Origin(0.0, 0.0, 0.0);
        FieldData fieldData = new FieldData();
        fieldData.doubleData = data;
        fieldData.channelNames = CHANNELS;
        fieldData.variableTypes = new VariableType[]{VariableType.VOLUME, VariableType.VOLUME};
        fieldData.times = IMAGE_TIMES;
        fieldData.owner = owner;
        fieldData.origin = origin;
        fieldData.extent = extent;
        fieldData.iSize = IMAGE_SIZE;
        fieldData.annotation = "test";
        fieldData.cartesianMesh = CartesianMesh.createSimpleCartesianMesh(origin, extent, IMAGE_SIZE,
                new RegionImage(new VCImageUncompressed(null, new byte[n], extent, IMAGE_SIZE.getX(), IMAGE_SIZE.getY(),
                        IMAGE_SIZE.getZ()), 0, null, null, RegionImage.NO_SMOOTHING));
        writer().fieldDataAdd(fieldData, edi);
        return edi;
    }

    /**
     * Field data of {@code owner} named {@code name} from an image ({@code fieldDataAdd}): one volume channel,
     * {@code value} at every element and time, on a grid of {@code size} over {@code extent} from the origin.
     */
    ExternalDataIdentifier uniform(User owner, String name, String channel, List<Double> times, ISize size, Extent extent,
                                   double value) throws Exception {
        ExternalDataIdentifier edi = row(owner, name);
        int n = size.getXYZ();
        double[][][] data = new double[times.size()][1][n];
        for (double[][] t : data) {
            java.util.Arrays.fill(t[0], value);
        }
        Origin origin = new Origin(0.0, 0.0, 0.0);
        FieldData fieldData = new FieldData();
        fieldData.doubleData = data;
        fieldData.channelNames = List.of(channel);
        fieldData.variableTypes = new VariableType[]{VariableType.VOLUME};
        fieldData.times = times;
        fieldData.owner = owner;
        fieldData.origin = origin;
        fieldData.extent = extent;
        fieldData.iSize = size;
        fieldData.annotation = "test";
        fieldData.cartesianMesh = CartesianMesh.createSimpleCartesianMesh(origin, extent, size,
                new RegionImage(new VCImageUncompressed(null, new byte[n], extent, size.getX(), size.getY(), size.getZ()),
                        0, null, null, RegionImage.NO_SMOOTHING));
        writer().fieldDataAdd(fieldData, edi);
        return edi;
    }

    /** RPC's data service over the same files, its own controller and cache, as a separate pod. */
    DataServerImpl rpc() throws Exception {
        return new DataServerImpl(new DataSetControllerImpl(new Cachetable(20 * Cachetable.minute, 10_000_000L),
                primary, primary), null);
    }

    /** What RPC {@code getMesh} answers for the field data, after Java serialization: what the desktop holds today. */
    CartesianMesh rpcMesh(ExternalDataIdentifier edi) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ObjectOutputStream oos = new ObjectOutputStream(bos)) {
            oos.writeObject(rpc().getMesh(edi.getOwner(), edi));
        }
        try (ObjectInputStream ois = new ObjectInputStream(new ByteArrayInputStream(bos.toByteArray()))) {
            CartesianMesh mesh = (CartesianMesh) ois.readObject();
            mesh.getMembraneElements();
            return mesh;
        }
    }

    /** A file of the field data's, by suffix ({@code .functions}, {@code .log}, …). */
    File file(ExternalDataIdentifier edi, String suffix) {
        return new File(new File(primary, edi.getOwner().getName()), "SimID_" + edi.getKey() + "_0_" + suffix);
    }
}
