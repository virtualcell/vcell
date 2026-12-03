package org.vcell.restq.db;

import cbit.image.VCImage;
import cbit.image.VCImageUncompressed;
import cbit.image.VCPixelClass;
import cbit.vcell.biomodel.BioModel;
import cbit.vcell.mapping.SimulationContext;
import cbit.vcell.modeldb.DatabaseServerImpl;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.xml.XMLSource;
import cbit.vcell.xml.XmlHelper;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.vcell.restq.TestEndpointUtils;
import org.vcell.restq.config.CDIVCellConfigProvider;
import org.vcell.util.BigString;
import org.vcell.util.document.KeyValue;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.HashSet;
import java.util.Set;

/**
 * Geometry-memory plan (docs/geometry-memory.md, section 5.10): saving a NEW BioModel whose applications share
 * one image wrote one vc_image row per application.
 *
 * VCML inlines a full copy of the geometry, image included, into every application, so parsing the document
 * gives N distinct-but-equal VCImage objects. ServerDocumentManager.saveBioModel kept its
 * memory-to-database map keyed by object identity, so each copy of a never-saved image took the insert branch,
 * and each insert after the first collided on the name and was renamed with a random suffix. Production holds
 * ~944 surplus rows written this way; "10spines", the image in this fixture, has 15 rows for 15 geometries.
 *
 * The fixture is published biomodel 31584491: three applications over one 3D image.
 */
@QuarkusTest
public class SaveBioModelImageRowsTest {

    private static final String FIXTURE = "/org/vcell/restq/db/three_apps_one_image.vcml";

    @Inject
    AgroalConnectionFactory agroalConnectionFactory;

    private DatabaseServerImpl databaseServer;

    @BeforeAll
    public static void setupConfig() {
        PropertyLoader.setConfigProvider(new CDIVCellConfigProvider());
    }

    @BeforeEach
    public void setup() throws Exception {
        databaseServer = new DatabaseServerImpl(agroalConnectionFactory, agroalConnectionFactory.getKeyFactory());
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
    }

    @AfterEach
    public void cleanup() throws Exception {
        TestEndpointUtils.clearAllBioModelEntries(agroalConnectionFactory);
    }

    /** The fixture as a never-saved document: every version cleared, so every image takes the insert branch. */
    private static BioModel newBioModelFromFixture(String name) throws Exception {
        BioModel bioModel = XmlHelper.XMLToBioModel(new XMLSource(TestEndpointUtils.getResourceString(FIXTURE)));
        bioModel.clearVersion();
        bioModel.visitChildVersionables(new BioModel.ClearVersion());
        bioModel.setName(name);
        return bioModel;
    }

    private BioModel save(BioModel bioModel) throws Exception {
        BigString saved = databaseServer.saveBioModel(TestEndpointUtils.administratorUser,
                new BigString(XmlHelper.bioModelToXML(bioModel)), null);
        return XmlHelper.XMLToBioModel(new XMLSource(saved.toString()));
    }

    private int countRows(String table) throws Exception {
        Connection connection = agroalConnectionFactory.getConnection(new Object());
        try (Statement stmt = connection.createStatement(); ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM " + table)) {
            rs.next();
            return rs.getInt(1);
        } finally {
            agroalConnectionFactory.release(connection, new Object());
        }
    }

    private static Set<KeyValue> imageKeys(BioModel bioModel) {
        Set<KeyValue> keys = new HashSet<>();
        for (SimulationContext sc : bioModel.getSimulationContexts()) {
            VCImage image = sc.getGeometry().getGeometrySpec().getImage();
            Assertions.assertNotNull(image, "every application of the fixture uses the image geometry");
            Assertions.assertNotNull(image.getKey(), "a saved image has a key");
            keys.add(image.getKey());
        }
        return keys;
    }

    @Test
    public void newModelWithOneImageInThreeApplicationsWritesOneImageRow() throws Exception {
        BioModel bioModel = newBioModelFromFixture("three_apps_one_image");
        Assertions.assertEquals(3, bioModel.getNumSimulationContexts());

        BioModel saved = save(bioModel);

        Assertions.assertEquals(1, countRows("vc_image"), "one image, so one vc_image row");
        Assertions.assertEquals(1, imageKeys(saved).size(), "all three applications reference that one row");
        Assertions.assertEquals("10spines", saved.getSimulationContext(0).getGeometry().getGeometrySpec().getImage().getName(),
                "the image keeps its name; nothing collided, so nothing was renamed");
    }

    @Test
    public void resavingUnchangedWritesNoImageRows() throws Exception {
        BioModel saved = save(newBioModelFromFixture("three_apps_one_image"));
        int imageRows = countRows("vc_image");

        // any change, so the save is not refused as a no-op; the images are untouched
        saved.setDescription("edited " + System.nanoTime());
        BioModel resaved = save(saved);

        Assertions.assertEquals(imageRows, countRows("vc_image"), "an unchanged image is not inserted again");
        Assertions.assertEquals(imageKeys(saved), imageKeys(resaved), "the applications keep the same image row");
    }

    @Test
    public void distinctImagesStayDistinct() throws Exception {
        BioModel bioModel = newBioModelFromFixture("three_apps_two_images");
        // a genuinely different image in the last application: same pixels, different name
        VCImage last = bioModel.getSimulationContext(2).getGeometry().getGeometrySpec().getImage();
        last.setName("10spines_copy");

        BioModel saved = save(bioModel);

        Assertions.assertEquals(2, countRows("vc_image"), "two different images, two rows");
        Assertions.assertEquals(2, imageKeys(saved).size());
    }

