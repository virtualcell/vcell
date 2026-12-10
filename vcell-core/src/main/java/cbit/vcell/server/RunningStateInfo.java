package cbit.vcell.server;

public class RunningStateInfo extends StateInfo {
	// the value the class computed before estimatedDurationSec (#2451, 8.3.7.14) changed it: desktops up to 8.3.7.13 have it,
	// and an added field is compatible both ways (docs/rpc-wire-compatibility.md)
	private static final long serialVersionUID = 2536080454675987159L;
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