package cbit.vcell.message.server;

import cbit.vcell.message.VCDestination;
import cbit.vcell.message.VCMessage;
import cbit.vcell.message.VCMessagingDelegate;
import cbit.vcell.mongodb.VCMongoMessage;

public class ServerMessagingDelegate implements VCMessagingDelegate {

	@Override
	public void onMessageReceived(VCMessage vcMessage, VCDestination vcDestination) {
		VCMongoMessage.sendJmsMessageReceived(vcMessage, vcDestination);
	}

	@Override
	public void onException(Exception e) {
		VCMongoMessage.sendException(e);
	}

	@Override
	public void onTraceEvent(String string) {
		VCMongoMessage.sendTrace(string);
	}

	@Override
	public void onMessageSent(VCMessage message, VCDestination destination) {
		VCMongoMessage.sendJmsMessageSent(message, destination);
	}

}
