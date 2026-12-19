package cbit.vcell.message;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public class SimpleMessagingDelegate implements VCMessagingDelegate {
	private final static Logger lg = LogManager.getLogger(SimpleMessagingDelegate.class);

	@Override
	public void onMessageReceived(VCMessage vcMessage, VCDestination vcDestination) {
		System.out.println("message received on "+vcDestination.getName()+", message="+vcMessage.show());
	}

	@Override
	public void onException(Exception e) {
		lg.error(e.getMessage(), e);
	}

	@Override
	public void onTraceEvent(String string) {
		System.out.println("trace: "+string);
	}

	@Override
	public void onMessageSent(VCMessage message, VCDestination destination) {
		System.out.println("message sent on "+destination.getName()+", message: "+message.show());
	}

}
