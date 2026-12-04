package cbit.vcell.server;

public class RunningStateInfo extends StateInfo {
	public final double progress;
	public final double timepoint;
	// estimated total duration of the job in seconds, not remaining time! null = unknown
	// only langevin sends it: the watchdog for a batch, the solver itself (1.4.18+) for a single run
	public final Integer estimatedDurationSec;
	public RunningStateInfo(double progress, double timepoint){
		this(progress, timepoint, null);
	}
	public RunningStateInfo(double progress, double timepoint, Integer estimatedDurationSec){
		this.progress = progress;
		this.timepoint = timepoint;
		this.estimatedDurationSec = estimatedDurationSec;
	}
	@Override
	public String getShortDesc() {
		return "running: progress="+progress;
	}
	
}