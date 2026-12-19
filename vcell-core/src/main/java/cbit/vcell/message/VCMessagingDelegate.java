package cbit.vcell.message;

public interface VCMessagingDelegate {
	public void onMessageReceived(VCMessage vcMessage, VCDestination vcDestination);
	public void onException(Exception e);
	public void onTraceEvent(String string);
	public void onMessageSent(VCMessage message, VCDestination desintation);
}