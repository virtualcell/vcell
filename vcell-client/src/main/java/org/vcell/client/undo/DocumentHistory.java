package org.vcell.client.undo;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

/**
 * The undo/redo history of one open document. Each step is a snapshot of the whole document taken after an edit
 * (see <code>record</code>); undo and redo put an earlier or later snapshot back through the <code>HistoryHost</code>.
 * <br/>
 * The history starts at the document as opened (<code>reset</code>), and starts over whenever the document is replaced
 * from outside, as after a save or Revert. All methods are called on the Swing event thread.
 */
public class DocumentHistory {
	private static final Logger lg = LogManager.getLogger(DocumentHistory.class);
	public static final int DEFAULT_STEP_LIMIT = 100;

	private final HistoryHost historyHost;
	private final HistoryBudget historyBudget;
	private final ImagePool imagePool = new ImagePool();
	private final List<HistoryState> states = new ArrayList<>();
	private final List<Runnable> changeListeners = new CopyOnWriteArrayList<>();
	private final int stepLimit;
	private int currentIndex = -1;      // the state the document is at; -1 before the first reset
	private String currentVcml = null;  // the document's VCML at the current state, as it serializes now
	private String nextStepLabel = null;
	private int suspendCount = 0;
	private boolean restoring = false;
	private long statesByteSize = 0;
	private int resetVcmlHash = 0;      // the document as the history last started over, to tell whether it was edited since
	private int resetVcmlLength = -1;
	private BiConsumer<String, Supplier<String>> overflowListener = (label, vcml) -> {};

	public DocumentHistory(HistoryHost historyHost){
		this(historyHost, HistoryBudget.SHARED, DEFAULT_STEP_LIMIT);
	}

	public DocumentHistory(HistoryHost historyHost, HistoryBudget historyBudget, int stepLimit){
		this.historyHost = historyHost;
		this.historyBudget = historyBudget;
		this.stepLimit = Math.max(2, stepLimit);
		historyBudget.register(this);
	}

	/**
	 * Starts the history over at the document as it is now: no undo, no redo. Called when a document is opened or
	 * replaced from outside (save, Revert to Saved, merge).
	 */
	public void reset(){
		this.dropAllStates();
		this.nextStepLabel = null;
		String vcml = this.historyHost.captureVcml();
		if (null == vcml) {
			this.fireChanged();
			return;
		}
		this.appendState(vcml, null);
		this.resetVcmlHash = vcml.hashCode();
		this.resetVcmlLength = vcml.length();
		this.fireChanged();
	}

	/** @return whether the document, as last recorded, differs from what it was when the history last started over */
	public boolean hasEditsSinceReset(){
		if (null == this.currentVcml) return false;
		return this.currentVcml.length() != this.resetVcmlLength || this.currentVcml.hashCode() != this.resetVcmlHash;
	}

	/** @return the document's VCML as last recorded, or null before the history starts */
	public String currentVcml(){
		return this.currentVcml;
	}

	/**
	 * @param overflowListener told when the oldest step is dropped to keep within the step limit or memory budget, with
	 *                         that step's label and a supplier of its VCML, which works only during the call
	 */
	public void setOverflowListener(BiConsumer<String, Supplier<String>> overflowListener){
		this.overflowListener = null != overflowListener ? overflowListener : (label, vcml) -> {};
	}

	/**
	 * Records the document as a new step if it changed since the current step. Called once an edit gesture has settled;
	 * an unchanged document records nothing, so calling it too often is harmless. Drops any redo steps.
	 * @return whether a step was recorded
	 */
	public boolean record(){
		if (this.restoring || this.suspendCount > 0) return false;
		if (this.currentIndex < 0) {
			this.reset();
			return false;
		}
		String vcml = this.historyHost.captureVcml();
		if (null == vcml || vcml.equals(this.currentVcml)) return false;
		String label = null != this.nextStepLabel ? this.nextStepLabel : this.historyHost.describeEdit(this.currentVcml, vcml);
		this.dropRedoStates();
		this.appendState(vcml, label);
		this.nextStepLabel = null;
		this.trimToLimits();
		this.fireChanged();
		return true;
	}

	/**
	 * Names the edit about to happen, for the Edit menu ("Undo Delete Reaction"); the next recorded step takes it in place
	 * of the name the host would give it.
	 * @param label what the edit does, in the user's words
	 */
	public void labelNextStep(String label){
		this.nextStepLabel = label;
	}

	/** Puts the document back to the step before the current one, recording any edit not yet recorded first. */
	public void undo(){
		if (!this.canUndo()) return;
		this.record();
		this.restoreTo(this.currentIndex - 1);
	}

	/** Puts the document forward to the step after the current one. */
	public void redo(){
		if (!this.canRedo()) return;
		if (this.record()) return; // an edit not yet recorded: it dropped the redo steps
		this.restoreTo(this.currentIndex + 1);
	}

