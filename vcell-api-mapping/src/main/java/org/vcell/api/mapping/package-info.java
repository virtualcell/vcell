/**
 * Mappers between {@code org.vcell.api.dto} records and VCell domain objects
 * (docs/api-style-guide.md §2.1).
 *
 * <p>The server maps domain to DTO and the desktop maps DTO to domain with the same classes, so
 * the two directions cannot drift. Every mapper has a DB-free round-trip test in this module
 * (§2.1 rule 4, §3.1.5). Where a DTO and a domain class share a simple name, one of them is
 * written fully qualified.
 */
package org.vcell.api.mapping;
