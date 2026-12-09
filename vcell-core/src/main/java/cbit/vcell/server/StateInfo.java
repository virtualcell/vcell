package cbit.vcell.server;

import java.io.Serializable;

public abstract class StateInfo implements Serializable {
	private static final long serialVersionUID = -737234064860988711L;
	public abstract String getShortDesc();
}