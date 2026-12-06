package cbit.vcell.clientdb;

import org.vcell.util.DataAccessException;

public class ServerRejectedSaveException extends DataAccessException {
	private static final long serialVersionUID = -1922122673155199426L;
	public ServerRejectedSaveException(String message) {
		super(message);
	}
}
