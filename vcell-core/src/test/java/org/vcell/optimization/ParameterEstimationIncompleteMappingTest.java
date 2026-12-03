package org.vcell.optimization;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.mapping.SimulationContext;
import cbit.vcell.modelopt.AnalysisTask;
import cbit.vcell.modelopt.ParameterEstimationTask;
import cbit.vcell.modelopt.ParameterMappingSpec;
import cbit.vcell.opt.OptimizationResultSet;
import cbit.vcell.xml.XMLSource;
import cbit.vcell.xml.XmlHelper;
import org.apache.commons.io.IOUtils;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.util.Issue;
import org.vcell.util.IssueContext;

import java.io.FileNotFoundException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Public BioModel 0D_Full_3compartment_IS_ (key 220138948): both parameter-estimation tasks of the "0D"
 * application map only the time column of their reference data, and both carry a saved
 * OptimizationResultSet. Opening the application used to raise an error dialog
 * ("reference data was not associated with model, must map time and at least one other column").
 * An incomplete mapping must be reported as an issue instead, while solving still refuses it.
 */
@Tag("Fast")
public class ParameterEstimationIncompleteMappingTest {

    private static final String FIXTURE = "ParamEst_incomplete_refdata_mapping.vcml";
    // task name -> its unmapped reference data column
    private static final Map<String, String> UNMAPPED_COLUMN = Map.of("DefaultTask", "¿M", "task1", "oat-tx");

    @Test
    public void openingTaskWithIncompleteMapping_doesNotThrow_andReportsIssue() throws Exception {
        BioModel bioModel = loadFixture();
        SimulationContext simContext = bioModel.getSimulationContext("0D");
        assertNotNull(simContext);
        List<ParameterEstimationTask> tasks = parameterEstimationTasks(simContext);
        assertEquals(UNMAPPED_COLUMN.keySet(), tasks.stream().map(ParameterEstimationTask::getName).collect(Collectors.toSet()));

        for (ParameterEstimationTask task : tasks) {
            // what ParameterEstimationRunTaskPanel.setParameterEstimationTask() does to show the saved results
            // (OptimizationSolutionParameterTableModel.refresh): look up each fitted parameter's model parameter
            OptimizationResultSet resultSet = task.getOptimizationResultSet();
            assertNotNull(resultSet, "fixture task '" + task.getName() + "' should carry saved results");
            for (String mathName : resultSet.getOptSolverResultSet().getParameterNames()) {
                assertDoesNotThrow(() -> task.getModelParameterByMathName(mathName),
                        "looking up '" + mathName + "' in task '" + task.getName() + "'");
            }
            // what ParameterMappingPanel's copy action does for the "Solution" column
            for (ParameterMappingSpec pms : task.getModelOptimizationSpec().getParameterMappingSpecs()) {
                assertDoesNotThrow(() -> task.getCurrentSolution(pms));
            }

            // the task's own issues name the unmapped column
            List<Issue> issues = new ArrayList<>();
            assertDoesNotThrow(() -> task.gatherIssues(new IssueContext(), issues));
            String column = UNMAPPED_COLUMN.get(task.getName());
            assertTrue(issues.stream().anyMatch(i -> i.getMessage().contains("'" + column + "'")
                            && i.getMessage().contains("'" + task.getName() + "'")
                            && i.getSeverity().ordinal() >= Issue.Severity.WARNING.ordinal()),
                    "expected an issue naming task '" + task.getName() + "' and column '" + column + "', got " + messages(issues));
        }

        // and they reach the model-wide Problems list
        List<Issue> modelIssues = new ArrayList<>();
        assertDoesNotThrow(() -> bioModel.gatherIssues(new IssueContext(), modelIssues));
        for (String column : UNMAPPED_COLUMN.values()) {
            assertTrue(modelIssues.stream().anyMatch(i -> i.getMessage().contains("'" + column + "'")),
                    "expected a BioModel issue naming column '" + column + "', got " + messages(modelIssues));
        }
    }

    @Test
    public void solvingWithIncompleteMapping_stillRefusesWithClearMessage() throws Exception {
        BioModel bioModel = loadFixture();
        for (ParameterEstimationTask task : parameterEstimationTasks(bioModel.getSimulationContext("0D"))) {
            // select a parameter so the refusal is about the reference data, not the parameter selection
            task.getModelOptimizationSpec().getParameterMappingSpecs()[0].setSelected(true);
            String column = UNMAPPED_COLUMN.get(task.getName());

            RuntimeException e1 = assertThrows(RuntimeException.class, task::refreshMappings);
            assertTrue(e1.getMessage().contains("'" + column + "'"), e1.getMessage());

            RuntimeException e2 = assertThrows(RuntimeException.class, () -> CopasiUtils.paramTaskToOptProblem(task));
            assertTrue(e2.getMessage().contains("'" + column + "'"), e2.getMessage());
        }
    }

    @Test
    public void completeMapping_stillProvidesMathSymbolMapping() throws Exception {
        // positive control: a fully mapped task keeps its display mapping and raises no unmapped-column issue
        BioModel bioModel = loadFixture("Biomodel_simple_parest.vcml");
        ParameterEstimationTask task = (ParameterEstimationTask) bioModel.getSimulationContext(0).getAnalysisTasks(0);
        assertTrue(task.isReferenceDataMappingComplete());
        assertNotNull(task.getMathSymbolMappingIfAvailable());
        List<Issue> issues = new ArrayList<>();
        task.gatherIssues(new IssueContext(), issues);
        assertTrue(issues.stream().noneMatch(i -> i.getCategory() == Issue.IssueCategory.ParameterEstimationRefereceDataNotMapped), messages(issues));
    }

    private static List<ParameterEstimationTask> parameterEstimationTasks(SimulationContext simContext) {
        List<ParameterEstimationTask> tasks = new ArrayList<>();
        for (AnalysisTask analysisTask : simContext.getAnalysisTasks()) {
            if (analysisTask instanceof ParameterEstimationTask pet) tasks.add(pet);
        }
        return tasks;
    }

    private static String messages(List<Issue> issues) {
        return issues.stream().map(Issue::getMessage).collect(Collectors.joining(" | ", "[", "]"));
    }

    private static BioModel loadFixture() throws Exception {
        return loadFixture(FIXTURE);
    }

    private static BioModel loadFixture(String fileName) throws Exception {
        try (InputStream inputStream = ParameterEstimationIncompleteMappingTest.class.getResourceAsStream(fileName)) {
            if (inputStream == null) throw new FileNotFoundException("file not found! " + fileName);
            String vcml = IOUtils.toString(inputStream, StandardCharsets.UTF_8);
            return XmlHelper.XMLToBioModel(new XMLSource(vcml));
        }
    }
}
