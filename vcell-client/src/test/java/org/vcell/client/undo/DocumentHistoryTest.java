package org.vcell.client.undo;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

@Tag("Fast")
public class DocumentHistoryTest {

	/** A document that is just its text; restores at once unless told to wait. */
	private static final class TextDocumentHost implements HistoryHost {
		private String text;
		private SidecarState sidecarState = SidecarState.EMPTY;
		private boolean restoreLater = false;
		private Runnable pendingRestore = null;
		private int restoreCount = 0;
		private java.util.function.BinaryOperator<String> editDescriber = (beforeVcml, afterVcml) -> null;

		private TextDocumentHost(String text){
			this.text = text;
		}

		@Override
		public String captureVcml(){
			return this.text;
		}

		@Override
		public String describeEdit(String beforeVcml, String afterVcml){
			return this.editDescriber.apply(beforeVcml, afterVcml);
		}

		@Override
		public SidecarState captureSidecar(){
			return this.sidecarState;
		}

		@Override
		public void restore(String vcml, SidecarState restoredSidecar, Consumer<Boolean> whenDone){
			Runnable restore = () -> {
				this.text = vcml;
				this.sidecarState = restoredSidecar;
				this.restoreCount++;
				whenDone.accept(true);
			};
			if (!this.restoreLater) {
				restore.run();
				return;
			}
			this.pendingRestore = restore;
		}
	}

	private TextDocumentHost textDocumentHost;
	private DocumentHistory documentHistory;

	@BeforeEach
	public void setUp(){
		this.textDocumentHost = new TextDocumentHost("<doc>A</doc>");
		this.documentHistory = new DocumentHistory(this.textDocumentHost, new HistoryBudget(HistoryBudget.DEFAULT_BYTE_LIMIT), 100);
		this.documentHistory.reset();
	}

	private void edit(String text){
		this.textDocumentHost.text = text;
		this.documentHistory.record();
	}

	@Test
	public void freshHistoryHasNothingToUndoOrRedo(){
		Assertions.assertFalse(this.documentHistory.canUndo());
		Assertions.assertFalse(this.documentHistory.canRedo());
		Assertions.assertEquals(1, this.documentHistory.stepCount());
	}

	@Test
	public void undoAndRedoWalkTheSteps(){
		this.edit("<doc>B</doc>");
		this.edit("<doc>C</doc>");

		this.documentHistory.undo();
		Assertions.assertEquals("<doc>B</doc>", this.textDocumentHost.text);
		this.documentHistory.undo();
		Assertions.assertEquals("<doc>A</doc>", this.textDocumentHost.text);
		Assertions.assertFalse(this.documentHistory.canUndo());

		this.documentHistory.redo();
		this.documentHistory.redo();
		Assertions.assertEquals("<doc>C</doc>", this.textDocumentHost.text);
		Assertions.assertFalse(this.documentHistory.canRedo());
	}

	@Test
	public void aRestoreGoesToTheStepsPlaceButTheFirstStepStaysPut(){
		this.textDocumentHost.sidecarState = new SidecarState(Map.of("sim", true), List.of("opened here"));
		this.documentHistory.reset();
		this.textDocumentHost.sidecarState = new SidecarState(Map.of(), List.of("reactions"));
		this.edit("<doc>B</doc>");
		this.textDocumentHost.sidecarState = new SidecarState(Map.of(), List.of("species"));
		this.edit("<doc>C</doc>");

		this.documentHistory.undo();
		Assertions.assertEquals(List.of("reactions"), this.textDocumentHost.sidecarState.treeSelectionKeys(), "where the next undo takes an edit back");
		this.documentHistory.undo();
		Assertions.assertEquals(List.of(), this.textDocumentHost.sidecarState.treeSelectionKeys(), "nothing more to undo: no place to go to");
		Assertions.assertEquals(Map.of("sim", true), this.textDocumentHost.sidecarState.simulationDirtyFlags());
		this.documentHistory.redo();
		Assertions.assertEquals(List.of("reactions"), this.textDocumentHost.sidecarState.treeSelectionKeys());
	}

	@Test
	public void unchangedDocumentRecordsNothing(){
		Assertions.assertFalse(this.documentHistory.record());
		this.edit("<doc>B</doc>");
		Assertions.assertFalse(this.documentHistory.record());
		Assertions.assertEquals(2, this.documentHistory.stepCount());
	}

