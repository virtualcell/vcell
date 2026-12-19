package cbit.vcell.message;

import java.io.Serializable;


public interface VCMessageSession extends AutoCloseable {
	public void sendQueueMessage(VCellQueue queue, VCMessage message, Boolean persistent, Long clientTimeoutMS) throws VCMessagingException;
	
	public void sendTopicMessage(VCellTopic topic, VCMessage message) throws VCMessagingException;
	
	void rollback();

	void commit();

	public abstract VCMessage createTextMessage(String text);

	public abstract VCMessage createMessage();

	public abstract VCMessage createObjectMessage(Serializable object);
	
	public abstract VCMessagingDelegate getDelegate();

	public abstract void close();
}