package cbit.vcell.simdata.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.awt.Component;
import java.awt.Container;
import java.beans.PropertyChangeListener;
import java.util.List;
import java.util.Vector;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.DefaultListCellRenderer;
import javax.swing.JList;
import javax.swing.ListCellRenderer;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.util.Coordinate;
import org.vcell.util.Extent;
import org.vcell.util.ISize;
import org.vcell.util.Origin;
import org.vcell.util.document.TSJobResultsNoStats;
import org.vcell.util.document.TimeSeriesJobResults;
import org.vcell.util.document.TimeSeriesJobSpec;
import org.vcell.util.document.User;

import cbit.plot.PlotData;
import cbit.plot.gui.PlotPane;
import cbit.rmi.event.DataJobListener;
import cbit.vcell.export.server.ExportSpecs;
import cbit.vcell.geometry.CurveSelectionInfo;
import cbit.vcell.geometry.SinglePoint;
import cbit.vcell.math.Variable;
import cbit.vcell.math.VariableType;
import cbit.vcell.simdata.DataIdentifier;
import cbit.vcell.simdata.DataOperation;
import cbit.vcell.simdata.DataOperationResults;
import cbit.vcell.simdata.PDEDataContext;
import cbit.vcell.simdata.ParticleDataBlock;
import cbit.vcell.simdata.SimDataBlock;
import cbit.vcell.simdata.SpatialSelection;
import cbit.vcell.simdata.SpatialSelectionVolume;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solver.Simulation;
import cbit.vcell.solver.SimulationModelInfo.DataSymbolMetadataResolver;
import cbit.vcell.solvers.CartesianMesh;
import cbit.vcell.solvers.CartesianMeshFactory;
import cbit.vcell.solvers.MembraneElement;
import cbit.vcell.solvers.SubdomainInfo;
import cbit.vcell.solvers.SubdomainInfo.CompartmentSubdomainInfo;
import cbit.vcell.solvers.SubdomainInfo.MembraneSubdomainInfo;

/**
 * Soak 2026-12-18: deselecting every Y-axis variable in the Time Plot window sent a time series of no variables
 * (RPC failed it with an index out of bounds, then the plot threw an NPE in {@code Plot2D.initialize}). With nothing
 * selected the window now asks for nothing and shows an empty plot.
 */
@Tag("Fast")
public class PdeTimePlotMultipleVariablesPanelTest {

	static final DataIdentifier A = new DataIdentifier("A", VariableType.VOLUME, new Variable.Domain("cyt"), false, "A");
	static final DataIdentifier B = new DataIdentifier("B", VariableType.VOLUME, new Variable.Domain("cyt"), false, "B");
	static final double[] TIMES = {0.0, 1.0};

