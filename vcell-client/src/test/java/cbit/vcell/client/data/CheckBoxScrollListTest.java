package cbit.vcell.client.data;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.awt.Component;
import java.awt.Container;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import javax.swing.JCheckBox;
import javax.swing.JList;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.util.gui.DefaultListModelCivilized;

/**
 * The export panel's variable list (soak 2026-12-18): switching the export format from CSV to HDF5 with a row of the
 * list selected made every repaint throw a {@code NullPointerException}. The panel refills the list's model
 * ({@code DefaultListModelCivilized.setContents}); the model tells its listeners last-added first, so the list's own
 * UI heard of the new rows before the check boxes were rebuilt for them. With a row selected the UI measures the rows
 * then, through the renderer, which found no check box for a new row and threw; the throw ended the model's
 * notification, so the check boxes were never rebuilt and every later paint threw again.
 */
@Tag("Fast")
public class CheckBoxScrollListTest {

	@Test
	public void refillingTheModelWithARowSelectedRendersEveryNewRow() throws Exception {
		AtomicReference<Throwable> failure = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> {
			try {
				DefaultListModelCivilized model = new DefaultListModelCivilized();
				CheckBoxScrollList checks = new CheckBoxScrollList();
				checks.applyListModelToEntries(model);   // as PDEExportDataPanel wires it
				model.setContents(new String[] { "APC_Cell", "APCimm_Cell", "APCtot" });
				JList<String> list = listIn(checks);
				list.setSelectedIndex(0);                // the user clicked a row (the CSV export's variable)

				// the format changes: the panel refills the list (HDF5 lists other variables)
				assertDoesNotThrow(() -> model.setContents(new String[] { "APC_Cell", "Size_Cell" }));

				for (int i = 0; i < model.getSize(); i++) {
					final int row = i;
					Component c = assertDoesNotThrow(() -> list.getCellRenderer()
							.getListCellRendererComponent(list, (String) model.getElementAt(row), row, false, false));
					assertNotNull(c);
					assertEquals(model.getElementAt(row), ((JCheckBox) c).getText(), "the check box of row " + row);
				}
				// and the list still works: a box ticked is an item checked
				((JCheckBox) list.getCellRenderer().getListCellRendererComponent(list, "Size_Cell", 1, false, false)).doClick();
				assertEquals(List.of("Size_Cell"), checks.getCheckedItems());
			} catch (Throwable t) {
				failure.set(t);
			}
		});
		if (failure.get() != null) {
			throw new AssertionError(failure.get());
		}
	}

	/** Negative control for the order: a list without a selected row was never measured mid-notification. */
	@Test
	public void refillingTheModelWithoutASelectionAlwaysWorked() throws Exception {
		AtomicReference<Throwable> failure = new AtomicReference<>();
		SwingUtilities.invokeAndWait(() -> {
			try {
				DefaultListModelCivilized model = new DefaultListModelCivilized();
				CheckBoxScrollList checks = new CheckBoxScrollList();
				checks.applyListModelToEntries(model);
				model.setContents(new String[] { "APC_Cell", "APCimm_Cell", "APCtot" });
				model.setContents(new String[] { "APC_Cell", "Size_Cell" });
				JList<String> list = listIn(checks);
				for (int i = 0; i < model.getSize(); i++) {
					Component c = list.getCellRenderer().getListCellRendererComponent(list, (String) model.getElementAt(i), i, false, false);
					assertEquals(model.getElementAt(i), ((JCheckBox) c).getText());
				}
			} catch (Throwable t) {
				failure.set(t);
			}
		});
		if (failure.get() != null) {
			throw new AssertionError(failure.get());
		}
	}

	@SuppressWarnings("unchecked")
	private static JList<String> listIn(Container c) {
		for (Component child : c.getComponents()) {
			if (child instanceof JList<?> list) {
				return (JList<String>) list;
			}
			if (child instanceof Container inner) {
				JList<String> found = listIn(inner);
				if (found != null) {
					return found;
				}
			}
		}
		return null;
	}
}
