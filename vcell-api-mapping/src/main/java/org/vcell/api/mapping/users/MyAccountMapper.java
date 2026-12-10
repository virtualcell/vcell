package org.vcell.api.mapping.users;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import org.vcell.api.dto.users.MyAccount;
import org.vcell.api.dto.users.VCellRole;
import org.vcell.util.document.SpecialUser.SPECIAL_CLAIM;
import org.vcell.util.document.User;

/**
 * Maps the signed-in user's account between the {@code /api/v2} wire type ({@link MyAccount}) and the domain (the
 * linked {@link User} and its {@code vc_specialusers} claims). The only code that knows {@link SPECIAL_CLAIM}'s names
 * on the wire (docs/api-v2-identity-events-design.md §3). The server and the desktop use the same methods
 * (docs/api-style-guide.md §2.1 rule 3).
 */
public final class MyAccountMapper {

    private MyAccountMapper() {
    }

    /**
     * Domain to wire, for a linked login.
     *
     * @param user     the linked VCell user (name and key)
     * @param linkedAt when the login was linked; null if not known
     * @param claims   the user's claims; null is none
     */
    public static MyAccount toDto(User user, Instant linkedAt, Collection<SPECIAL_CLAIM> claims) {
        Objects.requireNonNull(user, "user");
        Objects.requireNonNull(user.getID(), "a linked user has a key");
        return new MyAccount(true, user.getID().toString(), user.getName(), toDto(claims),
                linkedAt == null ? null : linkedAt.atOffset(ZoneOffset.UTC));
    }

    /** Claims to roles, sorted in {@link VCellRole}'s order. */
    public static List<VCellRole> toDto(Collection<SPECIAL_CLAIM> claims) {
        if (claims == null) {
            return List.of();
        }
        return claims.stream().map(MyAccountMapper::toDto).distinct().sorted().toList();
    }

    public static VCellRole toDto(SPECIAL_CLAIM claim) {
        return switch (Objects.requireNonNull(claim, "claim")) {
            case admins -> VCellRole.ADMIN;
            case powerUsers -> VCellRole.POWER_USER;
            case publicationEditors -> VCellRole.PUBLICATION_EDITOR;
            case vcellSupport -> VCellRole.SUPPORT;
        };
    }

    /** Wire to domain: the claims a client read; {@link VCellRole#UNKNOWN} (a role this client does not know) is left out. */
    public static Set<SPECIAL_CLAIM> toDomain(Collection<VCellRole> roles) {
        EnumSet<SPECIAL_CLAIM> claims = EnumSet.noneOf(SPECIAL_CLAIM.class);
        if (roles != null) {
            for (VCellRole role : roles) {
                switch (role) {
                    case ADMIN -> claims.add(SPECIAL_CLAIM.admins);
                    case POWER_USER -> claims.add(SPECIAL_CLAIM.powerUsers);
                    case PUBLICATION_EDITOR -> claims.add(SPECIAL_CLAIM.publicationEditors);
                    case SUPPORT -> claims.add(SPECIAL_CLAIM.vcellSupport);
                    case UNKNOWN -> { }
                }
            }
        }
        return claims;
    }
}