	@Test
	public void deselectingEveryVariableAsksForNothingAndEmptiesThePlot() throws Exception {
		AtomicInteger requests = new AtomicInteger();
		AtomicReference<Throwable> failure = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> {
			try {
				PdeTimePlotMultipleVariablesPanel panel = panel(requests);
				PlotPane plotPane = find(panel, PlotPane.class);
				assertNotNull(plotPane.getPlot2D(), "the opening plot (control)");
				JList<?> variables = variableList(panel);
				assertEquals(0, variables.getSelectedIndex(), "A is selected (control)");

				variables.clearSelection();   // every Y-axis variable deselected

				assertNull(plotPane.getPlot2D(), "an empty plot");
			} catch (Throwable t) {
				failure.set(t);
			}
		});
		if (failure.get() != null) {
			throw new AssertionError(failure.get());
		}
		SwingUtilities.invokeAndWait(() -> { });   // anything dispatched on the event thread has had its turn
		assertEquals(0, requests.get(), "no time series asked for");
	}

	private static PdeTimePlotMultipleVariablesPanel panel(AtomicInteger requests) throws Exception {
		CartesianMesh mesh = CartesianMeshFactory.create(new ISize(2, 1, 1), new Origin(0, 0, 0), new Extent(2, 1, 1),
				List.of(new CartesianMeshFactory.VolumeRegion(0, 0, 2.0, "cyt")), List.of(), new int[] {0, 0},
				new MembraneElement[0], new int[0], new SubdomainInfo(
						new CompartmentSubdomainInfo[] {new CompartmentSubdomainInfo("cyt", 0)}, new MembraneSubdomainInfo[0]));
		Vector<SpatialSelection> points = new Vector<>();
		points.add(new SpatialSelectionVolume(new CurveSelectionInfo(new SinglePoint(new Coordinate(0.5, 0.5, 0.5))),
				VariableType.VOLUME, mesh));
		PDEDataContext context = new StubContext(requests, mesh);
		TSJobResultsNoStats opening = new TSJobResultsNoStats(new String[] {"A"}, new int[][] {{0}}, TIMES,
				new double[][][] {{TIMES, {1.0, 2.0}}});
		return new PdeTimePlotMultipleVariablesPanel(new Helper(context), points, points, opening);
	}

	private static JList<?> variableList(Container c) {
		for (Component child : c.getComponents()) {
			if (child instanceof JList<?> list && list.getModel().getSize() > 0
					&& list.getModel().getElementAt(0) instanceof DataIdentifier) {
				return list;
			}
			if (child instanceof Container inner) {
				JList<?> found = variableList(inner);
				if (found != null) {
					return found;
				}
			}
		}
		return null;
	}

	private static <T> T find(Container c, Class<T> type) {
		for (Component child : c.getComponents()) {
			if (type.isInstance(child)) {
				return type.cast(child);
			}
			if (child instanceof Container inner) {
				T found = find(inner, type);
				if (found != null) {
					return found;
				}
			}
		}
		return null;
	}

	private static final class Helper implements PdeTimePlotMultipleVariablesPanel.MultiTimePlotHelper {
		private final PDEDataContext context;

		Helper(PDEDataContext context) {
			this.context = context;
		}

		public DataIdentifier[] getCopyOfDisplayedDataIdentifiers() { return new DataIdentifier[] {A, B}; }
		public PDEDataContext getPdeDatacontext() { return context; }
		public User getUser() { return new User("test", null); }
		public ListCellRenderer getListCellRenderer() { return new DefaultListCellRenderer(); }
		public Simulation getsimulation() { return null; }
		public void addPropertyChangeListener(PropertyChangeListener propertyChangeListener) { }
		public void removeallPropertyChangeListeners() { }
		public VariableType getVariableType() { return VariableType.VOLUME; }
		public DataSymbolMetadataResolver getDataSymbolMetadataResolver() { return null; }
		public void addDataJobListener(DataJobListener listener) { }
		public void removeDataJobListener(DataJobListener listener) { }
	}

	private static final class StubContext extends PDEDataContext {
		private final AtomicInteger requests;
		private final CartesianMesh mesh;

		StubContext(AtomicInteger requests, CartesianMesh mesh) {
			this.requests = requests;
			this.mesh = mesh;
		}

		@Override public CartesianMesh getCartesianMesh() { return mesh; }
		@Override public DataIdentifier getDataIdentifier() { return A; }
		@Override public DataIdentifier[] getDataIdentifiers() { return new DataIdentifier[] {A, B}; }
		@Override public String getVariableName() { return A.getName(); }
		@Override public double[] getTimePoints() { return TIMES; }
		@Override public boolean isBusy() { return false; }
		@Override public TimeSeriesJobResults getTimeSeriesValues(TimeSeriesJobSpec spec) {
			requests.incrementAndGet();
			return null;
		}
		public AnnotatedFunction[] getFunctions() { return new AnnotatedFunction[0]; }
		public PlotData getLineScan(String variable, double time, SpatialSelection sel) { return null; }
		public DataOperationResults doDataOperation(DataOperation op) { return null; }
		public void makeRemoteFile(ExportSpecs exportSpecs) { }
		protected ParticleDataBlock getParticleDataBlock(double time) { return null; }
		protected SimDataBlock getSimDataBlock(String varName, double time) { return null; }
		public void refreshIdentifiers() { }
		public void refreshTimes() { }
	}
}
