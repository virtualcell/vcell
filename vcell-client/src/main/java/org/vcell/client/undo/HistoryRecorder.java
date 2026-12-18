package org.vcell.client.undo;

import javax.swing.Timer;
import java.util.function.BooleanSupplier;

/**
 * Decides when to record a history step. VCell's editors change the model directly, with no single event for "an edit
 * happened", so a step is recorded once a gesture in the document window (a mouse or key release) has settled: a short
 * quiet time after the last one, and no client task still running (an edit may finish in one).
 */
public final class HistoryRecorder {
	public static final int SETTLE_MILLIS = 250;

	private final DocumentHistory documentHistory;
	private final BooleanSupplier isBusy;
	private final Timer settleTimer;

	/**
	 * @param documentHistory the history to record into
	 * @param isBusy          true while an edit may still be under way (a client task running): recording waits for it
	 */
	public HistoryRecorder(DocumentHistory documentHistory, BooleanSupplier isBusy){
		this.documentHistory = documentHistory;
		this.isBusy = isBusy;
		this.settleTimer = new Timer(SETTLE_MILLIS, actionEvent -> this.settled());
		this.settleTimer.setRepeats(false);
	}

	/** A mouse or key gesture ended in the document's window: record once things settle. */
	public void gestureEnded(){
		this.settleTimer.restart();
	}

	/** Records now any edit not yet recorded, as before an undo or a save. */
	public void recordNow(){
		this.settleTimer.stop();
		this.documentHistory.record();
	}

	public void stop(){
		this.settleTimer.stop();
	}

	private void settled(){
		if (this.isBusy.getAsBoolean()) {
			this.settleTimer.restart();
			return;
		}
		this.documentHistory.record();
	}
}
