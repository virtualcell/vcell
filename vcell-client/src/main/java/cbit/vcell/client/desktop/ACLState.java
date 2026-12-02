package cbit.vcell.client.desktop;

import cbit.vcell.server.DocumentAccessSetting;
import com.google.common.collect.ImmutableList;
import org.vcell.util.document.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

// ACL State class
public class ACLState {
    private final ACLType aclType;
    private final ImmutableList<String> aclList;

    public static final ACLState PRIVATE_TYPE = new ACLState(ACLType.PRIVATE);
    public static final ACLState PUBLIC_TYPE = new ACLState(ACLType.PUBLIC);
    static final ACLState EMPTY_ACL = new ACLState(ACLType.ACL);

    private ACLState(ACLType aclType) {
        this.aclType = aclType;
        this.aclList = ImmutableList.copyOf(new String[0]);
    }

    // annotate argument as not expecting null

    public ACLState addUserToACL(String user) {
        if (user == null) {
            throw new IllegalArgumentException("User cannot be null");
        }
        if (user.isEmpty()) {
            throw new IllegalArgumentException("User cannot be empty");
        }
        if (aclList.contains(user)) {
            System.err.println("User already in ACL");
            return this;
        }
        ArrayList<String> argList = new ArrayList<>(aclList);
        argList.add(user);
        return new ACLState(argList);
    }

    public ACLState removeUserFromACL(String user) {
        if (user == null) {
            throw new IllegalArgumentException("User cannot be null");
        }
        if (user.isEmpty()) {
            throw new IllegalArgumentException("User cannot be empty");
        }
        if (!aclList.contains(user)) {
            System.err.println("User not already in ACL");
            return this;
        }
        ArrayList<String> argList = new ArrayList<>(aclList);
        argList.remove(user);
        return new ACLState(argList);
    }

    ACLState(List<String> argACLList) {
        if (argACLList.isEmpty()) {
            this.aclType = ACLType.PRIVATE;
            this.aclList = ImmutableList.copyOf(new String[0]);
        } else {
            this.aclType = ACLType.ACL;
            assert argACLList != null;
            aclList = ImmutableList.copyOf(argACLList);
        }
    }

    public static ACLState fromGroupAccess(GroupAccess argGroupAccess) {
        if (argGroupAccess instanceof GroupAccessNone) {
            return PRIVATE_TYPE;
        } else if (argGroupAccess instanceof GroupAccessAll) {
            return PUBLIC_TYPE;
        } else if (argGroupAccess instanceof GroupAccessSome groupAccessSome) {
            User[] normalUsers = groupAccessSome.getNormalGroupMembers();
            User[] hiddenUsers = groupAccessSome.getHiddenGroupMembers();
            ArrayList<String> aclList = new ArrayList<>();
            if (normalUsers != null) {
                Arrays.stream(normalUsers).forEach(user -> aclList.add(user.getName()));
            }
            if (hiddenUsers != null) {
                Arrays.stream(hiddenUsers).forEach(user -> aclList.add(user.getName()));
            }
            assert !aclList.isEmpty() : "GroupAccessSome should have at least one user";
            return new ACLState(aclList);
        } else {
            throw new IllegalArgumentException("GroupAccess type not recognized");
        }
    }

    /**
     * The dialog's state for an access setting (docs/api-v2-database-families-design.md §4.1): read over /api/v2 with
     * its tag, or built from the version's summary on servers without {@code documents.access}.
     */
    public static ACLState fromSetting(DocumentAccessSetting setting) {
        return switch (setting.visibility()) {
            case PRIVATE -> PRIVATE_TYPE;
            case PUBLIC -> PUBLIC_TYPE;
            case SHARED -> setting.memberNames().isEmpty() ? EMPTY_ACL : new ACLState(setting.memberNames());
        };
    }

    /**
     * The access setting this state asks for, based on the read with this tag ({@code If-Match}; null when the read
     * had none). "Specific users" with nobody listed stays {@code shared} with no members: on servers without
     * {@code documents.access} the dialog's loop then removes the listed members (none on a public or private version,
     * a no-op, as before); over v2 the dialog asks before making a shared version private
     * ({@code AccessPermissionsChange}).
     */
    public DocumentAccessSetting toSetting(String eTag) {
        DocumentAccessSetting setting = switch (aclType) {
            case PRIVATE -> DocumentAccessSetting.privateAccess();
            case PUBLIC -> DocumentAccessSetting.publicAccess();
            case ACL -> new DocumentAccessSetting(DocumentAccessSetting.Visibility.SHARED, aclList, null);
        };
        return setting.withETag(eTag);
    }

    public ACLType getAclType() {
        return aclType;
    }

    public ImmutableList<String> getAccessList() {
        return aclList;
    }

    public enum ACLType {
        PRIVATE, PUBLIC, ACL
    }
}