	@Test
	public void newEditDropsRedoSteps(){
		this.edit("<doc>B</doc>");
		this.documentHistory.undo();
		Assertions.assertTrue(this.documentHistory.canRedo());

		this.edit("<doc>D</doc>");
		Assertions.assertFalse(this.documentHistory.canRedo());
		this.documentHistory.undo();
		Assertions.assertEquals("<doc>A</doc>", this.textDocumentHost.text);
	}

	@Test
	public void undoRecordsAnEditNotYetRecordedFirst(){
		this.textDocumentHost.text = "<doc>B</doc>"; // edited, but the gesture has not settled yet
		this.documentHistory.undo();
		Assertions.assertFalse(this.documentHistory.canUndo(), "nothing was recorded before, so there was nothing to undo");
		Assertions.assertEquals("<doc>B</doc>", this.textDocumentHost.text);

		this.edit("<doc>C</doc>");
		this.textDocumentHost.text = "<doc>D</doc>";
		this.documentHistory.undo();
		Assertions.assertEquals("<doc>C</doc>", this.textDocumentHost.text, "undo takes back the unrecorded edit");
		this.documentHistory.redo();
		Assertions.assertEquals("<doc>D</doc>", this.textDocumentHost.text);
	}

	@Test
	public void labelsNameTheStepToUndoAndRedo(){
		this.documentHistory.labelNextStep("Delete Reaction");
		this.edit("<doc>B</doc>");
		this.edit("<doc>C</doc>");
		Assertions.assertNull(this.documentHistory.undoLabel());

		this.documentHistory.undo();
		Assertions.assertEquals("Delete Reaction", this.documentHistory.undoLabel());
		Assertions.assertNull(this.documentHistory.redoLabel());
		this.documentHistory.undo();
		Assertions.assertEquals("Delete Reaction", this.documentHistory.redoLabel());
	}

	@Test
	public void hostDescribesStepsUnlessLabelled(){
		this.textDocumentHost.editDescriber = (beforeVcml, afterVcml) -> beforeVcml + " to " + afterVcml;
		this.edit("<doc>B</doc>");
		this.documentHistory.labelNextStep("Paste");
		this.edit("<doc>C</doc>");

		Assertions.assertEquals("Paste", this.documentHistory.undoLabel());
		this.documentHistory.undo();
		Assertions.assertEquals("<doc>A</doc> to <doc>B</doc>", this.documentHistory.undoLabel());
	}

	@Test
	public void editsSinceResetFollowTheDocumentNotTheSteps(){
		Assertions.assertFalse(this.documentHistory.hasEditsSinceReset());
		this.edit("<doc>B</doc>");
		Assertions.assertTrue(this.documentHistory.hasEditsSinceReset());
		Assertions.assertEquals("<doc>B</doc>", this.documentHistory.currentVcml());

		this.documentHistory.undo();
		Assertions.assertFalse(this.documentHistory.hasEditsSinceReset(), "back where it started");

		this.edit("<doc>C</doc>");
		this.documentHistory.reset();
		Assertions.assertFalse(this.documentHistory.hasEditsSinceReset(), "a save starts over");
	}

	@Test
	public void droppedStepsAreHandedToTheOverflowListener(){
		DocumentHistory shortHistory = new DocumentHistory(this.textDocumentHost, new HistoryBudget(Long.MAX_VALUE), 2);
		List<String> overflowed = new ArrayList<>();
		shortHistory.setOverflowListener((label, vcml) -> overflowed.add(vcml.get()));
		shortHistory.reset();
		this.textDocumentHost.text = "<doc>B</doc>";
		shortHistory.record();
		Assertions.assertTrue(overflowed.isEmpty());
		this.textDocumentHost.text = "<doc>C</doc>";
		shortHistory.record();
		Assertions.assertEquals(List.of("<doc>A</doc>"), overflowed);
	}

	@Test
	public void suspendedHistoryRecordsNothing(){
		this.documentHistory.suspend();
		this.edit("<doc>B</doc>");
		Assertions.assertEquals(1, this.documentHistory.stepCount());
		this.documentHistory.resume();
		Assertions.assertTrue(this.documentHistory.record());
	}

	@Test
	public void resetStartsOver(){
		this.edit("<doc>B</doc>");
		this.textDocumentHost.text = "<doc>saved</doc>";
		this.documentHistory.reset();
		Assertions.assertFalse(this.documentHistory.canUndo());
		Assertions.assertEquals(1, this.documentHistory.stepCount());
	}

