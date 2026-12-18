package org.vcell.client.undo;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * The memory all open documents' histories may use together. A history over budget gives up its own oldest steps.
 */
public final class HistoryBudget {
	public static final long DEFAULT_BYTE_LIMIT = 64L * 1024 * 1024;

	/** The budget the client's document windows share. */
	public static final HistoryBudget SHARED = new HistoryBudget(DEFAULT_BYTE_LIMIT);

	private final long byteLimit;
	private final Set<DocumentHistory> histories = Collections.newSetFromMap(new WeakHashMap<>());

	public HistoryBudget(long byteLimit){
		this.byteLimit = byteLimit;
	}

	void register(DocumentHistory documentHistory){
		this.histories.add(documentHistory);
	}

	void unregister(DocumentHistory documentHistory){
		this.histories.remove(documentHistory);
	}

	/** @return whether the registered histories together hold more than the limit */
	boolean isOverLimit(){
		return this.totalBytes() > this.byteLimit;
	}

	long totalBytes(){
		long totalBytes = 0;
		for (DocumentHistory documentHistory : this.histories) totalBytes += documentHistory.byteSize();
		return totalBytes;
	}

	long byteLimit(){
		return this.byteLimit;
	}
}
