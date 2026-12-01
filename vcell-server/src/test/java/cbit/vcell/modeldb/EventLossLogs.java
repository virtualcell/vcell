package cbit.vcell.modeldb;

/** Test access to the process-wide lost-event log of {@link AdminDBTopLevel} from other packages. */
public final class EventLossLogs {

	private EventLossLogs() {
	}

	/** Forgets the last report, so the next loss logs at once. */
	public static void reset() {
		AdminDBTopLevel.EVENT_LOSS_LOG.reset();
	}
}
