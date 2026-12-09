package cbit.vcell.server;

public class WaitingStateInfo extends StateInfo {
	private static final long serialVersionUID = -1803025038353156805L;
	public final int myQueueOrdinal;
	public final int globalQueueOrdinal;
	public WaitingStateInfo(int myQueueOrdinal, int globalQueueOrdinal){
		this.myQueueOrdinal = myQueueOrdinal;
		this.globalQueueOrdinal = globalQueueOrdinal;
	}
	@Override
	public String getShortDesc() {
		return "waiting: myOrdinal="+myQueueOrdinal+",globalOrdinal="+globalQueueOrdinal;
	}
	
}