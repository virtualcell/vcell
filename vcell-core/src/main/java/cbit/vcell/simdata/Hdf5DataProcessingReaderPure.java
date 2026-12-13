package cbit.vcell.simdata;

import cbit.vcell.simdata.DataOperation.DataProcessingOutputDataValuesOP.DataIndexHelper;
import cbit.vcell.simdata.DataOperation.DataProcessingOutputDataValuesOP.TimePointHelper;
import cbit.vcell.simdata.DataOperationResults.DataProcessingOutputInfo.PostProcessDataType;
import org.vcell.util.Extent;
import org.vcell.util.ISize;
import org.vcell.util.Origin;
import org.vcell.util.document.TSJobResultsNoStats;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;


public class Hdf5DataProcessingReaderPure {


    /**
     * The post-processing info RPC answers ({@code DataSetControllerImpl.doDataOperation}): with every statistic's
     * values, whatever {@code infoOP.shouldIncludeStatValuesInInfo()} says (the reader has always ignored it, and some
     * callers asking without them read them: HybridSolverTester).
     */
    public DataOperationResults.DataProcessingOutputInfo getDataProcessingOutput(DataOperation.DataProcessingOutputInfoOP infoOP, File dataProcessingOutputFileHDF5) throws Exception {
        return getDataProcessingOutput(infoOP, dataProcessingOutputFileHDF5, true);
    }

    /**
     * The post-processing info, with the statistics' values only when {@code statistics}. Without, it is the catalogue
     * (the variables, units, types, image sizes, origins, extents and times, as with them) and
     * {@code getVariableStatValues()} is null: reading the values opens one dataset per post-processing time, which
     * takes minutes and much memory for a run of many thousands of times, and the dataset's variable list
     * ({@code SimulationData}) and an image read need none of them.
     */
    public DataOperationResults.DataProcessingOutputInfo getDataProcessingOutput(DataOperation.DataProcessingOutputInfoOP infoOP, File dataProcessingOutputFileHDF5, boolean statistics) throws Exception {
        Hdf5PostProcessor.PostProcessing postProcessing = new Hdf5PostProcessor.PostProcessing(dataProcessingOutputFileHDF5.toPath());
        postProcessing.read(statistics);
        //DataSetControllerImpl.DataProcessingHelper dataProcessingHelper = new DataSetControllerImpl.DataProcessingHelper();
        // TODO: populate this data from postprocessing

        // status_by_channel is a list of double arrays of shape (times), where each item of the list corresponds to a statistic
        List<double[]> timeseries_per_statistic = postProcessing.statistics_by_channel;
        HashMap<String,double[]> varStatValues = statistics ? new HashMap<>() : null;
        for (int i = 0; statistics && i < postProcessing.getVariables().size(); i++) {
            varStatValues.put(postProcessing.getVariables().get(i).stat_var_name(), timeseries_per_statistic.get(i));
        }
        // collect data for the statistics variables
        List<String> varNames = new ArrayList<>(postProcessing.getVariables().stream().map(vi -> vi.stat_var_name()).toList());
        List<String> units = new ArrayList<>(postProcessing.getVariables().stream().map(vi -> vi.unit()).toList());
        List<PostProcessDataType> vtypes = new ArrayList<>(postProcessing.getVariables().stream().map(vi -> PostProcessDataType.statistic).toList());
        List<ISize> isizes = new ArrayList<>(postProcessing.getVariables().stream().map(im -> (ISize) null).toList());
        List<Origin> origins = new ArrayList<>(postProcessing.getVariables().stream().map(im -> (Origin) null).toList());
        List<Extent> extents = new ArrayList<>(postProcessing.getVariables().stream().map(im -> (Extent) null).toList());
        // add data for the image variables
        for (Hdf5PostProcessor.ImageMetadata imageMetadata : postProcessing.imageMetadata){
            varNames.add(imageMetadata.name);
            units.add(null);
            vtypes.add(PostProcessDataType.image);
            // shape is the dataset's dimensions reversed: (1, nx, ny) for 2D, (nz, nx, ny) for 3D (the solver writes (ny, nx)
            // and (ny, nx, nz)), so x is shape[1] and y shape[2], as Hdf5DataProcessingReaderNative swapped them
            isizes.add(new ISize(imageMetadata.shape[1],imageMetadata.shape[2],imageMetadata.shape[0]));
            origins.add(new Origin(imageMetadata.origin[0],imageMetadata.origin[1],imageMetadata.origin[2]));
            extents.add(new Extent(imageMetadata.extent[0],imageMetadata.extent[1],imageMetadata.extent[2]));
        }
        DataOperationResults.DataProcessingOutputInfo info = new DataOperationResults.DataProcessingOutputInfo(
                infoOP.getVCDataIdentifier(),
                varNames.toArray(new String[0]),
                isizes.toArray(new ISize[0]),
                postProcessing.times,
                units.toArray(new String[0]),
                vtypes.toArray(new PostProcessDataType[0]),
                origins.toArray(new Origin[0]),
                extents.toArray(new Extent[0]),
                varStatValues
        );


        return DataOperationResults.DataProcessingOutputInfo.withFunctionMap(info, infoOP.getOutputContext());
    }


