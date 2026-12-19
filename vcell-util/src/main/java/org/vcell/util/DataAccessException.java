/*
 * Copyright (C) 1999-2011 University of Connecticut Health Center
 *
 * Licensed under the MIT License (the "License").
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at:
 *
 *  http://www.opensource.org/licenses/mit-license.php
 */

package org.vcell.util;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * This type was created in VisualAge.
 */
@SuppressWarnings("serial")
public class DataAccessException extends Exception {
	private static final long serialVersionUID = 7427321700587355011L;
/**
 * DataAccessException constructor comment.
 */
public DataAccessException() {
	super();
	createNotify( );
}
/**
 * DataAccessException constructor comment.
 * @param s java.lang.String
 */
public DataAccessException(String s) {
	super(s);
	createNotify( );
}

public DataAccessException(String message,Throwable cause) {
	super(message,cause);
	createNotify( );
}

public DataAccessException(Throwable cause) {
	super(cause);
	createNotify( );
}

public interface Listener {
	/**
	 * {@link DataAccessException} created
	 */
	public void created(DataAccessException dae);
}

/**
 * listeners, each at most once (by identity). Copy-on-write: every constructor iterates them, on any thread, while
 * listeners come and go; the set it held before raised ConcurrentModificationException then.
 */
private static final List<Listener> listeners = new CopyOnWriteArrayList<>();

/**
 * add listener
 * @param lstnr
 */
public static synchronized void addListener(Listener lstnr) {
	if (listeners.stream().noneMatch(l -> l == lstnr)) {
		listeners.add(lstnr);
	}
}

public static synchronized void removeListener(Listener lstnr) {
	listeners.removeIf(l -> l == lstnr);
}

private void createNotify( )  {
	for (Listener lstnr : listeners) {
		lstnr.created(this);
	}
}

}
