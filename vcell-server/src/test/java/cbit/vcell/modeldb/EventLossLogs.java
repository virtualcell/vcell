package cbit.vcell.modeldb;

/** Test access to the process-wide lost-event log of {@link AdminDBTopLevel} from other packages. */
public final class EventLossLogs {

	private EventLossLogs() {
	}

	/** Every event lost in this process, reported or not. */
	public static long lostTotal() {
		return AdminDBTopLevel.EVENT_LOSS_LOG.lostTotal();
	}

	/** Forgets the last report, so the next loss logs at once. */
	public static void reset() {
		AdminDBTopLevel.EVENT_LOSS_LOG.reset();
	}
}