	public boolean canUndo(){
		return !this.restoring && this.currentIndex > 0;
	}

	public boolean canRedo(){
		return !this.restoring && this.currentIndex >= 0 && this.currentIndex < this.states.size() - 1;
	}

	/** @return the label of the edit Undo would take back, or null if it has none (or there is nothing to undo) */
	public String undoLabel(){
		if (this.currentIndex <= 0) return null;
		return this.states.get(this.currentIndex).label();
	}

	/** @return the label of the edit Redo would do again, or null if it has none (or there is nothing to redo) */
	public String redoLabel(){
		if (!this.canRedo()) return null;
		return this.states.get(this.currentIndex + 1).label();
	}

	/** Stops recording until the matching <code>resume</code>, while the document is changed in ways that are not edits. */
	public void suspend(){
		this.suspendCount++;
	}

	public void resume(){
		this.suspendCount = Math.max(0, this.suspendCount - 1);
	}

	public boolean isRestoring(){
		return this.restoring;
	}

	/** Lets the history go: called when its document window closes. */
	public void dispose(){
		this.dropAllStates();
		this.changeListeners.clear();
		this.historyBudget.unregister(this);
	}

	/** @param changeListener told whenever undo/redo availability or labels may have changed */
	public void addChangeListener(Runnable changeListener){
		this.changeListeners.add(changeListener);
	}

	public void removeChangeListener(Runnable changeListener){
		this.changeListeners.remove(changeListener);
	}

	/** @return the bytes this history holds: its steps and its images */
	public long byteSize(){
		return this.statesByteSize + this.imagePool.byteSize();
	}

	/** @return how many steps the history holds, the current one included */
	public int stepCount(){
		return this.states.size();
	}

	/** @return how many distinct images the history holds */
	int imageCount(){
		return this.imagePool.imageCount();
	}

	private void restoreTo(int targetIndex){
		HistoryState targetState = this.states.get(targetIndex);
		String vcml;
		try {
			vcml = targetState.vcml(this.imagePool);
		} catch (RuntimeException unreadable) {
			lg.error("could not read history step " + targetIndex, unreadable);
			return;
		}
		this.restoring = true;
		this.fireChanged();
		// a step's place is where its edit was made, which the next undo takes back; the first step has no edit to show
		SidecarState sidecarState = 0 == targetIndex ? targetState.sidecarState().withoutPlace() : targetState.sidecarState();
		this.historyHost.restore(vcml, sidecarState, restored -> this.finishRestore(targetIndex, restored));
	}

	private void finishRestore(int targetIndex, boolean restored){
		this.restoring = false;
		if (restored) this.moveToRestored(targetIndex);
		this.fireChanged();
	}

	private void moveToRestored(int targetIndex){
		this.currentIndex = targetIndex;
		// the restored document may serialize a little differently from the snapshot; compare later edits with that
		String vcml = this.historyHost.captureVcml();
		if (null == vcml) return;
		this.currentVcml = vcml;
	}

	private void appendState(String vcml, String label){
		HistoryState historyState = HistoryState.capture(vcml, this.historyHost.captureSidecar(), label, this.imagePool);
		this.states.add(historyState);
		this.statesByteSize += historyState.byteSize();
		this.currentIndex = this.states.size() - 1;
		this.currentVcml = vcml;
	}

	// drops the oldest steps while over the step limit or the shared budget, always keeping the current one
	private void trimToLimits(){
		while (this.currentIndex > 0 && this.isOverLimits()) {
			HistoryState oldestState = this.states.remove(0);
			this.tellOverflow(oldestState);
			this.forget(oldestState);
			this.currentIndex--;
		}
	}

	private boolean isOverLimits(){
		if (this.states.size() > this.stepLimit) return true;
		return this.historyBudget.isOverLimit();
	}

	private void tellOverflow(HistoryState droppedState){
		try {
			this.overflowListener.accept(droppedState.label(), () -> droppedState.vcml(this.imagePool));
		} catch (RuntimeException listenerFailed) {
			lg.warn("an overflow listener failed", listenerFailed);
		}
	}

	private void dropRedoStates(){
		while (this.states.size() - 1 > this.currentIndex) this.forget(this.states.remove(this.states.size() - 1));
	}

	private void dropAllStates(){
		this.states.clear();
		this.imagePool.clear();
		this.statesByteSize = 0;
		this.currentIndex = -1;
		this.currentVcml = null;
		this.resetVcmlHash = 0;
		this.resetVcmlLength = -1;
	}

	private void forget(HistoryState historyState){
		historyState.releaseImages(this.imagePool);
		this.statesByteSize -= historyState.byteSize();
	}

	private void fireChanged(){
		for (Runnable changeListener : this.changeListeners) changeListener.run();
	}
}