    public DataOperationResults.DataProcessingOutputDataValues getDataProcessingOutput(DataOperation.DataProcessingOutputDataValuesOP dataValuesOp, File dataProcessingOutputFileHDF5) throws Exception {
        Hdf5PostProcessor.PostProcessing postProcessing = new Hdf5PostProcessor.PostProcessing(dataProcessingOutputFileHDF5.toPath());
        postProcessing.read(false);   // the times and the images' catalogue: no statistic is read
        // every post-processing time (LoadFRAPData, FrapDataUtils), or the indices of the times asked for, found by ==
        TimePointHelper timePointHelper = dataValuesOp.getTimePointHelper();
        int[] timeIndices = new int[timePointHelper.isAllTimePoints() ? postProcessing.times.length
                : timePointHelper.getTimePoints().length];
        for (int i = 0; i < timeIndices.length && timePointHelper.isAllTimePoints(); i++) {
            timeIndices[i] = i;
        }
        for (int i = 0; i < timeIndices.length && !timePointHelper.isAllTimePoints(); i++) {
            timeIndices[i] = -1;
            for (int j = 0; j < postProcessing.times.length; j++) {
                if (postProcessing.times[j] == dataValuesOp.getTimePointHelper().getTimePoints()[i]){
                    timeIndices[i] = j;
                    break;
                }
            }
            if (timeIndices[i] == -1){
                throw new Exception("Time point not found in postprocessing data: " + dataValuesOp.getTimePointHelper().getTimePoints()[i]);
            }
        }
        double[][] timeSpecificDataValues = new double[timeIndices.length][];
        Hdf5PostProcessor.ImageMetadata imageMetadata = postProcessing.imageMetadata.stream().filter(im -> im.name.equals(dataValuesOp.getVariableName())).findFirst().orElse(null);
        int count = 0;
        for (int timeIndex : timeIndices) {
            double[][][] values3D = postProcessing.readImageData(imageMetadata, timeIndex);
            // flatten 3D array into 1D array
            double[] values1D = new double[values3D.length * values3D[0].length * values3D[0][0].length];
            int k = 0;
            for (int i = 0; i < values3D.length; i++) {
                for (int j = 0; j < values3D[0].length; j++) {
                    for (int l = 0; l < values3D[0][0].length; l++) {
                        values1D[k++] = values3D[i][j][l];
                    }
                }
            }
            timeSpecificDataValues[count++] = selected(values1D, imageMetadata.shape[0], dataValuesOp.getDataIndexHelper());
        }

        return new DataOperationResults.DataProcessingOutputDataValues(
                dataValuesOp.getVCDataIdentifier(),
                dataValuesOp.getVariableName(),
                dataValuesOp.getTimePointHelper(),
                dataValuesOp.getDataIndexHelper(),
                timeSpecificDataValues);
    }


    /**
     * The values {@code helper} asks for, as the reader answered before it was rewritten (Hdf5DataProcessingReaderNative):
     * the whole image; one z plane; or the values at the given indexes, in their order. The image is the solver's buffer,
     * x fastest, then y, then z, whatever its dataset's dimensions say (GaussianConvolutionDataGenerator writes 3D as
     * (ny, nx, nz)), so a plane is the image's values divided by its {@code planes} (nz).
     */
    public static double[] selected(double[] image, int planes, DataIndexHelper helper) {
        if (helper == null || helper.isAllDataIndexes()) {
            return image;
        }
        if (helper.isSingleSlice()) {
            int xy = image.length / planes;
            double[] slice = new double[xy];
            System.arraycopy(image, helper.getSliceIndex() * xy, slice, 0, xy);
            return slice;
        }
        int[] indexes = helper.getDataIndexes();
        double[] out = new double[indexes.length];
        for (int i = 0; i < indexes.length; i++) {
            out[i] = image[indexes[i]];
        }
        return out;
    }