	@Test
	public void sidecarComesBackWithItsStep(){
		SidecarState atA = new SidecarState(Map.of("app\u0000sim", true), List.of("folder:SIMULATIONS_NODE"));
		this.textDocumentHost.sidecarState = atA;
		this.edit("<doc>A2</doc>");
		this.textDocumentHost.sidecarState = SidecarState.EMPTY;
		this.edit("<doc>B</doc>");

		this.documentHistory.undo();
		Assertions.assertEquals(atA, this.textDocumentHost.sidecarState);
	}

	@Test
	public void nothingIsRecordedOrUndoneWhileRestoring(){
		this.edit("<doc>B</doc>");
		this.textDocumentHost.restoreLater = true;
		this.documentHistory.undo();
		Assertions.assertTrue(this.documentHistory.isRestoring());
		Assertions.assertFalse(this.documentHistory.canUndo());
		Assertions.assertFalse(this.documentHistory.canRedo());
		Assertions.assertFalse(this.documentHistory.record());

		this.textDocumentHost.pendingRestore.run();
		Assertions.assertFalse(this.documentHistory.isRestoring());
		Assertions.assertEquals("<doc>A</doc>", this.textDocumentHost.text);
		Assertions.assertTrue(this.documentHistory.canRedo());
	}

	@Test
	public void restoredDocumentSerializingDifferentlyIsNotAnEdit(){
		this.edit("<doc>B</doc>");
		this.textDocumentHost.restoreLater = true;
		this.documentHistory.undo();
		this.textDocumentHost.pendingRestore.run();
		// as if reading the snapshot back normalized it
		this.textDocumentHost.text = "<doc>A</doc>";
		Assertions.assertFalse(this.documentHistory.record());
		Assertions.assertTrue(this.documentHistory.canRedo());
	}

	@Test
	public void stepLimitDropsTheOldestSteps(){
		DocumentHistory limitedHistory = new DocumentHistory(this.textDocumentHost, new HistoryBudget(HistoryBudget.DEFAULT_BYTE_LIMIT), 3);
		limitedHistory.reset();
		for (String letter : List.of("B", "C", "D", "E")) {
			this.textDocumentHost.text = "<doc>" + letter + "</doc>";
			limitedHistory.record();
		}
		Assertions.assertEquals(3, limitedHistory.stepCount());
		limitedHistory.undo();
		limitedHistory.undo();
		Assertions.assertEquals("<doc>C</doc>", this.textDocumentHost.text);
		Assertions.assertFalse(limitedHistory.canUndo());
	}

	@Test
	public void byteBudgetDropsTheOldestStepsButKeepsTheCurrentOne(){
		HistoryBudget tinyBudget = new HistoryBudget(1);
		DocumentHistory budgetedHistory = new DocumentHistory(this.textDocumentHost, tinyBudget, 100);
		budgetedHistory.reset();
		this.textDocumentHost.text = "<doc>B</doc>";
		budgetedHistory.record();
		Assertions.assertEquals(1, budgetedHistory.stepCount());
		Assertions.assertFalse(budgetedHistory.canUndo());
	}

	@Test
	public void changeListenersHearRecordsAndRestores(){
		int[] changeCount = {0};
		this.documentHistory.addChangeListener(() -> changeCount[0]++);
		this.edit("<doc>B</doc>");
		Assertions.assertEquals(1, changeCount[0]);
		this.documentHistory.undo();
		Assertions.assertEquals(3, changeCount[0], "restore start and restore end");
	}

	@Test
	public void imagesAreStoredOnceAcrossSteps(){
		String image = "<ImageData X=\"4\" Y=\"4\" Z=\"1\" CompressedSize=\"8\">0123456789ABCDEF</ImageData>";
		this.textDocumentHost.text = "<doc>A" + image + image + "</doc>";
		this.documentHistory.reset();
		for (String letter : List.of("B", "C", "D")) {
			this.edit("<doc>" + letter + image + image + "</doc>");
		}

		Assertions.assertEquals(1, this.documentHistory.imageCount());
		this.documentHistory.undo();
		Assertions.assertEquals("<doc>C" + image + image + "</doc>", this.textDocumentHost.text);
		this.documentHistory.reset();
		Assertions.assertEquals(1, this.documentHistory.imageCount(), "the document as it is now still has its image");
	}
}