    // Negative controls for the merge rule: a copy is merged only if name, description, pixels, and pixel classes
    // (names, pixel values, order) all match. Each case below differs in exactly one of these and must keep two rows.

    private static VCImage imageOf(BioModel bioModel, int application) {
        return bioModel.getSimulationContext(application).getGeometry().getGeometrySpec().getImage();
    }

    /** Gives the application a different image object, and regenerates the regions the geometry save requires. */
    private static void replaceImage(BioModel bioModel, int application, VCImage image) throws Exception {
        cbit.vcell.geometry.Geometry geometry = bioModel.getSimulationContext(application).getGeometry();
        geometry.getGeometrySpec().setImage(image);
        geometry.getGeometrySurfaceDescription().updateAll();
    }

    /** An independent copy of the image: same pixels, name and description, with the given pixel classes. */
    private static VCImage copyWithPixelClasses(VCImage image, VCPixelClass[] pixelClasses) throws Exception {
        VCImage copy = new VCImageUncompressed(null, image.getPixels().clone(), image.getExtent(),
                image.getNumX(), image.getNumY(), image.getNumZ());
        copy.setPixelClasses(pixelClasses);
        copy.setName(image.getName());
        copy.setDescription(image.getDescription());
        return copy;
    }

    private void assertLastApplicationIsItsOwnImage(BioModel bioModel, String why) throws Exception {
        BioModel saved = save(bioModel);
        Assertions.assertEquals(2, countRows("vc_image"), why);
        Assertions.assertEquals(2, imageKeys(saved).size(), why);
    }

    @Test
    public void sameNameDifferentPixelsStaysDistinct() throws Exception {
        BioModel bioModel = newBioModelFromFixture("same_name_different_pixels");
        VCImage last = imageOf(bioModel, 2);
        // swap the values of two voxels holding different pixel values: same pixel classes, different content
        byte[] pixels = last.getPixels().clone();
        int a = 0;
        int b = 1;
        while (b < pixels.length && pixels[b] == pixels[a]) {
            b++;
        }
        Assertions.assertTrue(b < pixels.length, "fixture has more than one pixel value");
        byte tmp = pixels[a];
        pixels[a] = pixels[b];
        pixels[b] = tmp;
        VCImage changed = new VCImageUncompressed(null, pixels, last.getExtent(), last.getNumX(), last.getNumY(), last.getNumZ());
        changed.setPixelClasses(last.getPixelClasses());
        changed.setName(last.getName());
        changed.setDescription(last.getDescription());
        replaceImage(bioModel, 2, changed);

        assertLastApplicationIsItsOwnImage(bioModel, "same name, different pixels: two rows");
    }

    @Test
    public void sameNameAndPixelsDifferentDescriptionStaysDistinct() throws Exception {
        BioModel bioModel = newBioModelFromFixture("same_pixels_different_description");
        VCImage last = imageOf(bioModel, 2);
        last.setDescription(String.valueOf(last.getDescription()) + " (different)");

        assertLastApplicationIsItsOwnImage(bioModel, "same name and pixels, different description: two rows");
    }

    @Test
    public void sameNameAndPixelsDifferentPixelClassNamesStaysDistinct() throws Exception {
        BioModel bioModel = newBioModelFromFixture("same_pixels_different_region_names");
        VCImage last = imageOf(bioModel, 2);
        VCPixelClass[] renamed = new VCPixelClass[last.getPixelClasses().length];
        for (int i = 0; i < renamed.length; i++) {
            VCPixelClass pc = last.getPixelClasses()[i];
            renamed[i] = new VCPixelClass(null, pc.getPixelClassName() + "_renamed", pc.getPixel());
        }
        replaceImage(bioModel, 2, copyWithPixelClasses(last, renamed));

        assertLastApplicationIsItsOwnImage(bioModel, "same name and pixels, different pixel class names: two rows");
    }

    @Test
    public void sameNameAndPixelsPixelClassesInDifferentOrderStaysDistinct() throws Exception {
        BioModel bioModel = newBioModelFromFixture("same_pixels_reordered_classes");
        VCImage last = imageOf(bioModel, 2);
        VCPixelClass[] reversed = new VCPixelClass[last.getPixelClasses().length];
        Assertions.assertTrue(reversed.length > 1, "fixture has more than one pixel class");
        for (int i = 0; i < reversed.length; i++) {
            reversed[i] = last.getPixelClasses()[reversed.length - 1 - i];
        }
        replaceImage(bioModel, 2, copyWithPixelClasses(last, reversed));

        assertLastApplicationIsItsOwnImage(bioModel, "same name and pixels, pixel classes in a different order: two rows");
    }

    @Test
    public void copiesWithNoNameAreOneImage() throws Exception {
        BioModel bioModel = newBioModelFromFixture("three_apps_unnamed_image");
        for (int i = 0; i < bioModel.getNumSimulationContexts(); i++) {
            imageOf(bioModel, i).setName("");
        }

        BioModel saved = save(bioModel);

        Assertions.assertEquals(1, countRows("vc_image"), "copies submitted without a name are one image");
        Assertions.assertEquals(1, imageKeys(saved).size());
    }
}