    public DataOperationResults.DataProcessingOutputTimeSeriesValues getDataProcessingOutput(DataOperation.DataProcessingOutputTimeSeriesOP timeSeriesOp, File dataProcessingOutputFileHDF5) throws Exception {
        Hdf5PostProcessor.PostProcessing postProcessing = new Hdf5PostProcessor.PostProcessing(dataProcessingOutputFileHDF5.toPath());
        postProcessing.read(false);   // the times and the images' catalogue: no statistic is read
        String[] varNames = timeSeriesOp.getTimeSeriesJobSpec().getVariableNames();
        int[][] meshIndices = timeSeriesOp.getTimeSeriesJobSpec().getIndices(); // shape is (n_variables, n_indices)
        double startTime = timeSeriesOp.getTimeSeriesJobSpec().getStartTime();
        double endTime = timeSeriesOp.getTimeSeriesJobSpec().getEndTime();
        int step = timeSeriesOp.getTimeSeriesJobSpec().getStep();
        double[] allTimes = postProcessing.times;
        // find indices of allTimes which are in the range [startTime, endTime]
        List<Integer> timeIndices = new ArrayList<>();
        for (int i = 0; i < allTimes.length; i++) {
            if (allTimes[i] >= startTime && allTimes[i] <= endTime) {
                timeIndices.add(i);
            }
        }
        // step 0 (or less) asks for the start time only, as DataSetControllerImpl.getTimeSeriesValues reads it (a step
        // below 1 used to loop forever here)
        if (step < 1) {
            timeIndices = timeIndices.isEmpty() ? timeIndices : new ArrayList<>(List.of(timeIndices.get(0)));
        }
        // if step is more than one, trim timeIndices to only include every step-th index
        else if (step != 1) {
            List<Integer> newTimeIndices = new ArrayList<>();
            for (int i = 0; i < timeIndices.size(); i += step) {
                newTimeIndices.add(timeIndices.get(i));
            }
            timeIndices = newTimeIndices;
        }
        // extract the time points
        double[] timePoints = timeIndices.stream().map(i -> allTimes[i]).mapToDouble(d -> d).toArray();
        // loop over varNames and timeIndices to extract the data
        double[][][] timeSeriesFormatedValuesArr = new double[varNames.length][][];
        for (int varIndex = 0; varIndex < varNames.length; varIndex++) {
            String varName = varNames[varIndex];
            Hdf5PostProcessor.ImageMetadata imageMetadata = postProcessing.imageMetadata.stream().filter(im -> im.name.equals(varName)).findFirst().orElse(null);

            // each variable has rows for its own indices (they were all sized by the first variable's)
            timeSeriesFormatedValuesArr[varIndex] = new double[meshIndices[varIndex].length + 1][timePoints.length];
            // add time array as the first element of the values array for this variable
            timeSeriesFormatedValuesArr[varIndex][0] = timePoints;

            // loop over time indices to extract the images for each time point; column t of the answer is the t-th
            // selected time (not timeIndex, the index into all post-processing times: docs/api-v2-exports-postprocessing-design.md §3.4)
            for (int t = 0; t < timeIndices.size(); t++) {
                int timeIndex = timeIndices.get(t);
                double[][][] values3D = postProcessing.readImageData(imageMetadata, timeIndex);
                // flatten 3D array into 1D array
                double[] values1D = new double[values3D.length * values3D[0].length * values3D[0][0].length];
                int k = 0;
                for (int i = 0; i < values3D.length; i++) {
                    for (int j = 0; j < values3D[0].length; j++) {
                        for (int l = 0; l < values3D[0][0].length; l++) {
                            values1D[k++] = values3D[i][j][l];
                        }
                    }
                }
                // loop over the 1D indices to set the values for this time point and variable
                for (int i=0; i < meshIndices[varIndex].length; i++){
                    int meshIndex = meshIndices[varIndex][i];
                    timeSeriesFormatedValuesArr[varIndex][i + 1][t] = values1D[meshIndex];
                }
            }
        }
        TSJobResultsNoStats timeSeriesJobResults = new TSJobResultsNoStats(varNames, meshIndices, timePoints, timeSeriesFormatedValuesArr);
        return new DataOperationResults.DataProcessingOutputTimeSeriesValues(timeSeriesOp.getVCDataIdentifier(), timeSeriesJobResults);
    }
}
