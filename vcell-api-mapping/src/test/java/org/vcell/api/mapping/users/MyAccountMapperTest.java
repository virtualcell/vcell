package org.vcell.api.mapping.users;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.users.MyAccount;
import org.vcell.api.dto.users.VCellRole;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.SpecialUser;
import org.vcell.util.document.SpecialUser.SPECIAL_CLAIM;
import org.vcell.util.document.User;

/** DB-free round-trip and wire-shape tests for {@link MyAccountMapper} (docs/api-v2-identity-events-design.md §7). */
@Tag("Fast")
public class MyAccountMapperTest {

    static final User ALICE = new User("alice", new KeyValue("1234"));
    static final ObjectMapper JSON = new ObjectMapper().registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);

    @Test
    public void everyClaimRoundTrips() {
        for (SPECIAL_CLAIM claim : SPECIAL_CLAIM.values()) {
            assertEquals(Set.of(claim), MyAccountMapper.toDomain(MyAccountMapper.toDto(Set.of(claim))), claim.name());
        }
        Set<SPECIAL_CLAIM> all = EnumSet.allOf(SPECIAL_CLAIM.class);
        assertEquals(all, MyAccountMapper.toDomain(MyAccountMapper.toDto(all)));
        assertEquals(EnumSet.allOf(VCellRole.class).size() - 1, SPECIAL_CLAIM.values().length,
                "one role per claim, plus UNKNOWN");
    }

    /** The database's old values ('special0', 'special1', 'publication') arrive as claims and map like the new ones. */
    @Test
    public void oldDatabaseValuesMapAsTheNewOnes() {
        assertEquals(List.of(VCellRole.ADMIN, VCellRole.POWER_USER, VCellRole.PUBLICATION_EDITOR),
                MyAccountMapper.toDto(List.of(SPECIAL_CLAIM.fromDatabase("publication"),
                        SPECIAL_CLAIM.fromDatabase("special1"), SPECIAL_CLAIM.fromDatabase("special0"))));
    }

    @Test
    public void rolesAreSortedAndDistinct() {
        assertEquals(List.of(VCellRole.ADMIN, VCellRole.POWER_USER, VCellRole.PUBLICATION_EDITOR, VCellRole.SUPPORT),
                MyAccountMapper.toDto(List.of(SPECIAL_CLAIM.vcellSupport, SPECIAL_CLAIM.publicationEditors,
                        SPECIAL_CLAIM.admins, SPECIAL_CLAIM.powerUsers, SPECIAL_CLAIM.admins)));
        assertEquals(List.of(), MyAccountMapper.toDto((Set<SPECIAL_CLAIM>) null));
    }

    @Test
    public void aLinkedAccount() {
        Instant linked = Instant.parse("2024-03-05T14:15:16Z");
        MyAccount account = MyAccountMapper.toDto(ALICE, linked, EnumSet.of(SPECIAL_CLAIM.powerUsers));
        assertEquals(new MyAccount(true, "1234", "alice", List.of(VCellRole.POWER_USER),
                OffsetDateTime.of(2024, 3, 5, 14, 15, 16, 0, ZoneOffset.UTC)), account);
        assertEquals(List.of(), MyAccountMapper.toDto(ALICE, null, null).roles());
        assertEquals(null, MyAccountMapper.toDto(ALICE, null, null).linkedAt());
    }

    /** Only the claims passed in count: a {@link SpecialUser} carrying claims on the object adds none. */
    @Test
    public void claimsOnTheUserObjectAreNotRead() {
        User special = new SpecialUser("alice", new KeyValue("1234"), new SPECIAL_CLAIM[]{SPECIAL_CLAIM.admins});
        assertEquals(List.of(), MyAccountMapper.toDto(special, null, Set.of()).roles());
    }

    @Test
    public void aUserWithoutAKeyIsRefused() {
        assertThrows(NullPointerException.class, () -> MyAccountMapper.toDto(new User("alice", null), null, Set.of()));
    }

    @Test
    public void wireShape() throws Exception {
        JsonNode linked = JSON.valueToTree(MyAccountMapper.toDto(ALICE, Instant.parse("2024-03-05T14:15:16Z"),
                EnumSet.of(SPECIAL_CLAIM.admins, SPECIAL_CLAIM.publicationEditors)));
        assertEquals(JSON.readTree("{\"linked\":true,\"userId\":\"1234\",\"userName\":\"alice\","
                + "\"roles\":[\"admin\",\"publication-editor\"],\"linkedAt\":\"2024-03-05T14:15:16Z\"}"), linked);
        JsonNode notLinked = JSON.valueToTree(MyAccount.notLinked());
        assertEquals(JSON.readTree("{\"linked\":false,\"roles\":[]}"), notLinked);
    }

    /** A role added after this client was built reads as UNKNOWN and is left out of the claims (style §2.2 rule 1). */
    @Test
    public void anUnknownRoleIsReadAndIgnored() throws Exception {
        MyAccount read = JSON.readValue("{\"linked\":true,\"userId\":\"1\",\"userName\":\"a\","
                + "\"roles\":[\"admin\",\"some-future-role\"]}", MyAccount.class);
        assertEquals(List.of(VCellRole.ADMIN, VCellRole.UNKNOWN), read.roles());
        assertEquals(Set.of(SPECIAL_CLAIM.admins), MyAccountMapper.toDomain(read.roles()));
        assertTrue(read.linked());
        assertFalse(JSON.readValue("{\"linked\":false,\"roles\":[]}", MyAccount.class).linked());
    }
}
