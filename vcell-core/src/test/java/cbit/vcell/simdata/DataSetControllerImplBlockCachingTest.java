package cbit.vcell.simdata;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;

import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.TimeSeriesJobSpec;
import org.vcell.util.document.User;
import org.vcell.util.document.VCDataJobID;

/**
 * The /api/v2 data area's controller keeps no blocks in its Cachetable (docs/api-v2-field-values-mesh-design.md §5.1,
 * FM-13): {@code DataSetControllerImpl}'s {@code blockCaching} flag, which a time series (that turns caching off while
 * it runs) must restore, not turn on. The data service's default is unchanged.
 */
@Tag("Fast")
public class DataSetControllerImplBlockCachingTest {

    private static final File SIMDATA = new File("src/test/resources/simdata");
    private static final OutputContext NONE = new OutputContext(new AnnotatedFunction[0]);
    private static final VCSimulationDataIdentifier ID = new VCSimulationDataIdentifier(
            new VCSimulationIdentifier(new KeyValue("1771409053"), User.tempUser), 0);

    private static PDEDataInfo blockKey(DataSetControllerImpl dsc, String variable, double time) throws Exception {
        long stamp = dsc.getVCData(ID).getDataBlockTimeStamp(DataSetControllerImpl.PDE_DATA, time);
        return new PDEDataInfo(ID.getOwner(), ID.getID(), variable, time, stamp);
    }

    @Test
    public void withoutBlockCachingTheCachetableHoldsTheDatasetOnly() throws Exception {
        Cachetable cache = new Cachetable(Cachetable.minute, 10_000_000L);
        DataSetControllerImpl dsc = new DataSetControllerImpl(cache, SIMDATA, SIMDATA, false);
        assertFalse(dsc.isBlockCaching());
        dsc.getSimDataBlock(NONE, ID, "C_cyt", 0.5);
        assertNull(cache.get(blockKey(dsc, "C_cyt", 0.5)), "no block cached");
        assertNotNull(cache.get(ID), "the dataset is");
        double[] first = dsc.getSimDataBlock(NONE, ID, "C_cyt", 0.5).getData();
        double[] second = dsc.getSimDataBlock(NONE, ID, "C_cyt", 0.5).getData();
        assertFalse(first == second, "each read returns an array of its own");
    }

    /** Negative control: the data service's default caches the block, the very array it returns. */
    @Test
    public void theDefaultStillCachesBlocks() throws Exception {
        Cachetable cache = new Cachetable(Cachetable.minute, 10_000_000L);
        DataSetControllerImpl dsc = new DataSetControllerImpl(cache, SIMDATA, SIMDATA);
        assertTrue(dsc.isBlockCaching());
        SimDataBlock block = dsc.getSimDataBlock(NONE, ID, "C_cyt", 0.5);
        assertSame(block, cache.get(blockKey(dsc, "C_cyt", 0.5)));
    }

    @Test
    public void aTimeSeriesRestoresTheFlagInsteadOfTurningCachingOn() throws Exception {
        Cachetable cache = new Cachetable(Cachetable.minute, 10_000_000L);
        DataSetControllerImpl dsc = new DataSetControllerImpl(cache, SIMDATA, SIMDATA, false);
        TimeSeriesJobSpec spec = new TimeSeriesJobSpec(new String[]{"C_cyt"}, new int[][]{{0}}, null, 0.0, 1, 1.0,
                new VCDataJobID(1, User.tempUser, false));
        try {
            dsc.getTimeSeriesValues(NONE, ID, spec);
        } catch (Exception e) {
            // the flag is restored in a finally; whether the series succeeds does not matter here
        }
        dsc.getSimDataBlock(NONE, ID, "C_cyt", 1.0);
        assertNull(cache.get(blockKey(dsc, "C_cyt", 1.0)), "still no block cached after a time series");
    }
}
