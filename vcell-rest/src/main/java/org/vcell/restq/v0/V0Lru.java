package org.vcell.restq.v0;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A small least-recently-used cache for the simulation and application rows the v0 BioModel lists attach (#2658).
 * vcell-api kept them in unbounded maps for the life of the pod; the v0 routes are public and crawled, so this keeps
 * at most {@code capacity} entries.
 */
final class V0Lru<K, V> {

	private final Map<K, V> map;

	V0Lru(int capacity) {
		this.map = new LinkedHashMap<>(16, 0.75f, true) {
			@Override
			protected boolean removeEldestEntry(Map.Entry<K, V> eldest) {
				return size() > capacity;
			}
		};
	}

	synchronized V get(K key) {
		return map.get(key);
	}

	synchronized void put(K key, V value) {
		map.put(key, value);
	}

	synchronized int size() {
		return map.size();
	}
}
